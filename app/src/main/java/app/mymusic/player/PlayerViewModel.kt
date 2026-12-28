package app.mymusic.player

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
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
class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(PlayerState())
    val state = _state.asStateFlow()

    private val connection = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlayerService::class.java))).buildAsync()
    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = show(player)

        override fun onPlayerError(error: PlaybackException) {
            _state.update { it.copy(failedTitle = it.title) }
        }
    }

    init {
        connection.addListener({
            controller = runCatching { connection.get() }.getOrNull()?.also {
                it.addListener(listener)
                show(it)
            }
        }, ContextCompat.getMainExecutor(app))
    }

    val positionMs get() = controller?.currentPosition ?: 0

    fun play(songs: List<Song>, start: Int) = start(songs, start, shuffle = null)

    fun shuffle(songs: List<Song>) = start(songs, songs.indices.random(), shuffle = true)

    /** Also restarts after an error or at the end of the queue. */
    @OptIn(UnstableApi::class)
    fun playPause() = withPlayer { Util.handlePlayPauseButtonAction(it) }

    fun dismissFailure() = _state.update { it.copy(failedTitle = null) }

    /** Takes deleted songs out of the queue. */
    fun forget(songs: Set<String>) = withPlayer { player ->
        for (index in player.mediaItemCount - 1 downTo 0) if (player.getMediaItemAt(index).mediaId in songs) player.removeMediaItem(index)
    }

    fun next() = withPlayer { it.seekToNext() }

    fun previous() = withPlayer { it.seekToPrevious() }

    fun seekTo(positionMs: Long) = withPlayer { it.seekTo(positionMs) }

    fun toggleShuffle() = withPlayer { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = withPlayer {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun start(songs: List<Song>, start: Int, shuffle: Boolean?) = withPlayer { player ->
        _state.update { it.copy(failedTitle = null) }
        shuffle?.let { player.shuffleModeEnabled = it }
        player.setMediaItems(songs.map(::item), start, C.TIME_UNSET)
        player.prepare()
        player.play()
    }

    private fun item(song: Song) = MediaItem.Builder()
        .setMediaId(song.uri.toString())
        // Artist and cover are read from the file when it plays.
        .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setExtras(Bundle().apply { putString(FILE_NAME, song.fileName) }).build())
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
            cover = metadata.artworkData,
            playing = !Util.shouldShowPlayButton(player),
            durationMs = player.duration.coerceAtLeast(0),
            shuffle = player.shuffleModeEnabled,
            repeat = player.repeatMode,
        )
    }

    override fun onCleared() = MediaController.releaseFuture(connection)

    private companion object {
        const val FILE_NAME = "fileName"
    }
}
