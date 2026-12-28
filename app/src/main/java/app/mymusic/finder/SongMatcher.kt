package app.mymusic.finder

import java.text.Normalizer
import kotlin.math.abs

/** [choices] are best first. */
data class Match(val choices: List<Candidate>, val sure: Boolean)

/** Picks the YouTube video most likely to be the original recording of a song. */
object SongMatcher {
    /** Two searches: the plain one, and one that brings up the audio labels upload themselves. */
    fun searches(track: Track): List<String> {
        val words = "${track.artists.take(2).joinToString(" ")} ${coreTitle(track.title)}".replace(Regex("""\s+"""), " ").trim()
        return listOf(words, "$words topic")
    }

    fun match(track: Track, found: List<Candidate>): Match {
        val ranked = found.distinctBy { it.id }.map { it to judge(track, it) }.sortedByDescending { it.second.score }
        return Match(ranked.map { it.first }.take(MOST_CHOICES), ranked.firstOrNull()?.second?.sure ?: false)
    }

    private class Verdict(val score: Double, val sure: Boolean)

    private fun judge(track: Track, video: Candidate): Verdict {
        val wanted = words(coreTitle(track.title))
        val title = words(video.title)
        val channel = words(video.channel.removeSuffix(" - Topic"))
        val titleShare = if (wanted.isEmpty()) 0.0 else wanted.count { it in title || (!it.isLatin() && video.title.contains(it, true)) } / wanted.size.toDouble()

        val artists = track.artists.map(::words).filter { it.isNotEmpty() }
        val byArtist = artists.any { channel.containsAll(it) }
        val namesArtist = byArtist || artists.any { title.containsAll(it) }

        val asked = versions(track.title)
        // An artist or song may itself be called "Live" or "Cover".
        val expected = asked + versions(track.artist) + versions(coreTitle(track.title))
        val extra = versions(video.title) - expected
        val missing = asked - versions(video.title)

        val off = if (track.seconds != null && video.seconds != null) abs(track.seconds - video.seconds) else null
        var score = titleShare * 4 + (if (namesArtist) 3 else 0) - extra.size * 3 - missing.size * 2
        score += when {
            off == null -> 0.0
            off <= 3 -> 2.0
            off <= 7 -> 1.0
            off <= 15 -> 0.0
            off <= 30 -> -1.5
            else -> -4.0
        }
        if (byArtist) score += 1
        if (byArtist && video.channel.endsWith(" - Topic")) score += 1.5
        // Labels upload the plain recording under the bare song title.
        if (byArtist && title == wanted) score += 1
        val text = plain(video.title)
        if ("audio" in title) score += 0.5
        if ("official video" in text || "music video" in text || "video oficial" in text || "videoclip" in text) score -= 0.7

        val lengthFits = if (off == null) byArtist else off <= 7
        return Verdict(score, titleShare == 1.0 && namesArtist && extra.isEmpty() && missing.isEmpty() && lengthFits)
    }

    /** Drops what YouTube titles rarely repeat: "(feat. …)", "- Remastered 2011", "- Live at …". */
    internal fun coreTitle(title: String): String = title
        .replace(Regex("""\s*[(\[](?:feat|ft|with|con|from)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+-\s+.*(?:remaster|version|versión|edit|live|vivo|mono|stereo|mix|bonus|from|soundtrack|acoustic|acústic).*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[(\[][^)\]]*(?:remaster)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .trim().ifEmpty { title }

    /** "Bohemian Rhapsody - Remastered 2011" is saved as "Bohemian Rhapsody". Real versions, such as live ones, keep their name. */
    fun savedTitle(title: String): String = title
        .replace(Regex("""\s+-\s+[^-]*\bremaster(?:ed|izado|izada)?\b[^-]*$|\s*[(\[][^)\]]*\bremaster(?:ed)?\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .trim().ifEmpty { title }

    private val versionNames = mapOf(
        "live" to """live|en vivo|en directo|ao vivo|concert|concierto|world tour|unplugged|session|sessions|mtv""",
        "cover" to """cover|covers|tribute|version by|8 bit|emulation|lullaby|music box|rendition|made famous|in the style of|type beat""",
        "remix" to """remix|rmx|mashup|bootleg|mix|extended""",
        "karaoke" to """karaoke|instrumental|backing track|no vocals|acapella|a cappella""",
        "acoustic" to """acoustic|acustico|acustica|piano version|orchestral""",
        "speed" to """sped up|speed up|slowed|nightcore|reverb|8d|bass boosted""",
        "other" to """reaction|tutorial|lesson|how to play|behind the scenes|teaser|trailer|1 hour|10 hours|full album|album completo|anniversary version|demo|parody|shorts""",
    ).mapValues { Regex("""\b(?:${it.value})\b""") }

    internal fun versions(text: String): Set<String> = plain(text).let { t -> versionNames.filterValues { it.containsMatchIn(t) }.keys }

    /** Lower case without accents or punctuation, so "Antología" finds "ANTOLOGIA". */
    internal fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(Regex("""\p{M}+"""), "")
        .lowercase().replace(Regex("""['’`]"""), "").replace("&", " and ").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    internal fun words(text: String): Set<String> = plain(text).split(' ').filter { it.isNotEmpty() }.toSet()

    private fun String.isLatin() = all { it.code < 0x250 }

    private const val MOST_CHOICES = 6
}
