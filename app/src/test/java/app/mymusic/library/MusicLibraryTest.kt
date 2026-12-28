package app.mymusic.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLibraryTest {
    @Test
    fun `sorts numbers by value and ignores capitals`() {
        val names = listOf("10 Ten", "b", "2 Two", "A", "1 One", "Track 9", "track 10", "00000000000000000000003 Three")
        assertEquals(
            listOf("1 One", "2 Two", "00000000000000000000003 Three", "10 Ten", "A", "b", "Track 9", "track 10"),
            names.sortedWith(NaturalOrder),
        )
    }

    @Test
    fun `makes safe folder names from playlist titles`() {
        assertEquals("AC DC Best of 100", SavedSongs.cleanFolder("AC/DC: Best of 100%"))
        assertEquals("secret", SavedSongs.cleanFolder("../..secret.."))
        assertEquals("Éxitos ñ 日本", SavedSongs.cleanFolder(" Éxitos ñ 日本 "))
        assertEquals("", SavedSongs.cleanFolder("???"))
    }

    @Test
    fun `recognises songs by type or by name`() {
        assertTrue(MusicLibrary.isAudio("song", "audio/mpeg"))
        assertTrue(MusicLibrary.isAudio("Song.OPUS", "application/octet-stream"))
        assertFalse(MusicLibrary.isAudio("cover.jpg", "image/jpeg"))
        assertFalse(MusicLibrary.isAudio("list.m3u", "audio/x-mpegurl"))
        assertFalse(MusicLibrary.isAudio("mp3", ""))
    }

    @Test
    fun `knows where folders are on the phone`() {
        assertEquals("Music/Harmony", MusicLibrary.placeOf(MusicLibrary.SAVED))
        assertEquals("Music/Harmony/Album/CD 1", MusicLibrary.placeOf(Folder("mymusic:saved/Album/CD 1", "CD 1")))
        assertEquals("Music/Fiesta", MusicLibrary.placeOf(Folder("primary:Music/Fiesta", "Fiesta")))
        assertEquals(null, MusicLibrary.placeOf(Folder("1234-5678:Music", "Music")))
        assertEquals(null, MusicLibrary.placeOf(Folder("mymusic:cloud/onedrive/1", "Rock")))
    }

    @Test
    fun `keeps your order and puts new songs at the end`() {
        val order = listOf("c", "gone", "a")
        assertEquals(listOf("c", "a", "b", "d"), SongOrder.arranged(listOf("a", "b", "c", "d"), order) { it })
        assertEquals(listOf("a", "b"), SongOrder.arranged(listOf("a", "b"), emptyList()) { it })
    }

    @Test
    fun `knows what is inside a folder being deleted`() {
        val album = Folder("mymusic:saved/Rock", "Rock")
        assertTrue(SongDeletion.isInside("mymusic:saved/Rock", album))
        assertTrue(SongDeletion.isInside("mymusic:saved/Rock/CD 1", album))
        assertFalse(SongDeletion.isInside("mymusic:saved/Rock 2", album))
        assertTrue(SongDeletion.isInside("mymusic:saved/Rock", MusicLibrary.SAVED))
        assertFalse(SongDeletion.isInside("mymusic:own/x", MusicLibrary.SAVED))
    }

    @Test
    fun `finds saved folders however they were opened`() {
        assertEquals("", MusicLibrary.savedPathOf("primary:Music/Harmony"))
        assertEquals("Rock/CD 1", MusicLibrary.savedPathOf(Folder("primary:Music/Harmony/Rock/CD 1", "CD 1")))
        assertEquals("Rock", MusicLibrary.savedPathOf(Folder("mymusic:saved/Rock", "Rock")))
        assertEquals(null, MusicLibrary.savedPathOf("primary:Music/Harmony2"))
    }
}
