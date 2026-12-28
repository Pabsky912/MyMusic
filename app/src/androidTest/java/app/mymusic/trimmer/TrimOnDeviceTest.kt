package app.mymusic.trimmer

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.mymusic.converter.Converter
import app.mymusic.library.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Runs the app's own ffmpeg. */
@RunWith(AndroidJUnit4::class)
class TrimOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun cutsAndFadesARealSong() {
        val trimmer = Trimmer(context, Converter(context))
        val source = File(context.cacheDir, "trim-test.wav").apply { writeBytes(tone(seconds = 12)) }
        try {
            val opened = trimmer.open(Song(Uri.fromFile(source), source.name))
            val wave = trimmer.wave(opened)
            assertEquals(12_000.0, wave.durationMs.toDouble(), 100.0)
            assertTrue("quiet start", wave.levels[10] < 0.05f)
            assertTrue("loud later", wave.levels[100] > 0.3f)

            val cut = trimmer.cut(opened, Cut(3_000, 8_000), "It's \"short\" (trimmed)")
            assertEquals(5_000.0, lengthOf(cut), 150.0)
            assertTrue("the silence is gone", trimmer.wave(cut).levels[2] > 0.3f)

            // As MP3, with fades, which needs the encoder.
            val mp3 = File(opened.parentFile, "song.mp3")
            val made = ProcessBuilder(
                File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so").path, "-v", "error", "-y", "-i", opened.path, mp3.path,
            ).apply {
                val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
                environment()["LD_LIBRARY_PATH"] = "$packages/python/usr/lib:$packages/ffmpeg/usr/lib"
            }.start().waitFor()
            assertEquals(0, made)
            assertEquals(5_000.0, lengthOf(trimmer.cut(mp3, Cut(3_000, 8_000), "Copy")), 150.0)
            val faded = trimmer.cut(mp3, Cut(3_000, 11_000, fadeIn = true, fadeOut = true), "It's \"short\" (trimmed)")
            assertEquals(8_000.0, lengthOf(faded), 150.0)
            assertEquals("It's \"short\" (trimmed)", read(faded, MediaMetadataRetriever.METADATA_KEY_TITLE))
            val levels = trimmer.wave(faded).levels
            assertTrue("fades in", levels[3] < levels[80] / 2)
            assertTrue("fades out", levels[levels.size - 4] < levels[80] / 2)
        } finally {
            trimmer.close()
            source.delete()
        }
    }

    private fun lengthOf(file: File) = read(file, MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toDouble()

    private fun read(file: File, key: Int): String? = MediaMetadataRetriever().run {
        setDataSource(file.path)
        extractMetadata(key).also { release() }
    }

    /** Two seconds of silence, then a steady note. */
    private fun tone(seconds: Int): ByteArray {
        val rate = 22_050
        val size = seconds * rate * 2
        val wav = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(size)
        for (i in 0 until seconds * rate) wav.putShort(if (i < 2 * rate) 0 else (16_000 * sin(2 * PI * 440 * i / rate)).toInt().toShort())
        return wav.array()
    }
}
