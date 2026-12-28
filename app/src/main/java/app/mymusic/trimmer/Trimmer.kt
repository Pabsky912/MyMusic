package app.mymusic.trimmer

import android.content.Context
import app.mymusic.converter.Converter
import app.mymusic.library.Song
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** The loudness of a song over time, for drawing. One value from 0 to 1 for every [STEP_MS]. */
class Wave(val levels: FloatArray) {
    val durationMs get() = levels.size * STEP_MS.toLong()

    /** The loudest moment in each of [count] equal parts. */
    fun bars(count: Int): FloatArray = FloatArray(count) { i ->
        val from = (i.toLong() * levels.size / count).toInt()
        val to = ((i + 1L) * levels.size / count).toInt().coerceAtLeast(from + 1).coerceAtMost(levels.size)
        var most = 0f
        for (j in from until to) most = maxOf(most, levels[j])
        most
    }

    companion object {
        const val STEP_MS = 50
    }
}

data class Cut(val startMs: Long, val endMs: Long, val fadeIn: Boolean = false, val fadeOut: Boolean = false)

/** Shortens songs on the phone with the converter's ffmpeg. The original file is never changed. */
class Trimmer(private val context: Context, private val converter: Converter) {
    private val root = File(context.cacheDir, "trimming")
    @Volatile private var dir = root

    /** Copies the song to where ffmpeg can read it. Only one song is trimmed at a time. */
    @Throws(IOException::class)
    fun open(song: Song): File {
        close()
        // A new folder each time, so clearing up after one song can never touch the next.
        dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        val copy = File(dir, "song.${song.fileName.substringAfterLast('.', "mp3").lowercase().filter { it.isLetterOrDigit() }}")
        val input = try {
            context.contentResolver.openInputStream(song.uri)
        } catch (e: RuntimeException) {
            throw IOException(e)
        } ?: throw IOException("Song can't be read")
        input.use { from -> copy.outputStream().use { from.copyTo(it) } }
        return copy
    }

    fun close() {
        root.listFiles()?.forEach { it.deleteRecursively() }
    }

    /** Decodes the whole song, roughly. Quick, because it's reduced to a low sample rate. */
    @Throws(IOException::class)
    fun wave(file: File): Wave {
        val process = ffmpeg("-i", file.path, "-map", "0:a:0", "-ac", "1", "-ar", "$RATE", "-f", "s16le", "-")
        // Nothing reads the messages, so they mustn't fill the pipe.
        process.redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
        val running = process.start()
        try {
            val levels = running.inputStream.use { WaveReader().read(it) }
            running.waitFor()
            if (levels.isEmpty()) throw IOException("No sound found")
            return Wave(levels)
        } finally {
            running.destroyForcibly()
        }
    }

    /** Without fades, the sound is copied as it is, so nothing is lost. */
    @Throws(IOException::class)
    fun cut(file: File, cut: Cut, title: String): File {
        val out = File(dir, "cut.${file.extension}")
        val log = File(dir, "log.txt")
        val running = ffmpeg(*arguments(file.path, cut, title).toTypedArray(), out.path)
            .redirectErrorStream(true).redirectOutput(log).start()
        try {
            if (!running.waitFor(5, TimeUnit.MINUTES)) throw IOException("Trimming took too long")
            if (running.exitValue() != 0 || out.length() == 0L) throw IOException(log.readLines().lastOrNull { it.isNotBlank() })
        } finally {
            running.destroyForcibly()
        }
        return out
    }

    private fun ffmpeg(vararg arguments: String): ProcessBuilder {
        converter.prepare()
        // Where the converter library unpacks ffmpeg and the files it needs.
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val program = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        return ProcessBuilder(listOf(program.path, "-v", "error", "-nostdin", "-y") + arguments).apply {
            environment()["LD_LIBRARY_PATH"] = "$packages/python/usr/lib:$packages/ffmpeg/usr/lib"
        }
    }

    companion object {
        private const val RATE = 8000
        const val FADE_MS = 3000L
        const val SHORTEST_MS = 1000L

        /** Fading means encoding again, which is only set up for these. */
        fun canFade(song: Song) = encoder(song.fileName.substringAfterLast('.')) != null

        private fun encoder(extension: String): List<String>? = when (extension.lowercase()) {
            "mp3" -> listOf("libmp3lame", "-q:a", "0")
            "m4a" -> listOf("aac", "-b:a", "192k")
            "flac" -> listOf("flac")
            else -> null
        }

        /** The song is given twice: once cut, for the sound, and once whole, for its cover and details. */
        internal fun arguments(path: String, cut: Cut, title: String): List<String> {
            val length = cut.endMs - cut.startMs
            val fade = minOf(FADE_MS, length / 2)
            val fades = listOfNotNull(
                if (cut.fadeIn) "afade=t=in:d=${seconds(fade)}" else null,
                if (cut.fadeOut) "afade=t=out:st=${seconds(length - fade)}:d=${seconds(fade)}" else null,
            )
            val extension = path.substringAfterLast('.')
            // Copied FLAC keeps saying it has its old length, so it's encoded again, which loses nothing.
            val sound = encoder(extension).takeIf { fades.isNotEmpty() || extension == "flac" } ?: listOf("copy")
            return listOf("-ss", seconds(cut.startMs), "-t", seconds(length), "-i", path, "-i", path) +
                listOf("-map", "0:a:0", "-map", "1:v?", "-map_metadata", "1", "-metadata", "title=$title") +
                listOf("-c:v", "copy", "-disposition:v", "attached_pic", "-c:a") + sound +
                (if (fades.isEmpty()) emptyList() else listOf("-af", fades.joinToString(",")))
        }

        private fun seconds(ms: Long) = "${ms / 1000}.${(ms % 1000).toString().padStart(3, '0')}"
    }

    /** Turns 16-bit sound into one level per [Wave.STEP_MS]. */
    internal class WaveReader {
        fun read(input: java.io.InputStream): FloatArray {
            val samples = RATE * Wave.STEP_MS / 1000
            val block = ByteArray(samples * 2)
            var levels = FloatArray(4096)
            var count = 0
            while (true) {
                var filled = 0
                while (filled < block.size) {
                    val read = input.read(block, filled, block.size - filled)
                    if (read < 0) break
                    filled += read
                }
                if (filled < 2) break
                var most = 0
                for (i in 0 until filled - 1 step 2) most = maxOf(most, abs((block[i + 1].toInt() shl 8) or (block[i].toInt() and 0xFF)))
                if (count == levels.size) levels = levels.copyOf(count * 2)
                levels[count++] = most / 32768f
                if (filled < block.size) break
            }
            return levels.copyOf(count)
        }
    }
}
