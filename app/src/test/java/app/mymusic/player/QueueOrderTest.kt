package app.mymusic.player

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class QueueOrderTest {
    /** Songs in capitals were added by the owner. */
    private val added = { song: String -> song == song.uppercase() }

    private fun Arranged<String>.all() = before + current + after

    @Test
    fun `queues the whole playlist from the tapped song`() {
        val album = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "d", "a", "b"), QueueOrder.from(album, 2, emptyList()))
        assertEquals(listOf("d", "X", "a", "b", "c"), QueueOrder.from(album, 3, listOf("X")))
        assertEquals(album, QueueOrder.from(album, 0, emptyList()))
    }

    @Test
    fun `counts only added songs waiting right after the playing one`() {
        assertEquals(2, QueueOrder.waiting(listOf("A", "b", "C", "D", "e", "F"), 1, added))
        assertEquals(0, QueueOrder.waiting(listOf("a"), 0, added))
    }

    @Test
    fun `added songs keep their turn when shuffling`() {
        val songs = listOf("a", "b", "X", "Y") + ('c'..'z').map { it.toString() }
        val shuffled = QueueOrder.shuffled(songs, 1, Random(1), added)
        assertEquals(listOf("b", "X", "Y"), shuffled.all().take(3))
        assertEquals("Nothing is lost", songs.sorted(), shuffled.all().sorted())
    }

    @Test
    fun `goes back to the album's order`() {
        val songs = listOf("a", "b", "c", "d", "e")
        val shuffled = QueueOrder.shuffled(songs, 2, Random(3), added).all()
        val restored = QueueOrder.restored(shuffled, 0, songs, { it }, added)
        assertEquals("c", restored.current)
        assertEquals(songs, restored.all())
        // Two songs later, with two added ones waiting.
        val now = shuffled[2]
        val later = QueueOrder.restored(shuffled.take(3) + listOf("X", "Y") + shuffled.drop(3), 2, songs, { it }, added)
        assertEquals(now, later.current)
        assertEquals(listOf("X", "Y"), later.after.take(2))
        assertEquals(songs, later.all() - setOf("X", "Y"))
    }

    @Test
    fun `copes with one song twice`() {
        val songs = listOf("a", "b", "a")
        val shuffled = QueueOrder.shuffled(songs, 0, Random(5), added).all()
        assertEquals(songs, QueueOrder.restored(shuffled, 0, songs, { it }, added).all())
    }
}
