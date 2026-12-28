package app.mymusic.converter

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import app.mymusic.library.SavedSongs
import app.mymusic.finder.Candidate
import app.mymusic.finder.Track
import app.mymusic.library.Song
import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.databind.ObjectMapper
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

enum class Step { PREPARING, UPDATING, DOWNLOADING, CONVERTING, SAVING }

/** M4A is the sound as YouTube stores it, so there is nothing to convert. MP3 plays on more devices. */
enum class AudioFormat(val extension: String, val mimeType: String) {
    MP3("mp3", "audio/mpeg"),
    M4A("m4a", "audio/mp4"),
    ;

    companion object {
        fun of(file: File) = entries.first { it.extension == file.extension }
    }
}

enum class Problem { BAD_LINK, NETWORK, BOT_CHECK, UNAVAILABLE, SAVE, NO_SAVE_SCREEN, NEEDS_ANDROID_10, EMPTY_PLAYLIST, SPOTIFY_UNREADABLE, CLOUD_SIGN_IN, UNKNOWN }

class ConversionException(val problem: Problem, val detail: String?) : Exception(detail)

/** Runs yt-dlp and ffmpeg on the phone. All functions block, so call them off the main thread. */
class Converter(private val context: Context) {
    private val updater = EngineUpdater(context)
    private val workDir = File(context.cacheDir, "converting")
    private val doneDir = File(context.cacheDir, "converted")

    /** Songs convert side by side (read), but yt-dlp is only replaced while none are running (write). */
    private val engine = ReentrantReadWriteLock()
    private var prepared = false
    private var triedFirstUpdate = false

    /** A finished song that hasn't been saved yet. It survives Android closing the app. */
    fun pendingSong(): File? = doneDir.listFiles()?.firstOrNull()

    fun discard() {
        doneDir.deleteRecursively()
    }

    /** Unpacks Python and ffmpeg. Only slow the first time after installing; makes no connections. */
    @Synchronized
    fun prepare() {
        if (prepared) return
        // Leftovers from a conversion that was cut off.
        workDir.deleteRecursively()
        YoutubeDL.init(context)
        FFmpeg.init(context)
        prepared = true
    }

    /** Keeps yt-dlp current. Run after a conversion, so nobody waits for it. */
    fun updateIfDue() {
        if (updater.isDue()) update()
    }

    private fun update(): Boolean = engine.write { runCatching { updater.update() }.getOrDefault(false) }

    /** Converts one song and keeps it as [pendingSong]. [link] must come from [YouTubeLink.parse]. */
    fun convert(
        link: String,
        format: AudioFormat,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (Step, Float?) -> Unit,
    ): File = fetch(link, format, processId, isCancelled, onProgress) { song ->
        discard()
        doneDir.mkdirs()
        // Moved only once complete, so a half-finished file is never offered for saving.
        File(doneDir, song.name).also {
            if (!song.renameTo(it)) throw ConversionException(Problem.UNKNOWN, "Couldn't keep the finished song")
        }
    }

