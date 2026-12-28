package app.mymusic.cloud

import android.content.Context
import android.media.MediaDataSource
import android.net.Uri
import androidx.core.content.edit
import app.mymusic.library.Folder
import app.mymusic.library.FolderContents
import app.mymusic.library.MusicLibrary
import app.mymusic.library.NaturalOrder
import app.mymusic.library.Song
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.security.MessageDigest

/** The owner's cloud drives, as folders and songs like any others. Functions that ask a drive block. */
class Clouds(context: Context, drives: Map<Cloud, CloudDrive>? = null) {
    val microsoft = MicrosoftAccount(context)
    val google = GoogleAccount(context)
    private val drives = drives ?: mapOf(
        Cloud.ONEDRIVE to OneDrive(RealHttp, microsoft::token),
        Cloud.GOOGLE_DRIVE to GoogleDrive(RealHttp, google::token),
    )
    private val albums = context.getSharedPreferences("cloud_albums", Context.MODE_PRIVATE)
    private val lists = File(context.filesDir, "cloud-lists")
    private val json = ObjectMapper()

    fun isSignedIn(cloud: Cloud) = if (cloud == Cloud.ONEDRIVE) microsoft.isSignedIn else google.isSignedIn

    fun signOut(cloud: Cloud) = if (cloud == Cloud.ONEDRIVE) microsoft.signOut() else google.signOut()

    /** Cloud folders you've added to the library. */
    fun albums(): List<Folder> = albums.all.map { Folder(it.key, it.value.toString()) }.sortedWith(compareBy(NaturalOrder) { it.name })

    fun isAlbum(id: String) = albums.contains(id)

    fun addAlbum(folder: Folder) = albums.edit { putString(folder.id, folder.name) }

    /** Only takes it out of the library. Nothing in the cloud changes. */
    fun removeAlbum(id: String) = albums.edit { remove(id) }

    @Throws(IOException::class)
    fun allSongs(cloud: Cloud, before: DriveSongs, onProgress: (Int) -> Unit, keep: (DriveSongs) -> Unit): DriveSongs =
        drives.getValue(cloud).allSongs(before, onProgress, keep)

    /** Asks the drive. Without internet, shows what was there last time. */
    @Throws(IOException::class)
    fun contents(folder: Folder): FolderContents {
        val (cloud, id) = requireNotNull(place(folder.id))
        val items = try {
            drives.getValue(cloud).list(id)
        } catch (e: CloudException) {
            return remembered(folder)?.takeIf { e.problem == CloudProblem.NETWORK } ?: throw e
        }
        return arrange(cloud, items).also { remember(folder, it) }
    }

    /** What was in a folder last time, without asking the drive. */
    fun remembered(folder: Folder): FolderContents? = try {
        listFile(folder).takeIf { it.exists() }?.let(json::readTree)?.let { root ->
            FolderContents(
                root.path("folders").map { Folder(it.path("id").asText(), it.path("name").asText()) },
                root.path("songs").map { Song(Uri.parse(it.path("uri").asText()), it.path("name").asText()) },
            )
        }
    } catch (_: IOException) {
        null
    }

    /** Songs in your cloud albums as they were last seen, for picking from. */
    fun rememberedSongs(): List<Song> {
        val seen = mutableSetOf<String>()
        fun inside(folder: Folder): List<Song> {
            val contents = remembered(folder).takeIf { seen.add(folder.id) } ?: return emptyList()
            return contents.folders.flatMap(::inside) + contents.songs
        }
        return albums().flatMap(::inside)
    }

    private fun remember(folder: Folder, contents: FolderContents) {
        val root = json.createObjectNode()
        root.putArray("folders").apply { contents.folders.forEach { addObject().put("id", it.id).put("name", it.name) } }
        root.putArray("songs").apply { contents.songs.forEach { addObject().put("uri", it.uri.toString()).put("name", it.fileName) } }
        try {
            lists.mkdirs()
            val new = File.createTempFile("list", null, lists)
            json.writeValue(new, root)
            if (!new.renameTo(listFile(folder))) new.delete()
        } catch (_: IOException) {
            // Only means it can't be shown without internet.
        }
    }

    private fun listFile(folder: Folder) =
        File(lists, MessageDigest.getInstance("SHA-256").digest(folder.id.toByteArray()).take(16).joinToString("") { "%02x".format(it) })

    @Throws(IOException::class)
    fun file(song: Uri, fresh: Boolean): CloudFile =
        drives.getValue(cloudOf(song) ?: throw IOException("Not a cloud song")).file(song.lastPathSegment.orEmpty(), fresh)

