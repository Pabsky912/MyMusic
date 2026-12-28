package app.mymusic.cloud

import app.mymusic.USER_AGENT
import app.mymusic.library.MusicLibrary
import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

enum class Cloud(val id: String, val label: String) {
    ONEDRIVE("onedrive", "OneDrive"),
    GOOGLE_DRIVE("googledrive", "Google Drive"),
}

enum class CloudProblem { SIGN_IN, NETWORK, GONE, /** The owner's setup at Microsoft or Google isn't finished. */ SETUP, GOOGLE_API_OFF, OTHER }

class CloudException(val problem: CloudProblem, detail: String? = null) : IOException(detail)

data class CloudItem(val id: String, val name: String, val isFolder: Boolean, val mimeType: String = "")

/** A song as a drive describes it, without opening it. */
data class CloudSong(val name: String, val folder: String = "", val artist: String? = null, val seconds: Int? = null, val bytes: Long? = null)

/** Every song in a drive, by id. [next] is where to carry on, or to ask for changes later. */
data class DriveSongs(val songs: Map<String, CloudSong> = emptyMap(), val next: String? = null)

/** Where a file's contents are. Only valid for a short time. */
data class CloudFile(val url: String, val headers: Map<String, String> = emptyMap())

class Reply(val code: Int, val body: String)

/** Separate so the drives can be tested without the internet. */
interface Http {
    @Throws(IOException::class)
    fun get(url: String, headers: Map<String, String>): Reply

    @Throws(IOException::class)
    fun post(url: String, form: Map<String, String>): Reply
}

object RealHttp : Http {
    override fun get(url: String, headers: Map<String, String>) = connect(url) {
        headers.forEach(::setRequestProperty)
    }

    override fun post(url: String, form: Map<String, String>) = connect(url) {
        doOutput = true
        val body = form.map { "${encoded(it.key)}=${encoded(it.value)}" }.joinToString("&")
        outputStream.use { it.write(body.toByteArray()) }
    }

    private fun connect(url: String, prepare: HttpURLConnection.() -> Unit): Reply {
        val connection = open(url)
        try {
            connection.prepare()
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            return Reply(code, stream?.use { it.readBytes().decodeToString() }.orEmpty())
        } catch (e: IOException) {
            throw CloudException(CloudProblem.NETWORK, e.message)
        } finally {
            connection.disconnect()
        }
    }

    fun open(url: String): HttpURLConnection {
        if (!url.startsWith("https://")) throw IOException("Not a secure address")
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", USER_AGENT)
        }
    }
}

internal fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

/** Read-only access to the files in one cloud drive. All functions block. */
abstract class CloudDrive(private val http: Http, private val token: (fresh: Boolean) -> String) {
    /** Everything directly in a folder. The top folder's id is [TOP]. */
    @Throws(IOException::class)
    abstract fun list(folderId: String): List<CloudItem>

    /** [fresh] asks again, for when an earlier answer has stopped working. */
    @Throws(IOException::class)
    abstract fun file(id: String, fresh: Boolean): CloudFile

    /**
     * Every song in the whole drive. Where the drive supports it, only asks what changed since [before].
     * If it fails halfway, [keep] gets what was found so far.
     */
    @Throws(IOException::class)
    abstract fun allSongs(before: DriveSongs, onProgress: (Int) -> Unit, keep: (DriveSongs) -> Unit): DriveSongs

    protected fun authorization(fresh: Boolean) = mapOf("Authorization" to "Bearer ${token(fresh)}")

    protected fun json(url: String): JsonNode {
        var reply = http.get(url, authorization(fresh = false))
        // The sign-in may have run out early.
        if (reply.code == 401) reply = http.get(url, authorization(fresh = true))
        if (reply.code in 200..299) {
            return try {
                ObjectMapper().readTree(reply.body)
            } catch (_: JacksonException) {
                throw CloudException(CloudProblem.OTHER, "Unexpected answer")
            }
        }
        val problem = when {
            reply.code == 401 -> CloudProblem.SIGN_IN
            reply.code == 404 || reply.code == 410 -> CloudProblem.GONE
            "SERVICE_DISABLED" in reply.body || "accessNotConfigured" in reply.body -> CloudProblem.GOOGLE_API_OFF
            // Signed in, but without ticking the box that allows reading files.
            "SCOPE_INSUFFICIENT" in reply.body || "insufficientPermissions" in reply.body -> CloudProblem.SIGN_IN
            else -> CloudProblem.OTHER
        }
        throw CloudException(problem, "Error ${reply.code}")
    }

    companion object {
        const val TOP = "root"
    }
}

class OneDrive(http: Http, token: (Boolean) -> String, private val now: () -> Long = System::currentTimeMillis) : CloudDrive(http, token) {
    /** Microsoft's addresses work for an hour. */
    private val addresses = ConcurrentHashMap<String, Pair<String, Long>>()

    override fun list(folderId: String): List<CloudItem> = buildList {
        var page: String? = "$ITEMS/${encoded(folderId)}/children?\$top=200"
        while (page != null) {
            val answer = json(page)
            for (item in answer.path("value")) {
                val id = item.path("id").asText("")
                val isFolder = item.has("folder")
                if (id.isEmpty() || !isFolder && !item.has("file")) continue
                remember(id, item)
                add(CloudItem(id, item.path("name").asText(""), isFolder, item.path("file").path("mimeType").asText("")))
            }
            // The sign-in is only ever sent to Microsoft.
            page = answer.path("@odata.nextLink").asText("").takeIf { it.startsWith(GRAPH) }
        }
    }

