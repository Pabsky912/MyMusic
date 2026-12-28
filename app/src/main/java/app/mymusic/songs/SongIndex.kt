package app.mymusic.songs

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.mymusic.cloud.Cloud
import app.mymusic.cloud.CloudException
import app.mymusic.cloud.CloudProblem
import app.mymusic.cloud.CloudSong
import app.mymusic.cloud.Clouds
import app.mymusic.cloud.DriveSongs
import app.mymusic.library.MusicLibrary
import app.mymusic.library.Song
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException

/** One file, on the phone if [cloud] is null. [folder] is its folder's name, if known. */
data class Copy(val song: Song, val facts: SongFacts, val folder: String, val cloud: Cloud? = null)

/** A song and everywhere it is. Copies on the phone come first. */
data class TrackedSong(val copies: List<Copy>) {
    val best get() = copies.first()
    val artist get() = copies.firstNotNullOfOrNull { it.facts.artist }
    val timesOnPhone get() = copies.count { it.cloud == null }

    fun isIn(cloud: Cloud) = copies.any { it.cloud == cloud }
}

data class TrackerState(
    /** Null until the phone's songs have been read once. */
    val songs: List<TrackedSong>? = null,
    val busy: Boolean = false,
    val signedIn: Set<Cloud> = emptySet(),
    /** How many songs a first look through a drive has found so far. */
    val found: Map<Cloud, Int> = emptyMap(),
    val problems: Map<Cloud, CloudProblem> = emptyMap(),
)

