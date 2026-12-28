package app.mymusic.songs

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistsTest {
    @Test
    fun `works out who a song is by`() {
        assertEquals("Queen", Artists.of(SongFacts("Queen - Bohemian Rhapsody (Official Video)", "Queen Official")))
        assertEquals("Queen", Artists.of(SongFacts("Bohemian Rhapsody - Queen", "Queen")))
        assertEquals("Shakira", Artists.of(SongFacts("Shakira - Antología", "Lyrics Channel")))
        assertEquals("Adele", Artists.of(SongFacts("Hello", "Adele - Topic")))
        assertEquals("Carlos Vives", Artists.of(SongFacts("La Bicicleta", "Carlos Vives, Shakira")))
        assertEquals("Tyler, The Creator", Artists.of(SongFacts("EARFQUAKE", "Tyler, The Creator")))
        assertEquals("AC/DC", Artists.of(SongFacts("Thunderstruck", "AC/DC")))
        assertEquals("Simon & Garfunkel", Artists.of(SongFacts("The Boxer", "Simon & Garfunkel")))
        assertEquals(null, Artists.of(SongFacts("Hotel California - Live at MTV")))
    }

    @Test
    fun `puts different spellings together and unknown artists last`() {
        val songs = listOf(SongFacts("X"), SongFacts("Despacito", "LuisFonsiVEVO"), SongFacts("Luis Fonsi - Despacito", "LuisFonsiVEVO"), SongFacts("Hello", "adele"), SongFacts("Skyfall", "Adele"), SongFacts("Easy", "Adele"))
        val groups = Artists.group(songs) { it }
        assertEquals(listOf("Adele", "Luis Fonsi", null), groups.map { it.name })
        assertEquals(listOf(3, 2, 1), groups.map { it.songs.size })
    }
}
