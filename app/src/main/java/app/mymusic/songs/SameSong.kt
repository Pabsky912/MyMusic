package app.mymusic.songs

import app.mymusic.finder.SongMatcher
import kotlin.math.abs

/** What's known about one copy of a song. [seconds] and [bytes] are null when a drive doesn't say. */
data class SongFacts(val name: String, val artist: String? = null, val seconds: Int? = null, val bytes: Long? = null) {
    internal val key by lazy { SongKey.of(name, artist) }
}

/** The parts of a song's name that matter for telling songs apart. */
internal data class SongKey(val title: String, val versions: Set<String>, val artists: Set<String>) {
    /** Songs can only be the same if this is equal. */
    val bucket get() = title to versions

    fun sharesArtist(other: SongKey): Boolean {
        if (artists.any { it in other.artists }) return true
        // "AC/DC" and "ACDC".
        val a = artists.sorted().joinToString("")
        val b = other.artists.sorted().joinToString("")
        return a.isNotEmpty() && a == b
    }

    companion object {
        private val trackNumber = Regex("""^(?:0\d{1,2}|\d{1,3}(?=\s*[.\-_)]))[\s.\-_)]+(?=\S)""")
        private const val NOISE = """official|oficial|video|videoclip|clip|lyrics?|letra|audio|visuali[sz]er|hd|hq|4k|1080p|720p|mv|explicit|remaster(?:ed)?"""
        private val noiseInBrackets = Regex("""\s*[(\[][^)\]]*\b(?:$NOISE)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
        private val noiseAtEnd = Regex("""\s+(?:official (?:music )?(?:video|audio)|video oficial|audio oficial|lyrics?(?: video)?|con letra|hd|hq)\s*$""", RegexOption.IGNORE_CASE)
        private val dash = Regex("""\s+[-–—]\s+""")
        /** "Song - Live at Wembley" has no artist in front. */
        private val onlyVersion = Regex("""^(?:\d{4} )?(?:live|en vivo|en directo|remaster(?:ed|izado|izada)?|acoustic|mono|stereo|radio edit|single version|album version|from|bonus)\b.*""", RegexOption.IGNORE_CASE)
        private val channelWords = Regex("""\s+-\s+topic$|vevo$|\bofficial\b|\boficial\b""", RegexOption.IGNORE_CASE)

        /** "01 - Queen - Radio Ga Ga (Official Video)" is "Queen" and "Radio Ga Ga". Just the title if no artist is named. */
        fun partsOf(name: String): List<String> {
            val clean = cleaned(name)
            val parts = clean.split(dash).map { it.trim() }.filter { part -> part.isNotEmpty() && !part.all { it.isDigit() } }
            return if (parts.size > 1 && !onlyVersion.matches(parts[1])) parts else listOf(parts.joinToString(" - ").ifEmpty { clean })
        }

        private fun cleaned(name: String) = name.replace('_', ' ').replace(trackNumber, "")
                // A live recording's video is still a live recording.
                .replace(noiseInBrackets) { if (SongMatcher.versions(it.value).isEmpty()) "" else it.value }
                .replace(noiseAtEnd, "")

        fun of(name: String, artist: String?): SongKey {
            val parts = partsOf(name)
            val hasArtist = parts.size > 1
            val title = if (hasArtist) parts.drop(1).joinToString(" - ") else parts[0]
            val artists = SongMatcher.words(artist.orEmpty().replace(channelWords, "")) + if (hasArtist) SongMatcher.words(parts[0]) else emptySet()
            val core = SongMatcher.plain(SongMatcher.coreTitle(title)).ifEmpty { title.trim() }
            // "The The" is a band.
            return SongKey(core.replace(" ", ""), SongMatcher.versions(name), (artists - fillers).ifEmpty { artists })
        }

        private val fillers = setOf("and", "the", "y", "feat", "ft", "dj")
    }
}

/**
 * Decides whether two files are the same song. When in doubt it says no: a second copy does less harm than a missing song.
 * Live versions, covers and remixes count as different songs.
 */
object SameSong {
    fun same(a: SongFacts, b: SongFacts): Boolean {
        if (a.key.bucket != b.key.bucket) return false
        if (a.bytes != null && a.bytes > 0 && a.bytes == b.bytes) return true
        val sameArtist = a.key.sharesArtist(b.key)
        if (!sameArtist && a.key.artists.isNotEmpty() && b.key.artists.isNotEmpty()) return false
        if (a.seconds == null || b.seconds == null) return sameArtist
        // A video may have a few extra seconds. Without an artist to go by, the length has to match.
        return abs(a.seconds - b.seconds) <= if (sameArtist) 10 else 2
    }

    /** Puts copies of the same song together, in the order they first appear. */
    fun <T> group(items: List<T>, facts: (T) -> SongFacts): List<List<T>> {
        val groups = mutableListOf<MutableList<T>>()
        val buckets = HashMap<Any, MutableList<MutableList<T>>>()
        for (item in items) {
            val alike = buckets.getOrPut(facts(item).key.bucket) { mutableListOf() }
            val group = alike.firstOrNull { same(facts(it.first()), facts(item)) }
            if (group != null) group += item
            else mutableListOf(item).let {
                alike += it
                groups += it
            }
        }
        return groups
    }
}
