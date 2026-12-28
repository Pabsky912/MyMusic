package app.mymusic.library

import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class SongFileProviderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver

    @Test
    fun sharedFilesKeepTheirNameAndContents() {
        val name = "Test Canción #1 100% (Live).mp3"
        val file = File(context.cacheDir, name).apply { writeText("the song") }
        val song = SavedSongs(context).save(file, "audio/mpeg", "Test")
        file.delete()
        try {
            val uri = SongFileProvider.uriFor(song)
            assertEquals("application/x-mp3", resolver.getType(uri))
            // Known labels would be shown by their usual ending, so these must be unknown or match the song.
            for (ending in listOf("mp3", "m4a", "flac", "ogg", "opus", "wav")) {
                val usual = MimeTypeMap.getSingleton().getExtensionFromMimeType(SongFileProvider.typeOf("Song.$ending"))
                assertTrue("$ending is shown as $usual", usual == null || usual == ending)
            }
            resolver.query(uri, null, null, null, null)!!.use {
                it.moveToFirst()
                assertEquals(name, it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
                assertEquals(8L, it.getLong(it.getColumnIndexOrThrow(OpenableColumns.SIZE)))
            }
            assertArrayEquals("the song".toByteArray(), resolver.openInputStream(uri)!!.use { it.readBytes() })
        } finally {
            resolver.delete(song.uri, null, null)
        }
    }

    @Test(expected = FileNotFoundException::class)
    fun refusesAnythingThatIsNotASong() {
        resolver.openInputStream(SongFileProvider.uriFor(Song(Uri.parse("file:///data/data/app.mymusic/shared_prefs/looks.xml"), "x.mp3")))
    }
}
