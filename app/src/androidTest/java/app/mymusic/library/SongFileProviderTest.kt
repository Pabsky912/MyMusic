package app.mymusic.library

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
            assertEquals("audio/mpeg", resolver.getType(uri))
            val sheet = SendSongs.chooser(context, listOf(song))
            @Suppress("DEPRECATION") val shared = sheet.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals("audio/mpeg", shared.type)
            assertEquals(uri, shared.clipData!!.getItemAt(0).uri)
            // Songs that went through WhatsApp under this label open in Harmony.
            val opened = Intent(Intent.ACTION_VIEW).setDataAndType(uri, SongFileProvider.fileTypeOf(name)).setPackage(context.packageName)
            assertEquals("application/x-mp3", opened.type)
            assertEquals("app.mymusic.MainActivity", opened.resolveActivity(context.packageManager)?.className)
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
