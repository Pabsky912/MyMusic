package app.mymusic.converter

import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.coroutineContext

data class PlaylistState(
    val running: Boolean = false,
    val title: String = "",
    val total: Int = 0,
    val saved: Int = 0,
    /** Songs that were in the library before this run. */
    val skipped: Int = 0,
    val failed: List<String> = emptyList(),
    /** Why the whole playlist stopped early, if it did. */
    val problem: Problem? = null,
    val problemDetail: String? = null,
) {
    val done get() = saved + skipped + failed.size
    val finished get() = !running && total > 0
}

/** Converts a playlist, several songs at a time. Lives as long as the app, not the screen. */
class PlaylistDownloader(private val source: Source, private val scope: CoroutineScope, private val retryDelayMs: Long = 5_000) {
    /** The slow outside work, separate so the queue can be tested without YouTube. */
    interface Source {
        fun list(link: String, processId: String): Playlist
        fun isSaved(songId: String): Boolean
        fun convertAndSave(song: Playlist.Entry, folder: String, format: AudioFormat, processId: String, isCancelled: () -> Boolean)
        fun cancel(processId: String)
        fun finished()
    }

    private val _state = MutableStateFlow(PlaylistState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private val processes = ConcurrentHashMap.newKeySet<String>()

    fun start(link: String, format: AudioFormat) = run(format) { process { source.list(link, it) } }

    /** Downloads songs that have already been looked up. */
    fun start(playlist: Playlist, format: AudioFormat) = run(format) { playlist }

    /** Downloads from a cloud drive. [list] may be slow. */
    fun start(list: () -> Playlist) = run(AudioFormat.MP3, list)

    private fun run(format: AudioFormat, list: () -> Playlist) {
        if (_state.value.running) return
        _state.value = PlaylistState(running = true)
        job = scope.launch(Dispatchers.IO) {
            try {
                download(list(), format)
            } catch (e: ConversionException) {
                stopWith(e)
            } catch (_: YoutubeDL.CanceledException) {
                // Cancelled while reading the playlist.
            } finally {
                _state.update { it.copy(running = false) }
            }
            source.finished()
        }
    }

    fun cancel() {
        val job = job ?: return
        scope.launch(Dispatchers.IO) {
            job.cancel()
            processes.forEach(source::cancel)
        }
    }

    fun dismiss() = _state.update { if (it.running) it else PlaylistState() }

    private suspend fun download(playlist: Playlist, format: AudioFormat) {
        if (playlist.songs.isEmpty()) throw ConversionException(Problem.EMPTY_PLAYLIST, null)
        val (saved, wanted) = playlist.songs.partition { source.isSaved(it.id) }
        _state.update { it.copy(title = playlist.title, total = playlist.songs.size, skipped = saved.size) }

        val queue = ConcurrentLinkedQueue(wanted)
        // Waits for every song to stop, also after a cancel, so nothing is still running once this ends.
        coroutineScope {
            repeat(minOf(AT_ONCE, wanted.size)) {
                launch {
                    while (isActive && _state.value.problem == null) {
                        val song = queue.poll() ?: break
                        convert(song, playlist.title, format, retry = true)
                    }
                }
            }
        }
    }

    private suspend fun convert(song: Playlist.Entry, folder: String, format: AudioFormat, retry: Boolean) {
        val job = coroutineContext.job
        try {
            process { id -> source.convertAndSave(song, folder, format, id, isCancelled = { !job.isActive }) }
            _state.update { it.copy(saved = it.saved + 1) }
        } catch (e: ConversionException) {
            when {
                e.problem == Problem.NETWORK && retry -> {
                    delay(retryDelayMs)
                    convert(song, folder, format, retry = false)
                }
                // Carrying on would fail for every song, and hammering YouTube makes a block last longer.
                e.problem in stopping -> stopWith(e)
                else -> fail(song)
            }
        } catch (_: YoutubeDL.CanceledException) {
            coroutineContext.ensureActive()
            fail(song)
        } catch (_: IOException) {
            fail(song)
        }
    }

    private fun fail(song: Playlist.Entry) = _state.update { it.copy(failed = it.failed + song.title) }

    private fun stopWith(e: ConversionException) =
        _state.update { if (it.problem == null) it.copy(problem = e.problem, problemDetail = e.detail) else it }

    private inline fun <T> process(run: (String) -> T): T {
        val id = UUID.randomUUID().toString()
        processes += id
        try {
            return run(id)
        } finally {
            processes -= id
        }
    }

    private companion object {
        /** More than this gains little on a phone and makes YouTube more likely to block the connection. */
        const val AT_ONCE = 3

        val stopping = setOf(Problem.NETWORK, Problem.BOT_CHECK, Problem.SAVE, Problem.CLOUD_SIGN_IN)
    }
}