    override fun file(id: String, fresh: Boolean): CloudFile {
        val known = addresses[id]?.takeIf { !fresh && now() - it.second < GOOD_FOR_MS }?.first
        return CloudFile(known ?: remember(id, json("$ITEMS/${encoded(id)}")) ?: throw CloudException(CloudProblem.GONE))
    }

    override fun allSongs(before: DriveSongs, onProgress: (Int) -> Unit, keep: (DriveSongs) -> Unit): DriveSongs {
        val songs = LinkedHashMap(before.songs)
        var page = before.next ?: CHANGES
        var pages = 0
        while (true) {
            val answer = try {
                json(page)
            } catch (e: CloudException) {
                // Microsoft forgets very old places and asks to start again.
                if (e.problem == CloudProblem.GONE && page != CHANGES) return allSongs(DriveSongs(), onProgress, keep)
                if (pages > 0) keep(DriveSongs(songs, page))
                throw e
            }
            for (item in answer.path("value")) {
                val id = item.path("id").asText("").ifEmpty { null } ?: continue
                val name = item.path("name").asText("")
                val audio = item.path("audio")
                if (item.has("deleted") || !item.has("file") || !MusicLibrary.isAudio(name, item.path("file").path("mimeType").asText(""))) songs -= id
                else songs[id] = CloudSong(
                    name,
                    item.path("parentReference").path("name").asText(""),
                    audio.path("artist").asText("").ifBlank { null },
                    audio.path("duration").asLong(0).takeIf { it > 0 }?.let { ((it + 500) / 1000).toInt() },
                    item.path("size").takeIf { it.isNumber }?.asLong(),
                )
            }
            pages++
            onProgress(songs.size)
            page = answer.path("@odata.nextLink").asText("").takeIf { it.startsWith(GRAPH) }
                ?: return DriveSongs(songs, answer.path("@odata.deltaLink").asText("").takeIf { it.startsWith(GRAPH) })
        }
    }

    private fun remember(id: String, item: JsonNode): String? {
        val address = item.path("@microsoft.graph.downloadUrl").asText("").ifEmpty { return null }
        addresses[id] = address to now()
        return address
    }

    private companion object {
        const val GRAPH = "https://graph.microsoft.com/"
        const val ITEMS = "${GRAPH}v1.0/me/drive/items"
        const val CHANGES = "${GRAPH}v1.0/me/drive/root/delta"
        const val GOOD_FOR_MS = 45 * 60_000L
    }
}

class GoogleDrive(http: Http, token: (Boolean) -> String) : CloudDrive(http, token) {
    override fun list(folderId: String): List<CloudItem> = buildList {
        val folder = folderId.replace("\\", "\\\\").replace("'", "\\'")
        val query = "$FILES?pageSize=1000&q=${encoded("'$folder' in parents and trashed = false")}" +
            "&fields=${encoded("nextPageToken,files(id,name,mimeType,shortcutDetails(targetId,targetMimeType))")}"
        var next = ""
        do {
            val answer = json(if (next.isEmpty()) query else "$query&pageToken=${encoded(next)}")
            for (item in answer.path("files")) {
                // A shortcut stands for the file or folder it points at.
                val target = item.path("shortcutDetails")
                val id = target.path("targetId").asText("").ifEmpty { item.path("id").asText("") }
                val type = target.path("targetMimeType").asText("").ifEmpty { item.path("mimeType").asText("") }
                if (id.isNotEmpty()) add(CloudItem(id, item.path("name").asText(""), type == FOLDER, type))
            }
            next = answer.path("nextPageToken").asText("")
        } while (next.isNotEmpty())
    }

    override fun allSongs(before: DriveSongs, onProgress: (Int) -> Unit, keep: (DriveSongs) -> Unit): DriveSongs {
        val songs = LinkedHashMap<String, CloudSong>()
        val query = "$FILES?pageSize=1000&q=${encoded("mimeType contains 'audio/' and 'me' in owners and trashed = false")}" +
            "&fields=${encoded("nextPageToken,files(id,name,mimeType,size)")}"
        var next = ""
        do {
            val answer = json(if (next.isEmpty()) query else "$query&pageToken=${encoded(next)}")
            for (item in answer.path("files")) {
                val id = item.path("id").asText("")
                val name = item.path("name").asText("")
                // Google sends sizes as text.
                if (id.isNotEmpty() && MusicLibrary.isAudio(name, item.path("mimeType").asText(""))) songs[id] = CloudSong(name, bytes = item.path("size").asText("").toLongOrNull())
            }
            onProgress(songs.size)
            next = answer.path("nextPageToken").asText("")
        } while (next.isNotEmpty())
        return DriveSongs(songs)
    }

    override fun file(id: String, fresh: Boolean) = CloudFile("$FILES/${encoded(id)}?alt=media", authorization(fresh))

    private companion object {
        const val FILES = "https://www.googleapis.com/drive/v3/files"
        const val FOLDER = "application/vnd.google-apps.folder"
    }
}