    /** Converts one song and passes it to [use]. The file is deleted afterwards. */
    fun <T> fetch(
        link: String,
        format: AudioFormat,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (Step, Float?) -> Unit,
        track: Track? = null,
        use: (File) -> T,
    ): T {
        onProgress(Step.PREPARING, null)
        prepare()
        ensureFirstUpdate { onProgress(Step.UPDATING, null) }
        val dir = File(workDir, processId)
        try {
            val song = try {
                run(link, format, dir, processId, isCancelled, onProgress, track)
            } catch (e: ConversionException) {
                // An outdated yt-dlp is the usual cause of odd failures: update once and retry.
                if (e.problem != Problem.UNKNOWN || updater.justChecked()) throw e
                onProgress(Step.UPDATING, null)
                if (!update()) throw e
                run(link, format, dir, processId, isCancelled, onProgress, track)
            }
            return use(song)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** [link] must come from [YouTubeLink.parsePlaylist]. */
    fun playlist(link: String, processId: String): Playlist {
        prepare()
        ensureFirstUpdate {}
        val request = YoutubeDLRequest(link)
            .addOption("--ignore-config")
            .addOption("--flat-playlist")
            .addOption("--dump-single-json")
            .addOption("--socket-timeout", 20)
        return Playlist.parse(execute(request, processId, null))
    }

    /** Looks each of [searches] up on YouTube. The result has the same size and order. */
    fun search(searches: List<String>, processId: String): List<List<Candidate>> {
        prepare()
        ensureFirstUpdate {}
        val request = YoutubeDLRequest(searches.map { "ytsearch$RESULTS:$it" })
            .addOption("--ignore-config")
            .addOption("--flat-playlist")
            .addOption("--dump-single-json")
            .addOption("--socket-timeout", 20)
        return parseSearches(execute(request, processId, null), searches.size)
    }

    /** The yt-dlp packed in the app is old, so it's updated before first use. If that fails, it may still work. */
    @Synchronized
    private fun ensureFirstUpdate(onStart: () -> Unit) {
        if (triedFirstUpdate || !updater.neverUpdated()) return
        triedFirstUpdate = true
        onStart()
        update()
    }

    /** Stops yt-dlp and whatever it started: ffmpeg, or the JavaScript helper for YouTube. */
    fun cancel(processId: String) {
        val tree = ProcessTree()
        val ytDlp = tree.find(processId)
        // Paused first, so it can't start anything new while its helpers are being found.
        ytDlp?.let { Process.sendSignal(it, SIGSTOP) }
        val all = ytDlp?.let { tree.descendants(it) + it }.orEmpty()
        YoutubeDL.destroyProcessById(processId)
        all.forEach(Process::killProcess)
    }

    @Throws(IOException::class)
    fun save(song: File, destination: Uri) {
        val output = context.contentResolver.openOutputStream(destination, "w") ?: throw IOException("No output")
        output.use { out -> song.inputStream().use { it.copyTo(out) } }
    }

    /** Puts the song in the app's own library. */
    @RequiresApi(Build.VERSION_CODES.Q)
    @Throws(IOException::class)
    fun saveToLibrary(song: File): Song = SavedSongs(context).save(song, AudioFormat.of(song).mimeType)

    private fun run(
        link: String,
        format: AudioFormat,
        dir: File,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (Step, Float?) -> Unit,
        track: Track?,
    ): File {
        dir.deleteRecursively()
        dir.mkdirs()
        if (isCancelled()) throw YoutubeDL.CanceledException()
        onProgress(Step.DOWNLOADING, null)
        val request = YoutubeDLRequest(link)
            .addOption("--concurrent-fragments", 4)
            .addOption("--ignore-config")
            .addOption("--no-playlist")
            .addOption("--format", if (format == AudioFormat.M4A) "bestaudio[ext=m4a]/bestaudio/best" else "bestaudio/best")
            .addOption("--extract-audio")
            .addOption("--audio-format", format.extension)
            .addOption("--audio-quality", "0")
            // Same quality mode, about 40% less encoding time than ffmpeg's default.
            .apply { if (format == AudioFormat.MP3) addOption("--postprocessor-args", "ExtractAudio+ffmpeg_o:-compression_level 7") }
            .addOption("--embed-metadata")
            .addOption("--embed-thumbnail")
            .addOption("--convert-thumbnails", "jpg")
            .addOption("--windows-filenames")
            .addOption("--no-mtime")
            .addOption("--socket-timeout", 20)
            .addOption("--output", "${dir.absolutePath}/${track?.let(::fileNameFor) ?: "%(title).150B"}.%(ext)s")
            .apply { if (track != null) addOption("--postprocessor-args", "Metadata+ffmpeg_o:${tagsFor(track)}") }
        execute(request, processId) { percent, _, line ->
            when {
                line.startsWith("[ExtractAudio]") -> onProgress(Step.CONVERTING, null)
                line.startsWith("[download]") && percent >= 0 -> onProgress(Step.DOWNLOADING, percent / 100)
            }
        }
        return dir.listFiles { file -> file.extension == format.extension }?.firstOrNull()
            ?: throw ConversionException(Problem.UNKNOWN, "No ${format.name} was produced")
    }

    private fun execute(request: YoutubeDLRequest, processId: String, callback: ((Float, Long, String) -> Unit)?): String = try {
        engine.read { YoutubeDL.execute(request, processId, callback) }.out
    } catch (e: YoutubeDLException) {
        throw ConversionException(classify(e.message.orEmpty()), errorLine(e.message.orEmpty()))
    }

    companion object {
        private const val SIGSTOP = 19
        private const val RESULTS = 5

        /** One line of JSON for each search. */
        internal fun parseSearches(output: String, searches: Int): List<List<Candidate>> {
            val results = output.lineSequence().filter { it.startsWith("{") }.map { line ->
                val entries = try {
                    ObjectMapper().readTree(line).path("entries")
                } catch (_: JacksonException) {
                    throw ConversionException(Problem.UNKNOWN, "The search results couldn't be read")
                }
                entries.mapNotNull {
                    val id = it.path("id").asText("")
                    if (!YouTubeLink.isVideoId(id)) null
                    else Candidate(id, it.path("title").asText(""), it.path("channel").asText(""), it.path("duration").asInt(0).takeIf { s -> s > 0 })
                }
            }.toList()
            if (results.size != searches) throw ConversionException(Problem.UNKNOWN, "The search results are incomplete")
            return results
        }

        /** The song's name as a file name, safe on every kind of storage and in yt-dlp's name pattern. */
        internal fun fileNameFor(track: Track): String {
            val name = SavedSongs.cleanFolder(track.title).ifEmpty { SavedSongs.cleanFolder(track.artist) }.ifEmpty { "Song" }
            return name.replace("%", "%%")
        }

        /** Written after YouTube's own title and artist, so these win. Quoted the way yt-dlp splits arguments. */
        internal fun tagsFor(track: Track): String {
            fun quote(text: String) = "'" + text.replace(Regex("""\p{Cntrl}+"""), " ").replace("'", "'\"'\"'") + "'"
            val tags = listOf("title=${track.title}") + listOfNotNull(track.artist.ifEmpty { null }?.let { "artist=$it" })
            return tags.joinToString(" ") { "-metadata ${quote(it)}" }
        }

        internal fun classify(output: String): Problem {
            fun has(vararg phrases: String) = phrases.any { output.contains(it, ignoreCase = true) }
            return when {
                has("not a bot", "HTTP Error 429") -> Problem.BOT_CHECK
                has("video unavailable", "private video", "not available in your country", "has been removed", "members-only") ->
                    Problem.UNAVAILABLE
                has("Unable to connect", "Failed to resolve", "No address associated", "Network is unreachable", "timed out", "Connection refused") ->
                    Problem.NETWORK
                else -> Problem.UNKNOWN
            }
        }

        internal fun errorLine(output: String): String? =
            output.lineSequence().lastOrNull { it.startsWith("ERROR:") }?.removePrefix("ERROR:")?.trim()?.take(300)
    }
}