/** Knows every song on the phone and in your cloud drives. The lists stay on the phone. */
class SongIndex(private val context: Context, private val library: MusicLibrary, private val clouds: Clouds, private val scope: CoroutineScope) {
    private val json = ObjectMapper()
    private val dir = File(context.filesDir, "song-index")
    private val _state = MutableStateFlow(TrackerState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    @Volatile private var phone: List<Copy>? = null
    private val inClouds = mutableMapOf<Cloud, List<Copy>>()

    /** Looks at the phone again, then asks the drives you're signed in to what has changed. */
    fun refresh(alsoClouds: Boolean = true) {
        if (job?.isActive == true) return
        _state.update { it.copy(busy = true) }
        job = scope.launch(Dispatchers.IO) {
            try {
                if (phone == null) Cloud.entries.filter(clouds::isSignedIn).forEach { cloud -> show(cloud, readDrive(cloud)?.songs.orEmpty()) }
                readPhone()
                publish()
                Cloud.entries.forEach { if (!clouds.isSignedIn(it)) forget(it) else if (alsoClouds) readCloud(it) }
            } finally {
                publish()
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** Keeps the list current while songs are being downloaded. [saved] counts up with each one. */
    suspend fun follow(saved: Flow<Int>) = saved.distinctUntilChanged().filter { it > 0 }.collect {
        job?.join()
        refresh(alsoClouds = false)
    }

    /** Songs on the phone, checked now. Slow the first time in a big library. */
    fun readPhone(stop: () -> Boolean = { false }): List<Copy> = synchronized(json) {
        val files = library.phoneFiles()
        val known = readFacts()
        val reading = Dispatchers.IO.limitedParallelism(3)
        val facts = runBlocking {
            files.map { file ->
                async(reading) { known[keyOf(file.song)] ?: if (stop()) null else read(file.song) }
            }.awaitAll()
        }
        val copies = files.zip(facts).mapNotNull { (file, facts) -> facts?.let { Copy(file.song, it, file.folder) } }
        if (!stop()) {
            if (known.keys != copies.map { keyOf(it.song) }.toSet()) writeFacts(copies)
            phone = copies
        }
        copies
    }

    /** The songs found last time, unless [fresh]. */
    fun phoneSongs(fresh: Boolean): List<Copy>? = if (fresh) readPhone() else phone

    fun onPhone(facts: SongFacts, among: List<Copy> = readPhone()): Copy? = among.firstOrNull { SameSong.same(it.facts, facts) }

    /** What a drive said about a song, if the drive has been looked through. */
    fun cloudFacts(address: String): SongFacts? {
        val cloud = Clouds.cloudOf(Uri.parse(address)) ?: return null
        val songs = synchronized(inClouds) { inClouds[cloud] } ?: readDrive(cloud)?.songs?.let { show(cloud, it) }
        return songs?.firstOrNull { it.song.uri.toString() == address }?.facts
    }

    fun forget(cloud: Cloud) {
        val had = File(dir, cloud.id).delete()
        if (synchronized(inClouds) { inClouds.remove(cloud) } == null && !had) return
        _state.update { it.copy(found = it.found - cloud, problems = it.problems - cloud) }
        publish()
    }

    private fun readCloud(cloud: Cloud) {
        val before = readDrive(cloud) ?: DriveSongs()
        try {
            val after = clouds.allSongs(cloud, before, onProgress = { count -> _state.update { it.copy(found = it.found + (cloud to count)) } }) { writeDrive(cloud, it) }
            // Signing out in the meantime means the list shouldn't be kept.
            if (!clouds.isSignedIn(cloud)) return forget(cloud)
            writeDrive(cloud, after)
            show(cloud, after.songs)
            _state.update { it.copy(problems = it.problems - cloud) }
        } catch (e: CloudException) {
            _state.update { it.copy(problems = it.problems + (cloud to e.problem)) }
        } catch (_: IOException) {
            _state.update { it.copy(problems = it.problems + (cloud to CloudProblem.OTHER)) }
        } finally {
            _state.update { it.copy(found = it.found - cloud) }
        }
        publish()
    }

    private fun show(cloud: Cloud, songs: Map<String, CloudSong>): List<Copy> {
        val copies = songs.map { (id, song) -> Copy(Clouds.song(cloud, id, song.name), SongFacts(titleOf(song.name), song.artist, song.seconds, song.bytes), song.folder, cloud) }
        synchronized(inClouds) { inClouds[cloud] = copies }
        return copies
    }

    private fun publish() {
        val phone = phone ?: return
        val all = phone + synchronized(inClouds) { inClouds.toSortedMap().values.flatten() }
        val songs = SameSong.group(all) { it.facts }.map(::TrackedSong).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.best.song.title })
        _state.update { it.copy(songs = songs, signedIn = Cloud.entries.filter(clouds::isSignedIn).toSet()) }
    }

    /** Null only if it can't be opened, which may change. */
    fun read(song: Song): SongFacts? {
        val bytes = try {
            context.contentResolver.openAssetFileDescriptor(song.uri, "r")?.use { it.length } ?: return null
        } catch (_: IOException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }
        return facts(song.title, bytes) { setDataSource(context, song.uri) }
    }

    fun read(file: File): SongFacts = facts(file.nameWithoutExtension, file.length()) { setDataSource(file.path) }

    private fun facts(title: String, bytes: Long, open: MediaMetadataRetriever.() -> Unit): SongFacts {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.open()
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.ifEmpty { null }
            val seconds = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { ((it + 500) / 1000).toInt() }
            return SongFacts(title, artist, seconds, bytes)
        } catch (_: RuntimeException) {
            return SongFacts(title, bytes = bytes)
        } finally {
            retriever.release()
        }
    }

    private fun readFacts(): Map<String, SongFacts> = readJson("phone")?.path("songs")?.associate {
        it.path("key").asText() to SongFacts(it.path("title").asText(), it.text("artist"), it.number("seconds")?.toInt(), it.number("bytes"))
    }.orEmpty()

    private fun writeFacts(copies: List<Copy>) = writeJson("phone") {
        val list = putArray("songs")
        copies.forEach { copy ->
            list.addObject().put("key", keyOf(copy.song)).put("title", copy.facts.name).put("artist", copy.facts.artist)
                .put("seconds", copy.facts.seconds).put("bytes", copy.facts.bytes)
        }
    }

    private fun readDrive(cloud: Cloud): DriveSongs? = readJson(cloud.id)?.let { root ->
        DriveSongs(
            root.path("songs").associate {
                it.path("id").asText() to CloudSong(it.path("name").asText(), it.path("folder").asText(""), it.text("artist"), it.number("seconds")?.toInt(), it.number("bytes"))
            },
            root.text("next"),
        )
    }

    private fun writeDrive(cloud: Cloud, drive: DriveSongs) = writeJson(cloud.id) {
        put("next", drive.next)
        val list = putArray("songs")
        drive.songs.forEach { (id, song) ->
            list.addObject().put("id", id).put("name", song.name).put("folder", song.folder).put("artist", song.artist).put("seconds", song.seconds).put("bytes", song.bytes)
        }
    }

    private fun readJson(name: String): JsonNode? = try {
        File(dir, name).takeIf { it.exists() }?.let(json::readTree)
    } catch (_: IOException) {
        null
    }

    private fun writeJson(name: String, fill: ObjectNode.() -> Unit) {
        try {
            dir.mkdirs()
            val new = File.createTempFile("new", null, dir)
            json.writeValue(new, json.createObjectNode().apply(fill))
            if (!new.renameTo(File(dir, name))) new.delete()
        } catch (_: IOException) {
            // Only makes the next look slower.
        }
    }

    private fun JsonNode.text(name: String): String? = get(name)?.takeUnless { it.isNull }?.asText()

    private fun JsonNode.number(name: String): Long? = get(name)?.takeIf { it.isNumber }?.asLong()

    private fun keyOf(song: Song) = "${song.uri}|${song.fileName}"

    private fun titleOf(fileName: String) = fileName.substringBeforeLast('.')
}
