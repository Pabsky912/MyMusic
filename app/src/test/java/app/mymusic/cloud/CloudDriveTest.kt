package app.mymusic.cloud

import app.mymusic.library.Folder
import app.mymusic.library.FolderContents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CloudDriveTest {
    private class FakeHttp(val answer: (url: String, token: String) -> Reply) : Http {
        val asked = mutableListOf<String>()

        override fun get(url: String, headers: Map<String, String>): Reply {
            asked += url
            return answer(url, headers.getValue("Authorization").removePrefix("Bearer "))
        }

        override fun post(url: String, form: Map<String, String>) = throw AssertionError()
    }

    private val token = { fresh: Boolean -> if (fresh) "new" else "old" }

    private fun problemOf(reply: Reply): CloudProblem = try {
        GoogleDrive(FakeHttp { _, _ -> reply }, token).list("root")
        throw AssertionError("Should have failed")
    } catch (e: CloudException) {
        e.problem
    }

    @Test
    fun `reads every page of a OneDrive folder`() {
        val next = "https://graph.microsoft.com/v1.0/next"
        val http = FakeHttp { url, _ ->
            if (url == next) Reply(200, """{"value":[{"id":"C","name":"b.mp3","file":{"mimeType":"audio/mpeg"},"@microsoft.graph.downloadUrl":"https://x/c"}]}""")
            else Reply(200, """{"value":[{"id":"A!1","name":"Rock","folder":{"childCount":2}},{"id":"N","name":"Notes","package":{"type":"oneNote"}}],"@odata.nextLink":"$next"}""")
        }
        val drive = OneDrive(http, token)
        assertEquals(listOf(CloudItem("A!1", "Rock", true), CloudItem("C", "b.mp3", false, "audio/mpeg")), drive.list("root"))
        assertEquals("https://x/c", drive.file("C", fresh = false).url)
        assertEquals("The address was already in the list", 2, http.asked.size)
    }

    @Test
    fun `never sends the sign-in to another site`() {
        val http = FakeHttp { _, _ -> Reply(200, """{"value":[],"@odata.nextLink":"https://graph.microsoft.com.example.org/"}""") }
        OneDrive(http, token).list("root")
        assertEquals(1, http.asked.size)
    }

    @Test
    fun `asks for a new OneDrive address when the old one runs out`() {
        var now = 0L
        var count = 0
        val drive = OneDrive(FakeHttp { _, _ -> Reply(200, """{"@microsoft.graph.downloadUrl":"https://x/${++count}"}""") }, token) { now }
        assertEquals("https://x/1", drive.file("C", fresh = false).url)
        assertEquals("https://x/1", drive.file("C", fresh = false).url)
        assertEquals("https://x/2", drive.file("C", fresh = true).url)
        now += 3_600_000
        assertEquals("https://x/3", drive.file("C", fresh = false).url)
        assertTrue("The address needs no sign-in, so none is sent", drive.file("C", fresh = false).headers.isEmpty())
    }

    @Test
    fun `reads Google Drive folders, pages and shortcuts`() {
        val http = FakeHttp { url, _ ->
            if ("pageToken=p%202" in url) Reply(200, """{"files":[{"id":"s","name":"Link","mimeType":"application/vnd.google-apps.shortcut","shortcutDetails":{"targetId":"t","targetMimeType":"application/vnd.google-apps.folder"}}]}""")
            else Reply(200, """{"nextPageToken":"p 2","files":[{"id":"a","name":"a.mp3","mimeType":"audio/mpeg"}]}""")
        }
        assertEquals(listOf(CloudItem("a", "a.mp3", false, "audio/mpeg"), CloudItem("t", "Link", true, "application/vnd.google-apps.folder")), GoogleDrive(http, token).list("it's"))
        assertTrue(encoded("'it\\'s' in parents") in http.asked[0])
        assertEquals("Bearer old", GoogleDrive(http, token).file("a", fresh = false).headers["Authorization"])
    }

    @Test
    fun `renews a sign-in that ran out`() {
        val http = FakeHttp { _, token -> if (token == "new") Reply(200, """{"files":[]}""") else Reply(401, "") }
        assertEquals(emptyList<CloudItem>(), GoogleDrive(http, token).list("root"))
    }

    @Test
    fun `explains what went wrong`() {
        assertEquals(CloudProblem.SIGN_IN, problemOf(Reply(401, "")))
        assertEquals(CloudProblem.GONE, problemOf(Reply(404, "")))
        assertEquals(CloudProblem.GOOGLE_API_OFF, problemOf(Reply(403, """{"error":{"details":[{"reason":"SERVICE_DISABLED"}]}}""")))
        assertEquals(CloudProblem.SIGN_IN, problemOf(Reply(403, """{"error":{"details":[{"reason":"ACCESS_TOKEN_SCOPE_INSUFFICIENT"}]}}""")))
        assertEquals(CloudProblem.OTHER, problemOf(Reply(500, "")))
        assertEquals(CloudProblem.OTHER, problemOf(Reply(200, "<html>")))
    }

    @Test
    fun `refuses addresses that aren't secure`() {
        try {
            RealHttp.open("http://example.org/song.mp3")
            fail()
        } catch (_: java.io.IOException) {
        }
    }

    @Test
    fun `keeps the folders of an album, even with a shortcut back to the top`() {
        val top = Folder("top", "Best: of")
        val disc = Folder("disc", "CD 1/2")
        val seen = mutableListOf<String>()
        val songs = CloudSource.layout(top, CloudSource.pathOf(listOf(top.name))) {
            seen += it.id
            FolderContents(if (it == top) listOf(disc) else listOf(top), emptyList())
        }
        assertTrue(songs.isEmpty())
        assertEquals(listOf("top", "disc"), seen)
        assertEquals("Best of/CD 1 2", CloudSource.pathOf(listOf(top.name, disc.name)))
        assertEquals("Folder", CloudSource.pathOf(listOf("..")))
    }

    @Test
    fun `gives downloaded songs names a phone accepts`() {
        assertEquals("AC DC - Song.mp3", CloudSource.fileNameFor("AC/DC - Song.MP3"))
        assertEquals("No ending.mp3", CloudSource.fileNameFor("No ending"))
        assertEquals("Song.flac", CloudSource.fileNameFor("../.flac"))
    }

    @Test
    fun `finds Microsoft's app number in what was pasted`() {
        val id = "0a1b2c3d-0000-4444-8888-0123456789ab"
        assertEquals(id, CloudViewModel.appIdIn("Application (client) ID: ${id.uppercase()} "))
        assertNull(CloudViewModel.appIdIn("0a1b2c3d"))
        assertFalse(Clouds.isCloudSong("content://media/1"))
    }

    @Test
    fun `reads the answer in Microsoft's return address`() {
        assertEquals(mapOf("code" to "a b", "state" to "s"), MicrosoftAccount.parameters("msauth://app.mymusic/x%3D?code=a%20b&state=s#z"))
        assertEquals(emptyMap<String, String>(), MicrosoftAccount.parameters("msauth://app.mymusic/x"))
    }

    private val changes = "https://graph.microsoft.com/v1.0/me/drive/root/delta"

    private fun file(id: String, name: String, more: String = "") = """{"id":"$id","name":"$name","size":9,"file":{"mimeType":"audio/mpeg"},"parentReference":{"name":"Rock"}$more}"""

    @Test
    fun `finds every song in OneDrive, then only asks for changes`() {
        val next = "https://graph.microsoft.com/v1.0/page2"
        val later = "https://graph.microsoft.com/v1.0/changes"
        val http = FakeHttp { url, _ ->
            when (url) {
                changes -> Reply(200, """{"value":[{"id":"R","name":"root","folder":{}},${file("A", "a.mp3", ""","audio":{"artist":"Ana","duration":61400}""")}],"@odata.nextLink":"$next"}""")
                next -> Reply(200, """{"value":[${file("B", "b.mp3")},${file("P", "p.jpg").replace("audio/mpeg", "image/jpeg")}],"@odata.deltaLink":"$later"}""")
                later -> Reply(200, """{"value":[{"id":"A","deleted":{}},${file("B", "new name.mp3")}],"@odata.deltaLink":"$later"}""")
                else -> throw AssertionError(url)
            }
        }
        val drive = OneDrive(http, token)
        val first = drive.allSongs(DriveSongs(), {}) { }
        assertEquals(mapOf("A" to CloudSong("a.mp3", "Rock", "Ana", 61, 9), "B" to CloudSong("b.mp3", "Rock", bytes = 9)), first.songs)
        val second = drive.allSongs(first, {}) { }
        assertEquals(mapOf("B" to CloudSong("new name.mp3", "Rock", bytes = 9)), second.songs)
        assertEquals(listOf(changes, next, later), http.asked)
    }

    @Test
    fun `carries on where OneDrive was interrupted, and starts again when told to`() {
        val next = "https://graph.microsoft.com/v1.0/page2"
        var online = false
        val http = FakeHttp { url, _ ->
            when {
                url == changes -> Reply(200, """{"value":[${file("A", "a.mp3")}],"@odata.nextLink":"$next"}""")
                online -> Reply(200, """{"value":[${file("B", "b.mp3")}],"@odata.deltaLink":"$next"}""")
                else -> Reply(500, "")
            }
        }
        var kept = DriveSongs()
        try {
            OneDrive(http, token).allSongs(DriveSongs(), {}) { kept = it }
            fail("Should have failed")
        } catch (_: CloudException) {
        }
        assertEquals(setOf("A"), kept.songs.keys)
        online = true
        assertEquals(setOf("A", "B"), OneDrive(http, token).allSongs(kept, {}) { }.songs.keys)

        val forgetful = FakeHttp { url, _ -> if (url == changes) Reply(200, """{"value":[${file("C", "c.mp3")}],"@odata.deltaLink":"$next"}""") else Reply(410, "") }
        assertEquals(setOf("C"), OneDrive(forgetful, token).allSongs(kept, {}) { }.songs.keys)
    }

    @Test
    fun `finds every song in Google Drive`() {
        val http = FakeHttp { url, _ ->
            if ("pageToken=two" in url) Reply(200, """{"files":[{"id":"b","name":"b.mp3","mimeType":"audio/mpeg","size":"12"}]}""")
            else Reply(200, """{"nextPageToken":"two","files":[{"id":"a","name":"a.m3u","mimeType":"audio/x-mpegurl"}]}""")
        }
        assertEquals(mapOf("b" to CloudSong("b.mp3", bytes = 12)), GoogleDrive(http, token).allSongs(DriveSongs(), {}) { }.songs)
    }
}
