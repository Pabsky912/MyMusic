package app.mymusic.finder

import app.mymusic.converter.ConversionException
import app.mymusic.converter.Playlist
import app.mymusic.converter.Problem
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/** A song from the list and the YouTube video picked for it. */
data class Found(val track: Track, val choices: List<Candidate>, val sure: Boolean, val picked: Int = 0, val wanted: Boolean = choices.isNotEmpty()) {
    val video get() = choices.getOrNull(picked)
}

data class FinderState(
    val running: Boolean = false,
    val name: String = "",
    val total: Int = 0,
    val done: Int = 0,
    val mayBeCut: Boolean = false,
    /** Filled in once everything has been searched for. */
    val found: List<Found> = emptyList(),
    /** How many songs went straight to downloading, and so aren't in [found]. */
    val sent: Int = 0,
    val problem: Problem? = null,
    val problemDetail: String? = null,
)

/** Looks up a list of songs on YouTube. You check the results before anything is downloaded, unless you've said otherwise. */
class SongFinder(private val source: Source, private val scope: CoroutineScope) {
    /** The slow outside work, separate so the finder can be tested without the internet. */
    interface Source {
        fun read(links: List<SpotifyLink>, isCancelled: () -> Boolean): TrackList

        /** Results for each search, in the same order. */
        fun search(searches: List<String>, processId: String): List<List<Candidate>>
        fun cancel(processId: String)
    }

    private val _state = MutableStateFlow(FinderState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private val processes = ConcurrentHashMap.newKeySet<String>()

    /**
     * [text] is a Spotify link, several song links, or a list of names. [download] gets the songs that are surely right,
     * without waiting for you; it returns false if it's busy.
     */
    fun start(text: String, name: String = "", download: ((Playlist) -> Boolean)? = null) {
        if (_state.value.running) return
        _state.value = FinderState(running = true, name = name)
        job = scope.launch(Dispatchers.IO) {
            val here = this
            try {
                val links = SpotifyLink.findAll(text)
                val list = if (links.isNotEmpty()) source.read(links) { !here.isActive } else TrackList("", SongList.parse(text))
                if (list.tracks.isEmpty()) throw ConversionException(Problem.EMPTY_PLAYLIST, null)
                _state.update { it.copy(name = list.name.ifEmpty { name }, total = list.tracks.size, mayBeCut = list.mayBeCut) }
                val found = find(list.tracks)
                if (isActive && _state.value.problem == null) {
                    val (sure, rest) = found.partition { it.sure && it.wanted }
                    val sent = download != null && sure.isNotEmpty() && download(playlistOf(_state.value.name, sure))
                    _state.update { if (sent) it.copy(found = rest, sent = sure.size) else it.copy(found = found) }
                }
            } catch (e: ConversionException) {
                stopWith(e)
            } catch (_: YoutubeDL.CanceledException) {
                // Cancelled below.
            } finally {
                _state.update { if (here.isActive) it.copy(running = false) else FinderState() }
            }
        }
    }

    private suspend fun find(tracks: List<Track>): List<Found> {
        val results = ConcurrentHashMap<Int, Found>()
        val queue = ConcurrentLinkedQueue(tracks.withIndex().chunked(BATCH))
        coroutineScope {
            repeat(AT_ONCE) {
                launch {
                    while (isActive && _state.value.problem == null) {
                        val batch = queue.poll() ?: break
                        try {
                            search(batch).forEach { (index, found) -> results[index] = found }
                        } catch (e: ConversionException) {
                            stopWith(e)
                        }
                        _state.update { it.copy(done = results.size) }
                    }
                }
            }
        }
        return tracks.mapIndexed { index, track -> results[index] ?: Found(track, emptyList(), sure = false) }
    }

    private fun search(batch: List<IndexedValue<Track>>): List<Pair<Int, Found>> {
        val searches = batch.map { SongMatcher.searches(it.value) }
        val id = UUID.randomUUID().toString()
        processes += id
        val results = try {
            source.search(searches.flatten(), id).iterator()
        } finally {
            processes -= id
        }
        return batch.zip(searches) { (index, track), own ->
            val videos = own.flatMap { if (results.hasNext()) results.next() else emptyList() }
            val match = SongMatcher.match(track, videos)
            index to Found(track, match.choices, match.sure)
        }
    }

    fun cancel() {
        val job = job ?: return
        scope.launch(Dispatchers.IO) {
            job.cancel()
            processes.forEach(source::cancel)
        }
    }

    fun rename(name: String) = _state.update { it.copy(name = name.take(80)) }

    fun setWanted(index: Int, wanted: Boolean) = change(index) { it.copy(wanted = wanted && it.video != null) }

    /** Picking a video yourself settles it. */
    fun pick(index: Int, choice: Int) = change(index) { it.copy(picked = choice, sure = true, wanted = true) }

    private fun change(index: Int, change: (Found) -> Found) =
        _state.update { old -> old.copy(found = old.found.mapIndexed { i, found -> if (i == index) change(found) else found }) }

    fun clear() = _state.update { if (it.running) it else FinderState() }

    /** What was ticked, ready to download. Songs keep the names from the list, not YouTube's. */
    fun chosen(): Playlist = _state.value.let { state -> playlistOf(state.name, state.found.filter { it.wanted }) }

    private fun playlistOf(name: String, songs: List<Found>) =
        Playlist(
            name.trim().ifEmpty { "Spotify" },
            songs.mapNotNull { found -> found.video?.let { Playlist.Entry(it.id, found.track.title, found.track.copy(title = SongMatcher.savedTitle(found.track.title))) } }
                .distinctBy { it.id },
        )

    private fun stopWith(e: ConversionException) =
        _state.update { if (it.problem == null) it.copy(problem = e.problem, problemDetail = e.detail) else it }

    private companion object {
        /** Starting yt-dlp is slow on a phone, so each start searches for several songs. */
        const val BATCH = 4
        const val AT_ONCE = 3
    }
}
