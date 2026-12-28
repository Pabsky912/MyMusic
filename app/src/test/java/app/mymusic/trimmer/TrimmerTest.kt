package app.mymusic.trimmer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimmerTest {
    @Test
    fun `copies the sound unless it fades`() {
        val plain = Trimmer.arguments("/a/song.mp3", Cut(5_050, 65_000), "Song").joinToString(" ")
        assertTrue(plain, plain.startsWith("-ss 5.050 -t 59.950 -i /a/song.mp3 -i /a/song.mp3 "))
        assertTrue(plain, plain.endsWith("-c:a copy"))
        val faded = Trimmer.arguments("/a/song.mp3", Cut(0, 60_000, fadeIn = true, fadeOut = true), "Song").joinToString(" ")
        assertTrue(faded, faded.endsWith("-c:a libmp3lame -q:a 0 -af afade=t=in:d=3.000,afade=t=out:st=57.000:d=3.000"))
        val short = Trimmer.arguments("/a/song.m4a", Cut(0, 2_000, fadeOut = true), "Song").joinToString(" ")
        assertTrue(short, short.endsWith("-af afade=t=out:st=1.000:d=1.000"))
    }

    @Test
    fun `turns sound into bars`() {
        // 100 ms of silence, then 50 ms at half volume.
        val sound = ByteArray(800 * 2) + ByteArray(400 * 2) { if (it % 2 == 1) 0x40 else 0 }
        val wave = Wave(Trimmer.WaveReader().read(sound.inputStream()))
        assertEquals(150, wave.durationMs)
        assertArrayEquals(floatArrayOf(0f, 0f, 0.5f), wave.levels, 0.001f)
        assertArrayEquals(floatArrayOf(0f, 0.5f), Wave(floatArrayOf(0f, 0f, 0.5f, 0.1f)).bars(2), 0.001f)
        assertEquals(10, wave.bars(10).size)
    }

    @Test
    fun `small helpers`() {
        assertTrue(nearestIsStart(10f, 0f, 100f))
        assertFalse(nearestIsStart(90f, 0f, 100f))
        assertFalse(nearestIsStart(60f, 50f, 50f))
        assertEquals("3:05.2", time(185_250))
        assertEquals(65_000L, parseTime("1:05"))
        assertEquals(65_500L, parseTime(" 65.5 "))
        assertEquals(185_250L, parseTime("3:05,25"))
        for (wrong in listOf("", "1:75", "a", "1:", "-3")) assertEquals(wrong, null, parseTime(wrong))
        assertEquals("Road Trip", TrimViewModel.harmonyFolderIn("primary:Music/Harmony/Road Trip/Song.mp3"))
        assertEquals("Album/CD 1", TrimViewModel.harmonyFolderIn("primary:Music/Harmony/Album/CD 1/Song.mp3"))
        assertEquals("", TrimViewModel.harmonyFolderIn("primary:Music/Harmony/Song.mp3"))
        assertEquals("", TrimViewModel.harmonyFolderIn("primary:Music/Rock/Song.mp3"))
    }
}
