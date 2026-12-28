package app.mymusic.converter

import app.mymusic.songs.SameSong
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
    /** The same downloads were in the library before this run. */
    val savedBefore: Int = 0,
    /** Left out because another copy of the song seems to be on the phone. */
    val alike: List<Playlist.Entry> = emptyList(),
    val failed: List<String> = emptyList(),
    /** Why the whole playlist stopped early, if it did. */
    val problem: Problem? = null,
    val problemDetail: String? = null,
) {
    val skipped get() = savedBefore + alike.size
    val done get() = saved + skipped + failed.size
    val finished get() = !running && total > 0
}

/** Converts a playlist, several songs at a time. Lives as long as the app, not the screen. */
class PlaylistDownloader(private val source: Source, private val scope: CoroutineScope, private val retryDelayMs: Long = 5_000) {
    /** The slow outside work, separate so the queue can be tested without YouTube. */
    interface Source {
        fun list(link: String, processId: String): Playlist
        /** Copies already on the phone, by the id of the song they'd save downloading. */
        fun owned(songs: List<Playlist.Entry>, isCancelled: () -> Boolean): Map<String, Owned>
        fun convertAndSave(song: Playlist.Entry, folder: String, format: AudioFormat, processId: String, isCancelled: () -> Boolean)
        fun cancel(processId: String)
        fun finished()
    }

    /**
     * A copy that's already on the phone. [exact] if it came from the same video or cloud file, rather than just looking
     * like the same song. [showIn] makes it appear in the playlist's folder too.
     */
    class Owned(val exact: Boolean, val showIn: (folder: String) -> Unit)

    private val _state = MutableStateFlow(PlaylistState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var lastFormat = AudioFormat.MP3
    private val processes = ConcurrentHashMap.newKeySet<String>()

    fun start(link: String, format: AudioFormat) = run(format) { process { source.list(link, it) } }

    /** Downloads songs that have already been looked up. */
    fun start(playlist: Playlist, format: AudioFormat) = run(format) { playlist }

    /** Downloads from a cloud drive. [list] may be slow. */
    fun start(list: () -> Playlist) = run(AudioFormat.MP3, list = list)

    /** Downloads the songs that were left out as copies. */
    fun startAlike() {
        val before = _state.value
        if (before.alike.isNotEmpty()) run(lastFormat, always = true) { Playlist(before.title, before.alike) }
    }

    private fun run(format: AudioFormat, always: Boolean = false, list: () -> Playlist) {
        if (_state.value.running) return
        lastFormat = format
        _state.value = PlaylistState(running = true)
        job = scope.launch(Dispatchers.IO) {
            try {
                download(list(), format, always)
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

    private suspend fun download(playlist: Playlist, format: AudioFormat, always: Boolean) {
        if (playlist.songs.isEmpty()) throw ConversionException(Problem.EMPTY_PLAYLIST, null)
        val job = coroutineContext.job
        val owned = if (always) emptyMap() else source.owned(playlist.songs) { !job.isActive }
        coroutineContext.ensureActive()
        owned.values.forEach { it.showIn(playlist.title) }
        val missing = playlist.songs.filter { it.id !in owned }
        // A playlist may also hold two videos of one song.
        val wanted = if (always) missing else SameSong.group(missing) { it.facts }.map { it.first() }
        val alike = playlist.songs.filter { owned[it.id]?.exact == false } + (missing - wanted.toSet())
        _state.update { it.copy(title = playlist.title, total = playlist.songs.size, savedBefore = owned.values.count { it.exact }, alike = alike) }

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
