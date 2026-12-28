package app.mymusic.songs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SameSongTest {
    private fun assertSame(a: SongFacts, b: SongFacts) = assertTrue("$a should be $b", SameSong.same(a, b) && SameSong.same(b, a))

    private fun assertDifferent(a: SongFacts, b: SongFacts) = assertFalse("$a shouldn't be $b", SameSong.same(a, b) || SameSong.same(b, a))

    @Test
    fun `recognises a song under different names`() {
        val song = SongFacts("Bohemian Rhapsody", "Queen", 355)
        assertSame(song, SongFacts("Queen - Bohemian Rhapsody (Official Video)", "Queen Official", 359))
        assertSame(song, SongFacts("01 - Bohemian Rhapsody", "Queen", 354))
        assertSame(song, SongFacts("Bohemian Rhapsody - Remastered 2011", "Queen - Topic", 355))
        assertSame(SongFacts("Shakira - Antología", null, 256), SongFacts("ANTOLOGIA", "Shakira", 257))
        assertSame(SongFacts("Thunderstruck", "AC/DC", 292), SongFacts("Thunderstruck", "ACDC", 292))
        assertSame(SongFacts("La Bicicleta (feat. Shakira)", "Carlos Vives", 227), SongFacts("Carlos Vives - La Bicicleta", null, 228))
    }

    @Test
    fun `keeps versions, other artists and other lengths apart`() {
        val song = SongFacts("Hotel California", "Eagles", 391)
        assertDifferent(song, SongFacts("Hotel California (Live)", "Eagles", 391))
        assertDifferent(song, SongFacts("Hotel California - Live at MTV (Official Video)", "Eagles", 391))
        assertDifferent(song, SongFacts("Hotel California (Cover)", "Eagles", 391))
        assertDifferent(song, SongFacts("Hotel California", "Gipsy Kings", 391))
        assertDifferent(song, SongFacts("Hotel California", "Eagles", 431))
        assertDifferent(song, SongFacts("New Kid in Town", "Eagles", 391))
    }

    @Test
    fun `needs more proof when details are missing`() {
        assertDifferent(SongFacts("Intro"), SongFacts("Intro"))
        assertDifferent(SongFacts("Hello", "Adele", 295), SongFacts("Hello", null, 250))
        assertSame(SongFacts("Hello", "Adele", 295), SongFacts("Hello", null, 296))
        assertSame(SongFacts("Hello", "Adele", 295), SongFacts("Hello", "Adele"))
        assertSame(SongFacts("Intro", bytes = 4_000_000), SongFacts("Intro", bytes = 4_000_000))
        assertDifferent(SongFacts("Track 1", bytes = 4_000_000), SongFacts("Track 2", bytes = 4_000_000))
    }

    @Test
    fun `numbers in titles aren't track numbers`() {
        assertSame(SongFacts("99 Luftballons", "Nena", 232), SongFacts("Nena - 99 Luftballons", null, 232))
        assertDifferent(SongFacts("99 Luftballons", "Nena", 232), SongFacts("Luftballons", "Nena", 232))
        assertDifferent(SongFacts("Symphony No. 5", "Beethoven", 400), SongFacts("Symphony No. 6", "Beethoven", 400))
        assertDifferent(SongFacts("1979", "Artist", 200), SongFacts("1984", "Artist", 200))
    }

    @Test
    fun `groups copies and keeps the order`() {
        val songs = listOf(SongFacts("B", "X", 100), SongFacts("A", "X", 100), SongFacts("X - B", null, 101), SongFacts("B", "Y", 100))
        assertEquals(listOf(listOf(0, 2), listOf(1), listOf(3)), SameSong.group(songs) { it }.map { group -> group.map(songs::indexOf) })
    }

    @Test
    fun `is quick with a big library`() {
        val songs = (1..20_000).map { SongFacts("Song number $it", "Artist ${it % 50}", 200) }
        val start = System.nanoTime()
        assertEquals(20_000, SameSong.group(songs) { it }.size)
        assertTrue((System.nanoTime() - start) / 1e9 < 10)
    }
}
