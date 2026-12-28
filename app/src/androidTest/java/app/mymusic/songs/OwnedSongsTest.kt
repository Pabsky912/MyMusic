package app.mymusic.songs

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.mymusic.HarmonyApp
import app.mymusic.converter.Playlist
import app.mymusic.library.Folder
import app.mymusic.library.MusicLibrary
import app.mymusic.library.OwnLibraries
import app.mymusic.library.SavedSongs
import app.mymusic.library.Song
import app.mymusic.library.SongDeletion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Noticing and deleting songs with the phone's real media storage. Only touches songs it creates. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class OwnedSongsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as HarmonyApp
    private val library = app.library
    private val deletion = SongDeletion(context, library)
    private val created = mutableListOf<Song>()
    private val own = OwnLibraries.newId()

    @After
    fun tidy() {
        // Android 11 refuses to delete a song that's already gone.
        created.filter { SavedSongs(context).exists(it.uri) }.forEach { context.contentResolver.delete(it.uri, null, null) }
        library.own.delete(own)
        listOf(ALBUM, OTHER).forEach(library.links::clear)
        library.removed.clear(folder(ALBUM).id)
    }

    /** Half a second of silence, so the phone can read a length. */
    private fun save(name: String, path: String): Song {
        val sound = ByteArray(8_000)
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36 + sound.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            putInt(8_000).putInt(16_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(sound.size)
        }
        val file = File(context.cacheDir, name).apply { writeBytes(header.array() + sound) }
        return SavedSongs(context).saveIn(path, file, "audio/x-wav").also {
            created += it
            file.delete()
        }
    }

    private fun folder(path: String) = Folder("${MusicLibrary.SAVED_PREFIX}$path", path.substringAfterLast('/'))

    @Test
    fun showsAnOwnedSongInsteadOfDownloadingItAgain() {
        val song = save("Testers - Only Once.wav", ALBUM)
        val wanted = Playlist.Entry("testvideo01", "Only Once (Official Video)", artist = "Testers", seconds = 1)
        val new = Playlist.Entry("testvideo02", "Something Else", artist = "Testers", seconds = 1)
        val owned = app.youTube.owned(listOf(wanted, new)) { false }
        assertEquals(setOf(wanted.id), owned.keys)
        assertFalse(owned.getValue(wanted.id).exact)

        owned.getValue(wanted.id).showIn(OTHER)
        // If you picked the Music folder, the same file has another address there.
        assertEquals(listOf(deletion.placeOf(song.uri)), library.contents(folder(OTHER)).songs.map { deletion.placeOf(it.uri) })
        assertTrue(OTHER in library.contents(MusicLibrary.SAVED).folders.map { it.name })
        assertTrue("Pointing at a song isn't a second file", library.filesUnder(folder(OTHER)).isEmpty())
        owned.getValue(wanted.id).showIn(ALBUM)
        assertEquals("Already in this folder", 1, library.contents(folder(ALBUM)).songs.size)
    }

    @Test
    fun deletesAnAlbumAndNothingElse() {
        val inside = listOf(save("Test one.wav", ALBUM), save("Test two.wav", "$ALBUM/CD 1"))
        val elsewhere = save("Test other.wav", OTHER)
        library.own.create(Folder(own, "Test mine"))
        library.own.add(own, inside + elsewhere)
        library.links.add(ALBUM, "x", elsewhere)
        library.links.add(OTHER, "y", inside[0])

        val album = folder(ALBUM)
        val plan = deletion.plan(album)
        assertEquals(inside.map { it.uri }.toSet(), plan.songs.map { it.uri }.toSet())
        assertEquals(setOf("Test mine", OTHER), plan.alsoIn.map { it.name }.toSet())
        assertNull("Harmony saved these itself", deletion.permission(plan))

        assertTrue(deletion.delete(plan, album).isEmpty())
        assertEquals("Songs from other folders stay", listOf(elsewhere.uri), library.own.songs(own).map { it.uri })
        assertEquals(listOf(elsewhere.uri), library.contents(folder(OTHER)).songs.map { it.uri })
        assertFalse(ALBUM in library.contents(MusicLibrary.SAVED).folders.map { it.name })
        if (android.os.Build.VERSION.SDK_INT >= 30) assertFalse(deletion.folderStays(album))
        assertTrue(context.contentResolver.openInputStream(elsewhere.uri)!!.use { it.read() } >= 0)
    }

    @Test
    fun removesASongFromAPlaylistButKeepsItsFile() {
        val songs = listOf(save("Test one.wav", ALBUM), save("Test two.wav", ALBUM))
        val album = folder(ALBUM)
        library.removed.add(album.id, songs[0])
        val shown = library.contents(album)
        assertEquals(listOf(songs[1]), shown.songs)
        assertEquals(1, shown.removed)
        assertEquals(listOf(songs[1]), library.songsUnder(album))
        assertTrue(SavedSongs(context).exists(songs[0].uri))
        assertEquals("Deleting the album says it goes too", 1, deletion.plan(album).hidden)
        library.removed.clear(album.id)
        assertEquals(songs, library.contents(album).songs)
    }

    @Test
    fun neverOffersToDeleteFromACloudDrive() {
        assertFalse(deletion.canDelete(Folder("mymusic:cloud/onedrive/A", "Cloud")))
        assertFalse(deletion.canDelete(Song(Uri.parse("harmony-cloud://onedrive/A"), "a.mp3")))
        assertFalse(deletion.canDelete(MusicLibrary.HOME))
        assertTrue(library.filesUnder(Folder("mymusic:cloud/onedrive/A", "Cloud")).isEmpty())
    }

    @Test
    fun remembersFavourites() {
        val song = save("Test liked.wav", ALBUM)
        library.own.toggleFavourite(song)
        assertTrue(song.uri.toString() in library.own.favourites.value)
        assertEquals(OwnLibraries.FAVOURITES, library.contents(MusicLibrary.HOME).folders.first().id)
        deletion.delete(deletion.plan(song), null)
        assertFalse(song.uri.toString() in library.own.favourites.value)
    }

    private companion object {
        const val ALBUM = "Test_Harmony Album"
        const val OTHER = "Test_Harmony Other"
    }
}
