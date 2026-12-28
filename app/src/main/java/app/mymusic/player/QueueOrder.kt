package app.mymusic.player

import kotlin.random.Random

/** One arrangement of the player's queue and where the playing song is in it. */
data class Arranged<T>(val before: List<T>, val current: T, val after: List<T>)

/**
 * Works out queue orders. Songs you add yourself wait right after the playing one, and always play before the rest of the album,
 * shuffled or not.
 */
object QueueOrder {
    /** The whole playlist from the song you tapped: on to the end, then round from the top. Songs waiting from before come first. */
    fun <T> from(songs: List<T>, start: Int, waiting: List<T>): List<T> = listOf(songs[start]) + waiting + songs.drop(start + 1) + songs.take(start)

    /** How many songs you added are waiting right after the playing one. */
    fun <T> waiting(items: List<T>, current: Int, added: (T) -> Boolean): Int = items.drop(current + 1).takeWhile(added).size

    fun <T> shuffled(items: List<T>, current: Int, random: Random = Random, added: (T) -> Boolean): Arranged<T> {
        val waiting = waiting(items, current, added)
        val rest = items.take(current) + items.drop(current + 1 + waiting)
        return Arranged(emptyList(), items[current], items.subList(current + 1, current + 1 + waiting) + rest.shuffled(random))
    }

    /** Puts songs back in the order of [original], a list of ids. Songs it doesn't know stay behind the one they follow now. */
    fun <T> restored(items: List<T>, current: Int, original: List<String>, id: (T) -> String, added: (T) -> Boolean): Arranged<T> {
        val waiting = waiting(items, current, added)
        val places = HashMap<String, ArrayDeque<Int>>()
        original.forEachIndexed { place, song -> places.getOrPut(song, ::ArrayDeque) += place }
        var last = -1
        val ranked = items.mapIndexed { index, item ->
            places[id(item)]?.removeFirstOrNull()?.let { last = it }
            Triple(last, index, item)
        }.filter { it.second !in current + 1..current + waiting }.sortedBy { it.first }
        val now = ranked.indexOfFirst { it.second == current }
        return Arranged(
            ranked.take(now).map { it.third },
            items[current],
            items.subList(current + 1, current + 1 + waiting) + ranked.drop(now + 1).map { it.third },
        )
    }
}
