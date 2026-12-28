package app.mymusic.finder

/** Finds Spotify links in pasted or shared text and rebuilds them from their id alone, which drops tracking. */
data class SpotifyLink(val type: Type, val id: String) {
    enum class Type { PLAYLIST, ALBUM, TRACK }

    /** The small public page websites use to show a playlist. It needs no account. */
    val previewPage get() = "https://open.spotify.com/embed/${type.name.lowercase()}/$id"

    companion object {
        private val link = Regex(
            """(?:https?://)?open\.spotify\.com/(?:intl-[a-z-]+/)?(playlist|album|track)/([A-Za-z0-9]{22})(?![A-Za-z0-9])""" +
                """|spotify:(playlist|album|track):([A-Za-z0-9]{22})(?![A-Za-z0-9])""",
        )

        fun findAll(text: String): List<SpotifyLink> = link.findAll(text)
            // Skip lookalikes such as "evil.com/open.spotify.com/…".
            .filter { match -> text.getOrNull(match.range.first - 1).let { it == null || it.isWhitespace() || it in "(<\"'," } }
            .map { match ->
                val (type, id) = match.groupValues.drop(1).filter { it.isNotEmpty() }
                SpotifyLink(Type.valueOf(type.uppercase()), id)
            }.distinct().toList()
    }
}
