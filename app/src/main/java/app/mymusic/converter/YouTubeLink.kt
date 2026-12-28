package app.mymusic.converter

import java.net.URI

/**
 * Finds a YouTube video in pasted or shared text and rebuilds a clean link from its id alone.
 * That drops tracking parameters such as `si`, and means no other text reaches yt-dlp.
 */
object YouTubeLink {
    private val url = Regex("""(?:https?://)?(?:[a-z]+\.)?youtu(?:be\.com|\.be|be-nocookie\.com)/\S+""", RegexOption.IGNORE_CASE)
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private val hosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "www.youtube-nocookie.com")
    private val idPaths = setOf("shorts", "live", "embed", "v")

    fun parse(text: String): String? =
        url.findAll(text).firstNotNullOfOrNull { match ->
            // Skip lookalikes such as "notyoutube.com" or "evil.com/youtube.com/…".
            val before = text.getOrNull(match.range.first - 1)
            if (before == null || before.isWhitespace() || before in "(<\"'") idOf(match.value) else null
        }?.let { "https://www.youtube.com/watch?v=$it" }

    private fun idOf(link: String): String? {
        val uri = runCatching { URI(if ("://" in link) link else "https://$link") }.getOrNull() ?: return null
        val path = uri.path.orEmpty().trim('/').split('/')
        val id = when (uri.host?.lowercase()) {
            "youtu.be" -> path.first()
            in hosts -> when (path.first()) {
                "watch" -> uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
                in idPaths -> path.getOrNull(1)
                else -> null
            }
            else -> null
        }
        return id?.takeIf(videoId::matches)
    }
}
