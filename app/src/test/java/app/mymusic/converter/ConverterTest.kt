package app.mymusic.converter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ConverterTest {
    @Test
    fun `finds the checksum for exactly the right file`() {
        val sums = "aaa  yt-dlp.exe\nBBB  yt-dlp\nccc  yt-dlp.tar.gz\n"
        assertEquals("bbb", EngineUpdater.checksumFor("yt-dlp", sums))
        assertNull(EngineUpdater.checksumFor("yt-dlp_linux", sums))
    }

    @Test
    fun `computes sha256`() {
        val file = File.createTempFile("sum", null).apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", EngineUpdater.sha256(file))
        file.delete()
    }

    @Test
    fun `turns yt-dlp errors into plain problems`() {
        assertEquals(Problem.BOT_CHECK, Converter.classify("ERROR: [youtube] x: Sign in to confirm you’re not a bot."))
        assertEquals(Problem.UNAVAILABLE, Converter.classify("ERROR: [youtube] x: Video unavailable"))
        assertEquals(Problem.NETWORK, Converter.classify("ERROR: Failed to resolve 'www.youtube.com'"))
        assertEquals(Problem.UNKNOWN, Converter.classify("ERROR: something new"))
    }

    @Test
    fun `shows only the last error line`() {
        assertEquals("second", Converter.errorLine("WARNING: a\nERROR: first\nERROR: second\n"))
        assertNull(Converter.errorLine("WARNING: a"))
    }
}
