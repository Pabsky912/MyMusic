package app.mymusic.converter

import java.net.URI

/**
 * Finds a YouTube video or playlist in pasted or shared text and rebuilds a clean link from its id alone.
 * That drops tracking parameters such as `si`, and means no other text reaches yt-dlp.
 */
object YouTubeLink {
    private val url = Regex("""(?:https?://)?(?:[a-z]+\.)?youtu(?:be\.com|\.be|be-nocookie\.com)/\S+""", RegexOption.IGNORE_CASE)
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    // Your own playlists, albums and channel uploads. Mixes (RD…) are left out because they never end.
    private val playlistId = Regex("(?:PL|OLAK5uy_|UU)[A-Za-z0-9_-]{10,60}")
    private val hosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "www.youtube-nocookie.com")
    private val idPaths = setOf("shorts", "live", "embed", "v")

    fun parse(text: String): String? = find(text, ::idOf)?.let { "https://www.youtube.com/watch?v=$it" }

    fun isVideoId(id: String) = videoId.matches(id)

    fun parsePlaylist(text: String): String? = find(text, ::playlistOf)?.let { "https://www.youtube.com/playlist?list=$it" }

    /** The link to show for shared text: still names both the song and its playlist if there are both. */
    fun clean(text: String): String? {
        val video = parse(text) ?: return parsePlaylist(text)
        return find(text, ::playlistOf)?.let { "$video&list=$it" } ?: video
    }

    private fun find(text: String, id: (String) -> String?): String? =
        url.findAll(text).firstNotNullOfOrNull { match ->
            // Skip lookalikes such as "notyoutube.com" or "evil.com/youtube.com/…".
            val before = text.getOrNull(match.range.first - 1)
            if (before == null || before.isWhitespace() || before in "(<\"'") id(match.value) else null
        }

    private fun uriOf(link: String): URI? = runCatching { URI(if ("://" in link) link else "https://$link") }.getOrNull()

    private fun URI.parameter(name: String): String? =
        rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    private fun playlistOf(link: String): String? {
        val uri = uriOf(link) ?: return null
        val host = uri.host?.lowercase()
        if (host !in hosts && host != "youtu.be") return null
        return uri.parameter("list")?.takeIf(playlistId::matches)
    }

    private fun idOf(link: String): String? {
        val uri = uriOf(link) ?: return null
        val path = uri.path.orEmpty().trim('/').split('/')
        val id = when (uri.host?.lowercase()) {
            "youtu.be" -> path.first()
            in hosts -> when (path.first()) {
                "watch" -> uri.parameter("v")
                in idPaths -> path.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return id?.takeIf(videoId::matches)
    }
}
