package app.mymusic.converter

import app.mymusic.finder.Track
import app.mymusic.songs.SongFacts
import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.databind.ObjectMapper

/** What yt-dlp says is in a playlist. */
data class Playlist(val title: String, val songs: List<Entry>) {
    /** [track] replaces YouTube's title and artist in the saved song. [path] is where a cloud song goes in Music/Harmony. */
    data class Entry(
        val id: String,
        val title: String,
        val track: Track? = null,
        val path: String? = null,
        val artist: String? = null,
        val seconds: Int? = null,
        val bytes: Long? = null,
    ) {
        /** For noticing songs that are already on the phone. */
        val facts get() = if (track != null) SongFacts(track.title, track.artist, track.seconds) else SongFacts(if (path == null) title else title.substringBeforeLast('.'), artist, seconds, bytes)

        val link get() = "https://www.youtube.com/watch?v=$id"
    }

    companion object {
        private val videoId = Regex("[A-Za-z0-9_-]{11}")
        private val gone = setOf("[Private video]", "[Deleted video]")

        internal fun parse(json: String): Playlist {
            val root = try {
                ObjectMapper().readTree(json)
            } catch (e: JacksonException) {
                throw ConversionException(Problem.UNKNOWN, "The playlist couldn't be read")
            }
            val songs = root.path("entries").mapNotNull { entry ->
                val id = entry.path("id").asText("")
                val title = entry.path("title").asText("")
                if (videoId.matches(id) && title !in gone) {
                    val channel = entry.path("channel").asText("").ifEmpty { entry.path("uploader").asText("") }
                    Entry(id, title.ifEmpty { id }, artist = channel.ifEmpty { null }, seconds = entry.path("duration").takeIf { it.isNumber }?.asInt())
                } else null
            }
            // Albums arrive as "Album - Name".
            val title = root.path("title").asText("").removePrefix("Album - ")
            return Playlist(title, songs.distinctBy { it.id })
        }
    }
}
