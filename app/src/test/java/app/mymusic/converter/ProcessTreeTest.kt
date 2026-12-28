package app.mymusic.converter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProcessTreeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun process(pid: Int, parent: Int, name: String, command: String) = File(folder.root, "$pid").run {
        mkdir()
        File(this, "stat").writeText("$pid ($name) S $parent 1 1 0")
        File(this, "cmdline").writeText(command)
    }

    @Test
    fun `finds only what one song started`() {
        process(10, 1, "app.mymusic", "app.mymusic")
        process(20, 10, "libpython.so", "libpython.so\u0000--output\u0000/cache/song-a/x")
        process(21, 20, "odd) name (", "libqjs.so")
        process(22, 21, "sh", "sh")
        process(30, 10, "libpython.so", "libpython.so\u0000--output\u0000/cache/song-b/x")
        process(5, 30, "libffmpeg.so", "libffmpeg.so\u0000/cache/song-b/x.mp3")
        File(folder.root, "self").mkdir()

        val tree = ProcessTree(folder.root)
        assertEquals(20, tree.find("song-a"))
        assertEquals(listOf(21, 22), tree.descendants(20).sorted())
        assertEquals("yt-dlp, not its ffmpeg", 30, tree.find("song-b"))
        assertEquals(listOf(5), tree.descendants(30))
        assertNull(tree.find("song-c"))
    }
}
