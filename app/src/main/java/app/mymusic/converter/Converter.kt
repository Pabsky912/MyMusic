package app.mymusic.converter

import android.content.Context
import android.net.Uri
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException

enum class Step { PREPARING, UPDATING, DOWNLOADING, CONVERTING, SAVING }

enum class Problem { BAD_LINK, NETWORK, BOT_CHECK, UNAVAILABLE, SAVE, UNKNOWN }

class ConversionException(val problem: Problem, val detail: String?) : Exception(detail)

/** Runs yt-dlp and ffmpeg on the phone. All functions block, so call them off the main thread. */
class Converter(private val context: Context) {
    private val updater = EngineUpdater(context)
    private val workDir = File(context.cacheDir, "converted")

    /** A finished song that hasn't been saved yet. It survives Android closing the app. */
    fun pendingSong(): File? = workDir.listFiles { file -> file.extension == "mp3" }?.firstOrNull()

    fun discard() {
        workDir.deleteRecursively()
    }

    /** [link] must come from [YouTubeLink.parse]. */
    fun convert(link: String, processId: String, isCancelled: () -> Boolean, onProgress: (Step, Float?) -> Unit): File {
        onProgress(Step.PREPARING, null)
        YoutubeDL.init(context)
        FFmpeg.init(context)

        var checked = false
        if (updater.isDue()) {
            onProgress(Step.UPDATING, null)
            // Without an update the installed version may still work, so carry on.
            checked = runCatching { updater.update() }.isSuccess
        }
        return try {
            run(link, processId, isCancelled, onProgress)
        } catch (e: ConversionException) {
            // An outdated yt-dlp is the usual cause of odd failures: update once and retry.
            if (e.problem != Problem.UNKNOWN || checked) throw e
            onProgress(Step.UPDATING, null)
            if (!runCatching { updater.update() }.getOrDefault(false)) throw e
            run(link, processId, isCancelled, onProgress)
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

    private fun run(link: String, processId: String, isCancelled: () -> Boolean, onProgress: (Step, Float?) -> Unit): File {
        discard()
        workDir.mkdirs()
        if (isCancelled()) throw YoutubeDL.CanceledException()
        onProgress(Step.DOWNLOADING, null)
        val request = YoutubeDLRequest(link)
            .addOption("--ignore-config")
            .addOption("--no-playlist")
            .addOption("--format", "bestaudio/best")
            .addOption("--extract-audio")
            .addOption("--audio-format", "mp3")
            .addOption("--audio-quality", "0")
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
        return pendingSong() ?: throw ConversionException(Problem.UNKNOWN, "No MP3 was produced")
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
