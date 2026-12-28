package app.mymusic.songs

import app.mymusic.finder.SongMatcher

/** Works out who a song is by, from what's in the file and its name, and sorts songs by artist. */
object Artists {
    private val channelWords = Regex("""\s+-\s+topic$|\s*vevo$|\s+(?:official|oficial)(?:\s+(?:channel|music|canal))?$|\s+(?:channel|canal oficial)$""", RegexOption.IGNORE_CASE)
    /** The first artist is enough, but "Tyler, The Creator" is one person. */
    private val others = Regex("""\s*(?:,(?!\s*the\b)|;|\s(?:feat\.?|ft\.?|featuring|con|x|vs\.?)\s).*$""", RegexOption.IGNORE_CASE)

    data class Group<T>(val key: String, /** Null for songs that don't say. */ val name: String?, val songs: List<T>)

    fun of(facts: SongFacts): String? {
        val written = facts.artist?.replace(channelWords, "")?.replace(others, "")?.trim()?.ifEmpty { null }
        val parts = SongKey.partsOf(facts.name)
        if (parts.size < 2) return written
        // Both agree: the title usually has the better spelling.
        if (written != null) parts.map { it.replace(others, "").trim() }.firstOrNull { keyOf(it) == keyOf(written) }?.let { return it }
        // Otherwise the title counts for more, because YouTube's artist is only the channel's name.
        return parts[0].replace(others, "").trim().ifEmpty { written }
    }

    /** Alphabetical, with songs by nobody in particular last. */
    fun <T> group(songs: List<T>, facts: (T) -> SongFacts): List<Group<T>> =
        songs.map { of(facts(it)) to it }.groupBy({ (artist, _) -> artist?.let(::keyOf).orEmpty() }, { it }).map { (key, found) ->
            // "LuisFonsiVEVO" and "Luis Fonsi" are the same; the spelling used most wins, then the one with spaces.
            val names = found.mapNotNull { it.first }.groupingBy { it }.eachCount()
            Group(key, names.entries.maxWithOrNull(compareBy({ it.value }, { name -> name.key.count { it == ' ' } }))?.key, found.map { it.second })
        }.sortedWith(compareBy<Group<T>> { it.key.isEmpty() }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name.orEmpty() })

    internal fun keyOf(artist: String): String = SongMatcher.plain(artist).removePrefix("the ").replace(" ", "").ifEmpty { artist.trim().lowercase() }
}
