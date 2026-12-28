package app.mymusic.player

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.mymusic.library.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PlayerState(
    val songId: String? = null,
    /** The file name it was started with. */
    val fileName: String? = null,
    val title: String = "",
    val artist: String? = null,
    val cover: ByteArray? = null,
    /** True while a song plays or loads, so the button shows Pause. */
    val playing: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val failedTitle: String? = null,
) {
    val song get() = if (songId != null && fileName != null) Song(Uri.parse(songId), fileName) else null
}

/** Connects the screens to [PlayerService]. */
private const val FILE_NAME = "fileName"
private const val ADDED = "added"

/** A song you put in the queue yourself, rather than part of the album being played. */
internal val MediaItem.isAdded get() = mediaMetadata.extras?.getBoolean(ADDED) == true

/** [key] tells apart copies of one song in the queue. */
data class QueueItem(val key: String, val song: Song, val added: Boolean)

data class QueueState(val items: List<QueueItem> = emptyList(), val current: Int = 0) {
    val next get() = items.drop(current + 1)
}

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()
    private val _queue = MutableStateFlow(QueueState())
    val queue = _queue.asStateFlow()

    private val connection = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlayerService::class.java))).buildAsync()
    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            show(player)
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) _queue.value = queueOf(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update { it.copy(failedTitle = it.title) }
        }
    }

    init {
        connection.addListener({
            controller = runCatching { connection.get() }.getOrNull()?.also {
                it.addListener(listener)
                show(it)
                _queue.value = queueOf(it)
            }
        }, ContextCompat.getMainExecutor(app))
    }

    val positionMs get() = controller?.currentPosition ?: 0

    /** From the top, or from anywhere if shuffle is on. */
    fun playAll(songs: List<Song>) = play(songs, if (_state.value.shuffle) songs.indices.random() else 0)

    /** Also restarts after an error or at the end of the queue. */
    @OptIn(UnstableApi::class)
    fun playPause() = withPlayer { Util.handlePlayPauseButtonAction(it) }

    fun dismissFailure() = _state.update { it.copy(failedTitle = null) }

    /** Takes deleted songs out of the queue. */
    fun forget(songs: Set<String>) = withPlayer { player ->
        for (index in player.mediaItemCount - 1 downTo 0) if (player.getMediaItemAt(index).mediaId in songs) player.removeMediaItem(index)
    }

    /**
     * Plays a song after the current one and any others you added, before the rest of the album.
     * Returns false if nothing was playing, so it starts straight away.
     */
    fun addToQueue(song: Song): Boolean {
        val player = controller ?: return false
        if (player.mediaItemCount == 0) {
            play(listOf(song), 0)
            return false
        }
        val now = player.currentMediaItemIndex
        player.addMediaItem(now + 1 + waiting(player).size, item(song, added = true))
        return true
    }

    private fun waiting(player: Player): List<MediaItem> =
        (player.currentMediaItemIndex + 1 until player.mediaItemCount).asSequence().map(player::getMediaItemAt).takeWhile { it.isAdded }.toList()

    private fun queueOf(player: Player): QueueState {
        val seen = HashMap<String, Int>()
        val items = List(player.mediaItemCount) { index ->
            val item = player.getMediaItemAt(index)
            val copy = seen.merge(item.mediaId, 1, Int::plus)
            QueueItem("$copy ${item.mediaId}", Song(Uri.parse(item.mediaId), item.mediaMetadata.extras?.getString(FILE_NAME) ?: item.mediaMetadata.title.toString()), item.isAdded)
        }
        return QueueState(items, player.currentMediaItemIndex)
    }

    /** Runs [action] with a song's place, unless it has left the queue in the meantime. */
    private fun withPlace(key: String, action: (MediaController, List<QueueItem>, Int) -> Unit) = withPlayer { player ->
        val items = queueOf(player).items
        val place = items.indexOfFirst { it.key == key }
        if (place >= 0) action(player, items, place)
    }

    fun jumpTo(key: String) = withPlace(key) { player, _, place ->
        player.seekToDefaultPosition(place)
        player.prepare()
        player.play()
    }

    fun removeFromQueue(key: String) = withPlace(key) { player, _, place -> player.removeMediaItem(place) }

    /** Moves a song behind [before], or behind the playing song if that's null. */
    fun moveAfter(key: String, before: String?) = withPlace(key) { player, items, place ->
        val target = items.indexOfFirst { it.key == before }.takeIf { it >= 0 } ?: player.currentMediaItemIndex
        val end = if (place < target) target else target + 1
        if (end != place) player.moveMediaItem(place, end)
    }

    /** Takes out songs you added that haven't played yet. */
    fun clearAdded() = withPlayer { player ->
        for (index in player.mediaItemCount - 1 downTo player.currentMediaItemIndex + 1) if (player.getMediaItemAt(index).isAdded) player.removeMediaItem(index)
    }

    /** After the last song it goes round to the first. */
    fun next() = withPlayer { if (it.hasNextMediaItem()) it.seekToNextMediaItem() else if (it.mediaItemCount > 1) it.seekToDefaultPosition(0) }

    /** Goes to the start of the song first. The song before the one you tapped is at the end of the queue. */
    fun previous() = withPlayer {
        if (!it.hasPreviousMediaItem() && it.mediaItemCount > 1 && it.currentPosition < it.maxSeekToPreviousPosition) it.seekToDefaultPosition(it.mediaItemCount - 1)
        else it.seekToPrevious()
    }

    fun seekTo(positionMs: Long) = withPlayer { it.seekTo(positionMs) }

    fun toggleShuffle() = withPlayer { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withPlayer {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Plays the song at [start] and queues the rest of its playlist. */
    fun play(songs: List<Song>, start: Int) = withPlayer { player ->
        _state.update { it.copy(failedTitle = null) }
        // Songs you added still come next.
        val waiting = waiting(player)
        val shuffled = player.shuffleModeEnabled
        // The service shuffles when this is switched on, so it has to see the album's own order first.
        player.shuffleModeEnabled = false
        player.setMediaItems(QueueOrder.from(songs.map { item(it) }, start, waiting), 0, C.TIME_UNSET)
        if (shuffled) player.shuffleModeEnabled = true
        player.prepare()
        player.play()
    }

    /** Plays a song another app handed over. Harmony can only read it for now, so it can't become a favourite. */
    fun open(address: Uri) {
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) { runCatching { nameOf(address) }.getOrNull() } ?: address.lastPathSegment.orEmpty()
            // Harmony may only just have started.
            connection.addListener({
                withPlayer { player ->
                    _state.update { it.copy(failedTitle = null) }
                    player.setMediaItem(item(Song(address, name), kept = false))
                    player.prepare()
                    player.play()
                }
            }, ContextCompat.getMainExecutor(getApplication()))
        }
    }

    private fun nameOf(address: Uri): String? =
        getApplication<Application>().contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun item(song: Song, added: Boolean = false, kept: Boolean = true) = MediaItem.Builder()
        .setMediaId(song.uri.toString())
        // Artist and cover are read from the file when it plays.
        .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setExtras(Bundle().apply {
            if (kept) putString(FILE_NAME, song.fileName)
            putBoolean(ADDED, added)
        }).build())
        .build()

    private fun withPlayer(action: (MediaController) -> Unit) {
        controller?.let(action)
    }

    @OptIn(UnstableApi::class)
    private fun show(player: Player) = _state.update {
        val metadata = player.mediaMetadata
        it.copy(
            songId = player.currentMediaItem?.mediaId,
            fileName = player.currentMediaItem?.mediaMetadata?.extras?.getString(FILE_NAME),
            title = metadata.title?.toString().orEmpty(),
            artist = metadata.artist?.toString(),
            // The player sends a new copy each time. Keeping the old one tells the screens that nothing changed.
            cover = metadata.artworkData.let { new -> if (new != null && it.cover.contentEquals(new)) it.cover else new },
            playing = !Util.shouldShowPlayButton(player),
            durationMs = player.duration.coerceAtLeast(0),
            shuffle = player.shuffleModeEnabled,
            repeat = player.repeatMode,
        )
    }

    override fun onCleared() = MediaController.releaseFuture(connection)
}
