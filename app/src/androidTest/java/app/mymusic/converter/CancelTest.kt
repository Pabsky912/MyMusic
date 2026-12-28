package app.mymusic.converter

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import kotlin.concurrent.thread

/** Runs the real yt-dlp against a file served by the phone itself, so it needs no internet. */
@RunWith(AndroidJUnit4::class)
class CancelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun cancellingAlsoStopsHelperPrograms() {
        val converter = Converter(context)
        converter.prepare()
        val id = UUID.randomUUID().toString()
        val tree = ProcessTree()
        var result: Throwable? = null

        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) { serveAudio(server) }
            val request = YoutubeDLRequest("http://127.0.0.1:${server.localPort}/song.mp3")
                .addOption("--ignore-config")
                .addOption("--downloader", "ffmpeg")
                .addOption("--output", "${context.cacheDir}/$id/%(title)s.%(ext)s")
            val run = thread { result = runCatching { YoutubeDL.execute(request, id, null) }.exceptionOrNull() }

            // The download never finishes, so ffmpeg keeps running until it's stopped.
            waitFor(150_000) { ffmpeg(id) != null || !run.isAlive }
            assertNotNull("yt-dlp never started ffmpeg: $result", ffmpeg(id))
            converter.cancel(id)
            run.join(10_000)
        }

        assertTrue("$result", result is YoutubeDL.CanceledException)
        waitFor(5_000) { tree.find(id) == null }
        assertEquals("still running", null, tree.find(id))
        File(context.cacheDir, id).deleteRecursively()
    }

    private fun ffmpeg(id: String): Int? {
        val tree = ProcessTree()
        return tree.find(id)?.let { ytDlp -> tree.descendants(ytDlp).firstOrNull { "$id/" in commandOf(it) } }
    }

    /** Empty if the program has just ended. */
    private fun commandOf(pid: Int) = runCatching { File("/proc/$pid/cmdline").readText() }.getOrDefault("")

    private fun waitFor(timeoutMs: Long, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (!done() && SystemClock.elapsedRealtime() < end) Thread.sleep(200)
    }

    /** Sends the start of a song and then nothing more. */
    private fun serveAudio(server: ServerSocket) {
        while (true) {
            val socket = runCatching { server.accept() }.getOrNull() ?: return
            thread(isDaemon = true) {
                runCatching {
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) Unit
                    val header = "HTTP/1.1 200 OK\r\nContent-Type: audio/mpeg\r\nContent-Length: 9000000\r\nConnection: close\r\n\r\n"
                    socket.getOutputStream().write(header.toByteArray() + ByteArray(1000))
                }
            }
        }
    }
}
