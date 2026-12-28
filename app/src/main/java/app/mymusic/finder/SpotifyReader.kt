package app.mymusic.finder

import app.mymusic.USER_AGENT
import app.mymusic.converter.ConversionException
import app.mymusic.converter.Problem
import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Reads song names from Spotify's public preview pages. No account, and Spotify's audio is never touched. */
class SpotifyReader(private val fetch: (String) -> String = ::download) {
    /** A playlist or album, or several single songs. Blocks. */
    fun read(links: List<SpotifyLink>, isCancelled: () -> Boolean = { false }): TrackList {
        val list = links.firstOrNull { it.type != SpotifyLink.Type.TRACK }
        if (list != null) return page(list).let { it.copy(mayBeCut = list.type == SpotifyLink.Type.PLAYLIST && it.tracks.size >= SHOWN_AT_MOST) }
        val tracks = links.take(SongList.MOST).takeWhile { !isCancelled() }.flatMap { page(it).tracks.take(1) }
        return TrackList("", tracks)
    }

    private fun page(link: SpotifyLink): TrackList {
        val html = try {
            fetch(link.previewPage)
        } catch (e: IOException) {
            throw ConversionException(Problem.NETWORK, e.message)
        }
        return parse(html) ?: throw ConversionException(Problem.SPOTIFY_UNREADABLE, null)
    }

    companion object {
        /** Spotify's public pages stop here, however long the playlist is. */
        private const val SHOWN_AT_MOST = 100
        private val data = Regex("""<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)

        internal fun parse(html: String): TrackList? {
            val json = data.find(html)?.groupValues?.get(1) ?: return null
            val entity = try {
                ObjectMapper().readTree(json).path("props").path("pageProps").path("state").path("data").path("entity")
            } catch (_: JacksonException) {
                return null
            }
            val list = entity.path("trackList")
            val tracks = if (list.isArray) list.mapNotNull(::listed) else listOfNotNull(single(entity))
            if (tracks.isEmpty()) return null
            return TrackList(entity.text("name") ?: entity.text("title") ?: "", tracks)
        }

        private fun listed(song: JsonNode): Track? =
            song.text("title")?.let { Track(it, SongList.artistsIn(song.text("subtitle").orEmpty().replace('\u00a0', ' ')), song.seconds()) }

        private fun single(song: JsonNode): Track? =
            (song.text("name") ?: song.text("title"))?.let { Track(it, song.path("artists").mapNotNull { artist -> artist.text("name") }, song.seconds()) }

        private fun JsonNode.text(name: String) = path(name).textValue()?.trim()?.ifEmpty { null }

        private fun JsonNode.seconds() = path("duration").asInt(0).takeIf { it > 0 }?.let { it / 1000 }

        private const val LARGEST_PAGE = 8 * 1024 * 1024

        private fun download(address: String): String {
            val connection = URL(address).openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 20_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("User-Agent", USER_AGENT)
                if (connection.responseCode != 200) throw IOException("Spotify answered ${connection.responseCode}")
                val bytes = connection.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                        if (out.size() > LARGEST_PAGE) throw IOException("Page is too big")
                    }
                    out.toByteArray()
                }
                return bytes.toString(Charsets.UTF_8)
            } finally {
                connection.disconnect()
            }
        }
    }
}