    /** Reads a song, or [count] bytes of it starting at [from]. [use] also gets the size of the whole song, or -1. */
    @Throws(IOException::class)
    fun <T> read(song: Uri, from: Long = 0, count: Int? = null, use: (InputStream, size: Long) -> T): T {
        val range = count?.let { "bytes=$from-${from + it - 1}" }
        var connection = connect(file(song, fresh = false), range)
        try {
            var code = answer(connection)
            if (code in EXPIRED) {
                connection.disconnect()
                connection = connect(file(song, fresh = true), range)
                code = answer(connection)
            }
            if (code == 404) throw CloudException(CloudProblem.GONE)
            if (code != (if (range == null) 200 else 206)) throw CloudException(CloudProblem.OTHER, "Error $code")
            val size = if (range == null) connection.contentLengthLong else connection.getHeaderField("Content-Range").orEmpty().substringAfter('/').toLongOrNull() ?: -1
            return connection.inputStream.use { use(it, size) }
        } finally {
            connection.disconnect()
        }
    }

    private fun answer(connection: HttpURLConnection): Int = try {
        connection.responseCode
    } catch (e: IOException) {
        throw CloudException(CloudProblem.NETWORK, e.message)
    }

    private fun connect(file: CloudFile, range: String?): HttpURLConnection = RealHttp.open(file.url).apply {
        // Sizes and positions must be those of the song itself.
        setRequestProperty("Accept-Encoding", "identity")
        file.headers.forEach(::setRequestProperty)
        range?.let { setRequestProperty("Range", it) }
    }

    companion object {
        private const val PREFIX = "mymusic:cloud/"
        private const val SCHEME = "harmony-cloud"

        /** What a drive answers when an address or sign-in has run out. */
        val EXPIRED = setOf(401, 403, 404, 410)

        fun isCloud(folderId: String) = folderId.startsWith(PREFIX)

        fun top(cloud: Cloud) = Folder("$PREFIX${cloud.id}/${CloudDrive.TOP}", cloud.label)

        fun song(cloud: Cloud, id: String, name: String) = Song(Uri.Builder().scheme(SCHEME).authority(cloud.id).appendPath(id).build(), name)

        fun cloudOf(folder: Folder): Cloud? = place(folder.id)?.first

        /** Null for songs on the phone. */
        fun cloudOf(song: Uri): Cloud? = if (song.scheme == SCHEME) Cloud.entries.firstOrNull { it.id == song.authority } else null

        fun isCloudSong(address: String?) = address?.startsWith("$SCHEME://") == true

        private fun place(folderId: String): Pair<Cloud, String>? {
            val rest = folderId.removePrefix(PREFIX).takeIf { isCloud(folderId) } ?: return null
            val cloud = Cloud.entries.firstOrNull { it.id == rest.substringBefore('/') } ?: return null
            return cloud to rest.substringAfter('/')
        }

        /** Keeps folders and songs, in the order the library uses. */
        internal fun arrange(cloud: Cloud, items: List<CloudItem>): FolderContents {
            // Google Drive may show the same thing twice, through a shortcut.
            val (folders, files) = items.filter { !it.name.startsWith(".") }.distinctBy { it.id }.partition { it.isFolder }
            return FolderContents(
                folders.map { Folder("$PREFIX${cloud.id}/${it.id}", it.name) }.sortedWith(compareBy(NaturalOrder) { it.name }),
                files.filter { MusicLibrary.isAudio(it.name, it.mimeType) }
                    .map { song(cloud, it.id, it.name) }
                    .sortedWith(compareBy(NaturalOrder) { it.fileName }),
            )
        }
    }
}

/** Lets Android read a song's cover and artist by fetching only the parts it needs. */
class CloudSongReader(private val clouds: Clouds, private val song: Uri) : MediaDataSource() {
    private val blocks = mutableMapOf<Long, ByteArray>()
    private var size = -1L

    /** True if something couldn't be fetched, so missing details mean nothing. */
    @Volatile var failed = false
        private set

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        if (size in 0..position) return -1
        val number = position / BLOCK
        // Some songs would need reading from start to end, which costs too much data for a cover.
        if (number !in blocks && blocks.size >= MOST_BLOCKS) return -1
        val block = block(number)
        val start = (position % BLOCK).toInt()
        if (start >= block.size) return -1
        val read = minOf(count, block.size - start)
        block.copyInto(buffer, offset, start, start + read)
        return read
    }

    @Synchronized
    override fun getSize(): Long {
        if (size < 0) block(0)
        return size
    }

    private fun block(number: Long): ByteArray = blocks.getOrPut(number) {
        try {
            clouds.read(song, number * BLOCK, BLOCK) { input, total ->
                size = total
                input.readBytes()
            }
        } catch (e: IOException) {
            failed = true
            throw e
        }
    }

    override fun close() = blocks.clear()

    private companion object {
        const val BLOCK = 128 * 1024
        const val MOST_BLOCKS = 16
    }
}
