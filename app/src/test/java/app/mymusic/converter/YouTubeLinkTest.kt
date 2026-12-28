package app.mymusic.converter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeLinkTest {
    private val clean = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"

    @Test
    fun `accepts every kind of video link and drops tracking`() {
        listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ?si=TRACKING123",
            "https://m.youtube.com/watch?app=desktop&v=dQw4w9WgXcQ&list=PL123",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=abc",
            "https://www.youtube.com/shorts/dQw4w9WgXcQ?feature=share",
            "https://www.youtube.com/live/dQw4w9WgXcQ",
            "youtube.com/watch?v=dQw4w9WgXcQ",
            "Listen to this! https://youtu.be/dQw4w9WgXcQ thanks",
        ).forEach { assertEquals(it, clean, YouTubeLink.parse(it)) }
    }

    @Test
    fun `finds playlists`() {
        val list = "PLa1F2ddGya_-I9y1nXALrBqrZNdlUE012"
        val playlist = "https://www.youtube.com/playlist?list=$list"
        assertEquals(playlist, YouTubeLink.parsePlaylist("https://youtube.com/playlist?list=$list&si=TRACK"))
        assertEquals(playlist, YouTubeLink.parsePlaylist("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=$list&index=2"))
        assertNull(YouTubeLink.parse(playlist))
        assertNull(YouTubeLink.parsePlaylist(clean))
        assertNull("endless mix", YouTubeLink.parsePlaylist("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ"))
        assertNull("private list", YouTubeLink.parsePlaylist("https://www.youtube.com/playlist?list=WL"))
        assertNull(YouTubeLink.parsePlaylist("https://evil.com/playlist?list=$list"))
        assertEquals("$clean&list=$list", YouTubeLink.clean("https://youtu.be/dQw4w9WgXcQ?list=$list&si=TRACK"))
        assertEquals(clean, YouTubeLink.clean("https://youtu.be/dQw4w9WgXcQ?si=TRACK"))
        assertEquals(playlist, YouTubeLink.clean(playlist))
    }

    @Test
    fun `rejects anything that is not a YouTube video`() {
        listOf(
            "",
            "hello",
            "--exec rm",
            "https://example.com/watch?v=dQw4w9WgXcQ",
            "https://notyoutube.com/watch?v=dQw4w9WgXcQ",
            "https://evil.com/youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtube.com.evil.com/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/@somechannel",
            "https://www.youtube.com/playlist?list=PL1234567890",
            "https://www.youtube.com/watch?v=short",
            "https://youtu.be/dQw4w9WgXcQ;rm",
        ).forEach { assertNull(it, YouTubeLink.parse(it)) }
    }
}
