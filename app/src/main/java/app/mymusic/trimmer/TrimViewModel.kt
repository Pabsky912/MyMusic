package app.mymusic.trimmer

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import app.mymusic.HarmonyApp
import app.mymusic.R
import app.mymusic.library.Folder
import app.mymusic.library.MusicLibrary
import app.mymusic.library.OwnLibraries
import app.mymusic.library.SavedSongs
import app.mymusic.library.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class TrimState(
    val song: Song,
    val folder: Folder,
    /** Null while the song is being read. */
    val wave: Wave? = null,
    val cut: Cut = Cut(0, 0),
    val playing: Boolean = false,
    val saving: Boolean = false,
    val failed: Boolean = false,
)

/** Changing the length of one song. */
class TrimViewModel(app: Application) : AndroidViewModel(app) {
    private val trimmer = Trimmer(app, (app as HarmonyApp).converter)
    private val _state = MutableStateFlow<TrimState?>(null)

    /** Null when no song is being trimmed. */
    val state = _state.asStateFlow()
    private val _saved = MutableStateFlow<Pair<String, String>?>(null)

    /** The new song and the folder it's in, to tell you where it went. */
    val saved = _saved.asStateFlow()

    /** Where the preview is. Separate from [state], so only the moving line is redrawn. */
    var positionMs by mutableLongStateOf(0)
        private set
    private var job: Job? = null
    private var file: File? = null
    private var player: ExoPlayer? = null
    private var following: Job? = null

    fun open(song: Song, folder: Folder) {
        release()
        _saved.value = null
        _state.value = TrimState(song, folder)
        job = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { trimmer.open(song).let { it to trimmer.wave(it) } } }
            result.onSuccess { (copy, wave) ->
                file = copy
                _state.update { it?.copy(wave = wave, cut = Cut(0, wave.durationMs)) }
            }.onFailure { _state.update { it?.copy(failed = true) } }
        }
    }

    fun setStart(ms: Long) = change { cut, _ -> cut.copy(startMs = ms.coerceIn(0, maxOf(0, cut.endMs - Trimmer.SHORTEST_MS))) }

    fun setEnd(ms: Long) = change { cut, length -> cut.copy(endMs = ms.coerceIn(minOf(length, cut.startMs + Trimmer.SHORTEST_MS), length)) }

    fun setFades(fadeIn: Boolean, fadeOut: Boolean) = change { cut, _ -> cut.copy(fadeIn = fadeIn, fadeOut = fadeOut) }

    private fun change(change: (Cut, length: Long) -> Cut) {
        stop()
        _state.update { old -> old?.wave?.let { old.copy(cut = change(old.cut, it.durationMs), failed = false) } ?: old }
    }

    /** Plays the part that will be kept. [fromMs] lets you listen to the last seconds before the end. */
    fun play(fromMs: Long? = null) {
        val file = file ?: return
        val cut = _state.value?.cut ?: return
        val player = player ?: ExoPlayer.Builder(getApplication<Application>()).build().also {
            // Taking the sound over pauses the main player.
            it.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            it.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            it.prepare()
            player = it
        }
        player.seekTo((fromMs ?: cut.startMs).coerceIn(cut.startMs, cut.endMs))
        player.play()
        positionMs = player.currentPosition
        _state.update { it?.copy(playing = true) }
        following?.cancel()
        following = viewModelScope.launch {
            while (player.playWhenReady && player.currentPosition < cut.endMs && player.playbackState != ExoPlayer.STATE_ENDED && player.playerError == null) {
                positionMs = player.currentPosition
                delay(30)
            }
            stop()
        }
    }

    fun stop() {
        player?.pause()
        _state.update { it?.copy(playing = false) }
        following?.cancel()
    }

    /** Saves the shorter song next to the original and calls [onSaved]. */
    fun save(onSaved: () -> Unit) {
        val state = _state.value ?: return
        val file = file ?: return
        if (!SavedSongs.SUPPORTED || state.saving) return
        stop()
        _state.update { it?.copy(saving = true, failed = false) }
        job = viewModelScope.launch {
            val app = getApplication<Application>()
            val title = app.getString(R.string.trimmed_name, state.song.title)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cut = trimmer.cut(file, state.cut, title)
                    val named = File(cut.parentFile, "$title.${state.song.fileName.substringAfterLast('.')}")
                    if (!cut.renameTo(named)) throw java.io.IOException("Couldn't name the song")
                    val into = savedFolderOf(state.song, state.folder)
                    val saved = SavedSongs(app).saveIn(into, named, mimeTypeOf(named.extension))
                    val own = OwnLibraries.isOwn(state.folder.id)
                    if (own) (app as HarmonyApp).library.own.add(state.folder.id, listOf(saved))
                    saved.title to if (own) state.folder.name else into.substringAfterLast('/').ifEmpty { SavedSongs.FOLDER }
                }
            }
            result.onSuccess {
                _saved.value = it
                close()
                onSaved()
            }.onFailure { _state.update { it?.copy(saving = false, failed = true) } }
        }
    }

    fun dismissSaved() {
        _saved.value = null
    }

    fun close() {
        val finished = file?.parentFile
        release()
        _state.value = null
        // Anything missed here is cleared when the next song is opened.
        viewModelScope.launch(Dispatchers.IO) { finished?.deleteRecursively() }
    }

    private fun release() {
        job?.cancel()
        following?.cancel()
        player?.release()
        player = null
        file = null
    }

    override fun onCleared() {
        player?.release()
    }

    companion object {
        /** Keeps the copy in the same Harmony folder. Other folders are read-only to Harmony, so their copies go to its own. */
        internal fun savedFolderOf(song: Song, folder: Folder): String {
            if (folder.id.startsWith(MusicLibrary.SAVED_PREFIX)) return folder.id.removePrefix(MusicLibrary.SAVED_PREFIX)
            val path = runCatching { DocumentsContract.getDocumentId(song.uri) }.getOrNull().orEmpty()
            return harmonyFolderIn(path)
        }

        /** "primary:Music/Harmony/Road Trip/Song.mp3" is in "Road Trip". */
        internal fun harmonyFolderIn(documentId: String): String {
            val top = "primary:Music/${SavedSongs.FOLDER}/"
            return if (documentId.startsWith(top)) documentId.removePrefix(top).substringBeforeLast('/', "") else ""
        }

        internal fun mimeTypeOf(extension: String) = when (extension.lowercase()) {
            "m4a", "aac" -> "audio/mp4"
            "flac" -> "audio/flac"
            "ogg", "oga", "opus" -> "audio/ogg"
            "wav" -> "audio/x-wav"
            else -> "audio/mpeg"
        }
    }
}
