package app.mymusic.finder

import app.mymusic.converter.ConversionException
import app.mymusic.converter.Converter
import app.mymusic.converter.Playlist
import app.mymusic.converter.Problem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongFinderTest {
    private fun video(id: String, title: String, channel: String, seconds: Int?) = Candidate(id, title, channel, seconds)

    // Real YouTube results.
    private val antologia = listOf(
        video("MCH1tA-6JWs", "Shakira - Antologia (Letra/Lyrics)", "Amor Estelar", 258),
        video("pWgVRK_Ggww", "Shakira - Antología (Official Live Video)", "Shakira", 292),
        video("onlZQ0jKUZc", "Shakira - Antología (El Dorado World Tour - Live)", "Shakira", 242),
        video("0Xf9CqtaNY8", "Shakira - Antología (Letra)", "Clásico Inolvidable | Mundo Dembow", 255),
        video("BK_rwbCIL-Y", "Antología (Anniversary Version)", "Shakira", 225),
    )
    private val bohemian = listOf(
        video("fJ9rUzIMcZQ", "Queen – Bohemian Rhapsody (Official Video Remastered)", "Queen Official", 360),
        video("vbvyNnw8Qjg", "Queen - Bohemian Rhapsody (Live Aid 1985)", "Live Aid and Queen Official", 165),
        video("0TF3hFevWE8", "Bohemian Rhapsody", "Queen Official", 355),
        video("mGEISrJFJ54", "Don't Stop Me Now (...Revisited)", "Queen Official", 218),
    )

    @Test
    fun `prefers the original recording`() {
        val queen = SongMatcher.match(Track("Bohemian Rhapsody - Remastered 2011", listOf("Queen"), 354), bohemian)
        assertEquals("0TF3hFevWE8", queen.choices.first().id)
        assertTrue(queen.sure)
        val shakira = SongMatcher.match(Track("Antología", listOf("Shakira"), 254), antologia)
        assertEquals("0Xf9CqtaNY8", shakira.choices.first().id)
        assertTrue(shakira.sure)
    }

    @Test
    fun `asks when it isn't sure`() {
        fun sure(track: Track, vararg found: Candidate) = SongMatcher.match(track, found.toList()).sure
        assertFalse("nothing found", sure(Track("X", listOf("Y"))))
        assertFalse("only live", sure(Track("Antología", listOf("Shakira"), 254), antologia[1]))
        assertFalse("wrong song", sure(Track("Radio Ga Ga", listOf("Queen"), 343), *bohemian.toTypedArray()))
        assertFalse("other artist", sure(Track("Hello", listOf("Adele"), 295), video("aaaaaaaaaaa", "Hello", "Lionel Richie", 295)))
        assertFalse("wrong length", sure(Track("Hello", listOf("Adele"), 295), video("aaaaaaaaaaa", "Adele - Hello", "Adele", 3600)))
        assertFalse(
            "8-bit remake",
            sure(
                Track("Lady Marmalade - From \"Moulin Rouge\" Soundtrack", listOf("Christina Aguilera", "P!nk"), 264),
                video("aaaaaaaaaaa", "Lady Marmalade (8-Bit Christina Aguilera, Lil Kim, Mya & Pink Emulation)", "8-Bit Arcade - Topic", 266),
            ),
        )
        assertFalse("other mix", sure(Track("Smells Like Teen Spirit", listOf("Nirvana"), 301), video("aaaaaaaaaaa", "Smells Like Teen Spirit (Devonshire Mix)", "Nirvana", 303)))
        assertTrue("live was asked for", sure(Track("Antología - Live", listOf("Shakira"), 242), antologia[2]))
        assertTrue("artist called Live", sure(Track("Lightning Crashes", listOf("Live"), 325), video("aaaaaaaaaaa", "Live - Lightning Crashes", "Live", 326)))
        assertTrue("no length known", sure(Track("Bohemian Rhapsody", listOf("Queen")), bohemian[2]))
        assertTrue("Japanese", sure(Track("夜に駆ける", listOf("YOASOBI"), 261), video("aaaaaaaaaaa", "YOASOBI「夜に駆ける」Official", "Ayase / YOASOBI", 262)))
    }

    @Test
    fun `reads Spotify links`() {
        val id = "37i9dQZF1DXcBWIGoYBM5M"
        val playlist = SpotifyLink(SpotifyLink.Type.PLAYLIST, id)
        assertEquals(listOf(playlist), SpotifyLink.findAll("Listen: https://open.spotify.com/playlist/$id?si=TRACK"))
        assertEquals(listOf(playlist), SpotifyLink.findAll("https://open.spotify.com/intl-es/playlist/$id"))
        assertEquals(listOf(playlist), SpotifyLink.findAll("spotify:playlist:$id"))
        assertEquals("https://open.spotify.com/embed/playlist/$id", playlist.previewPage)
        assertEquals(2, SpotifyLink.findAll("https://open.spotify.com/track/$id\nhttps://open.spotify.com/track/${id.reversed()}").size)
        assertTrue(SpotifyLink.findAll("https://evil.com/open.spotify.com/playlist/$id https://open.spotify.com/artist/$id").isEmpty())
    }

    @Test
    fun `reads Spotify's preview page`() {
        val page = """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":
            {"name":"Road Trip","trackList":[{"title":"Antología","subtitle":"Shakira","duration":254000},
            {"title":"Under Pressure","subtitle":"Queen,\u00a0David Bowie","duration":248440},{"subtitle":"no title"}]}}}}}}</script></html>"""
        val list = SpotifyReader { page }.read(SpotifyLink.findAll("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals("Road Trip", list.name)
        assertEquals(listOf(Track("Antología", listOf("Shakira"), 254), Track("Under Pressure", listOf("Queen", "David Bowie"), 248)), list.tracks)
        assertNull(SpotifyReader.parse("<html>Page not found</html>"))
    }

    @Test
    fun `reads pasted lists and exported files`() {
        assertEquals(
            listOf(Track("Antología", listOf("Shakira")), Track("Under Pressure", listOf("Queen", "David Bowie")), Track("Just a title")),
            SongList.parse("1. Shakira - Antología\n\nQueen, David Bowie – Under Pressure\nJust a title\nhttps://example.com\n"),
        )
        val csv = "\uFEFF\"Track URI\",\"Track Name\",\"Album Name\",\"Artist Name(s)\",\"Track Duration (ms)\"\r\n" +
            "\"spotify:track:1\",\"Say \"\"Hi\"\", Bye\",\"Album\",\"Ana Test;Los Faros\",\"201500\"\r\n"
        assertEquals(listOf(Track("Say \"Hi\", Bye", listOf("Ana Test", "Los Faros"), 201)), SongList.parse(csv))
        assertEquals(listOf(Track("Song", listOf("Band"), 225)), SongList.parse("Title;Artist;Length\nSong;Band;3:45"))
    }

    @Test
    fun `saves clean song names`() {
        assertEquals("Bohemian Rhapsody", SongMatcher.savedTitle("Bohemian Rhapsody - Remastered 2011"))
        assertEquals("Heroes", SongMatcher.savedTitle("Heroes (2017 Remaster)"))
        assertEquals("Antología - Live", SongMatcher.savedTitle("Antología - Live"))
    }

    @Test
    fun `names and tags come from the list`() {
        assertEquals("100 AC DC", Converter.fileNameFor(Track("100% AC/DC")))
        assertEquals("-metadata 'title=Don'\"'\"'t Stop' -metadata 'artist=Queen, X'", Converter.tagsFor(Track("Don't Stop", listOf("Queen", "X"))))
    }

    private class Fake(private val fail: Problem? = null) : SongFinder.Source {
        override fun read(links: List<SpotifyLink>, isCancelled: () -> Boolean) = throw ConversionException(Problem.SPOTIFY_UNREADABLE, null)
        override fun cancel(processId: String) = Unit
        override fun search(searches: List<String>, processId: String): List<List<Candidate>> {
            Thread.sleep(5)
            fail?.let { throw ConversionException(it, null) }
            return searches.map { search ->
                val words = search.removeSuffix(" topic")
                if ("Missing" in words) emptyList() else listOf(Candidate(words.filter { it.isDigit() }.padStart(11, 'v'), words, "Band", null))
            }
        }
    }

    private fun run(source: Fake, text: String): SongFinder = runBlocking {
        SongFinder(source, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { finder ->
            finder.start(text, "My list")
            withTimeout(10_000) { finder.state.first { !it.running } }
        }
    }

    @Test
    fun `finds every song in order and downloads only what's ticked`() {
        val finder = run(Fake(), (1..30).joinToString("\n") { if (it == 7) "Band - Missing" else "Band - Song $it" })
        val found = finder.state.value.found
        assertEquals(30, found.size)
        found.forEachIndexed { i, it -> if (i != 6) assertEquals("Band Song ${i + 1}", it.video?.title) }
        assertNull(found[6].video)
        finder.setWanted(0, false)
        finder.setWanted(6, true)
        val playlist = finder.chosen()
        assertEquals("My list", playlist.title)
        assertEquals(28, playlist.songs.size)
        assertEquals("Song 2", playlist.songs.first().track?.title)
    }

    @Test
    fun `downloads sure songs without waiting if you switched that on`() = runBlocking {
        val finder = SongFinder(Fake(), CoroutineScope(SupervisorJob() + Dispatchers.Default))
        val sent = mutableListOf<Playlist>()
        var searchEnded = false
        suspend fun search(free: Boolean) {
            finder.start("Band - Song 1\nBand - Missing\nBand - Song 3", "My list") {
                searchEnded = !finder.state.value.running
                sent += it
                free
            }
            withTimeout(10_000) { finder.state.first { !it.running } }
        }
        search(free = true)
        assertEquals("My list", sent.single().title)
        assertEquals(listOf("Song 1", "Song 3"), sent.single().songs.map { it.track?.title })
        assertFalse("Otherwise the phone could fall asleep in between", searchEnded)
        assertEquals(2, finder.state.value.sent)
        assertEquals(listOf("Missing"), finder.state.value.found.map { it.track.title })
        finder.clear()
        search(free = false)
        assertEquals("All wait for you if another download is running", 3, finder.state.value.found.size)
        assertEquals(0, finder.state.value.sent)
    }

    @Test
    fun `stops and says why`() {
        assertEquals(Problem.BOT_CHECK, run(Fake(Problem.BOT_CHECK), "a\nb\nc").state.value.problem)
        assertEquals(Problem.EMPTY_PLAYLIST, run(Fake(), "https://example.com").state.value.problem)
        assertEquals(Problem.SPOTIFY_UNREADABLE, run(Fake(), "spotify:album:37i9dQZF1DXcBWIGoYBM5M").state.value.problem)
    }

    @Test
    fun `reads yt-dlp's search results`() {
        val output = """{"id":"a","entries":[{"id":"0TF3hFevWE8","title":"Bohemian Rhapsody","channel":"Queen Official","duration":355.0},{"id":"UCbad","title":"A channel"}]}
{"id":"b","entries":[]}"""
        assertEquals(listOf(listOf(bohemian[2]), emptyList()), Converter.parseSearches(output, 2))
    }
}
