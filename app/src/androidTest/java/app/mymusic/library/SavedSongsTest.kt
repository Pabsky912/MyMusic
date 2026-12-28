package app.mymusic.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Uses the phone's real media storage, and deletes only the songs it creates. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class SavedSongsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val saved = SavedSongs(context)
    private val created = mutableListOf<Song>()

    @After
    fun deleteCreated() = created.forEach { context.contentResolver.delete(it.uri, null, null) }

    private fun save(name: String, folder: String): Song {
        val file = File(context.cacheDir, name).apply { writeBytes(name.toByteArray()) }
        return saved.save(file, "audio/mpeg", folder).also {
            created += it
            file.delete()
        }
    }

    @Test
    fun savesPlaylistsIntoTheirOwnFolders() {
        val folder = "Test Éxitos 50 off"
        val ten = save("10 Ten.mp3", "Test: Éxitos 50% off")
        save("2 Two.mp3", "Test: Éxitos 50% off")
        val loose = save("Test loose.mp3", "")

        assertTrue(folder in saved.folders())
        assertEquals(listOf("2 Two.mp3", "10 Ten.mp3"), saved.list(folder).map { it.fileName })
        assertTrue(loose.uri in saved.list().map { it.uri })
        assertFalse(ten.uri in saved.list().map { it.uri })
        assertFalse(saved.isEmpty())
        assertArrayEquals("10 Ten.mp3".toByteArray(), context.contentResolver.openInputStream(ten.uri)!!.use { it.readBytes() })
    }

    @Test
    fun noticesWhenASongIsDeleted() {
        val song = save("Test gone.mp3", "Test")
        assertTrue(saved.exists(song.uri))
        context.contentResolver.delete(song.uri, null, null)
        created -= song
        assertFalse(saved.exists(song.uri))
    }

    @Test
    fun keepsBothSongsWithTheSameName() {
        val first = save("Test same.mp3", "Test")
        val second = save("Test same.mp3", "Test")
        assertTrue(first.uri != second.uri)
        assertEquals(2, saved.list("Test").count { it.uri == first.uri || it.uri == second.uri })
    }
}
