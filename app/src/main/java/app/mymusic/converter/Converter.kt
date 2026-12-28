package app.mymusic.converter

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import app.mymusic.library.SavedSongs
import app.mymusic.library.Song
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException

enum class Step { PREPARING, UPDATING, DOWNLOADING, CONVERTING, SAVING }

/** M4A is the sound as YouTube stores it, so there is nothing to convert. MP3 plays on more devices. */
enum class AudioFormat(val extension: String, val mimeType: String) {
    MP3("mp3", "audio/mpeg"),
    M4A("m4a", "audio/mp4"),
}

enum class Problem { BAD_LINK, NETWORK, BOT_CHECK, UNAVAILABLE, SAVE, NO_SAVE_SCREEN, UNKNOWN }

class ConversionException(val problem: Problem, val detail: String?) : Exception(detail)

/** Runs yt-dlp and ffmpeg on the phone. All functions block, so call them off the main thread. */
class Converter(private val context: Context) {
    private val updater = EngineUpdater(context)
    private val workDir = File(context.cacheDir, "converting")
    private val doneDir = File(context.cacheDir, "converted")

    /** A finished song that hasn't been saved yet. It survives Android closing the app. */
    fun pendingSong(): File? = doneDir.listFiles()?.firstOrNull()

    fun discard() {
        workDir.deleteRecursively()
        doneDir.deleteRecursively()
    }

    /** Unpacks Python and ffmpeg. Only slow the first time after installing; makes no connections. */
    @Synchronized
    fun prepare() {
        YoutubeDL.init(context)
        FFmpeg.init(context)
    }

    /** Keeps yt-dlp current. Run after a conversion; locked so it never swaps yt-dlp while it's in use. */
    @Synchronized
    fun updateIfDue() {
        if (updater.isDue()) runCatching { updater.update() }
    }

    /** [link] must come from [YouTubeLink.parse]. */
    @Synchronized
    fun convert(
        link: String,
        format: AudioFormat,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (Step, Float?) -> Unit,
    ): File {
        onProgress(Step.PREPARING, null)
        prepare()

        // The yt-dlp packed in the app is old, so the very first conversion needs an update.
        var checked = false
        if (updater.neverUpdated()) {
            onProgress(Step.UPDATING, null)
            // Without an update the installed version may still work, so carry on.
            checked = runCatching { updater.update() }.isSuccess
        }
        return try {
            run(link, format, processId, isCancelled, onProgress)
        } catch (e: ConversionException) {
            // An outdated yt-dlp is the usual cause of odd failures: update once and retry.
            if (e.problem != Problem.UNKNOWN || checked) throw e
            onProgress(Step.UPDATING, null)
            if (!runCatching { updater.update() }.getOrDefault(false)) throw e
            run(link, format, processId, isCancelled, onProgress)
        }
    }

    fun cancel(processId: String) {
        YoutubeDL.destroyProcessById(processId)
    }

    @Throws(IOException::class)
    fun save(song: File, destination: Uri) {
        val output = context.contentResolver.openOutputStream(destination, "w") ?: throw IOException("No output")
        output.use { out -> song.inputStream().use { it.copyTo(out) } }
    }

    /** Puts the song in the app's own library. */
    @RequiresApi(Build.VERSION_CODES.Q)
    @Throws(IOException::class)
    fun saveToLibrary(song: File): Song {
        val format = AudioFormat.entries.first { it.extension == song.extension }
        return SavedSongs(context).save(song, format.mimeType)
    }

    private fun run(
        link: String,
        format: AudioFormat,
        processId: String,
        isCancelled: () -> Boolean,
        onProgress: (Step, Float?) -> Unit,
    ): File {
        discard()
        workDir.mkdirs()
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
            .addOption("--output", "${workDir.absolutePath}/%(title).150B.%(ext)s")
        try {
            YoutubeDL.execute(request, processId) { percent, _, line ->
                when {
                    line.startsWith("[ExtractAudio]") -> onProgress(Step.CONVERTING, null)
                    line.startsWith("[download]") && percent >= 0 -> onProgress(Step.DOWNLOADING, percent / 100)
                }
            }
        } catch (e: YoutubeDLException) {
            throw ConversionException(classify(e.message.orEmpty()), errorLine(e.message.orEmpty()))
        }
        // Moved only once complete, so a half-finished file is never offered for saving.
        val song = workDir.listFiles { file -> file.extension == format.extension }?.firstOrNull()
            ?: throw ConversionException(Problem.UNKNOWN, "No ${format.name} was produced")
        doneDir.mkdirs()
        val finished = File(doneDir, song.name)
        if (!song.renameTo(finished)) throw ConversionException(Problem.UNKNOWN, "Couldn't keep the finished song")
        workDir.deleteRecursively()
        return finished
    }

    companion object {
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
