package app.mymusic.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.mymusic.cloud.CloudException
import app.mymusic.cloud.Clouds
import java.io.IOException

data class Folder(val id: String, val name: String)

data class Song(val uri: Uri, val fileName: String) {
    val title get() = fileName.substringBeforeLast('.')
}

data class FolderContents(val folders: List<Folder>, val songs: List<Song>)

/**
 * Your saved songs, plus the one folder you chose in Android's folder picker. Harmony can't see anything else.
 * Folders are read when opened, so there is no index to build and new songs show up straight away.
 */
class MusicLibrary(context: Context, private val clouds: Clouds) {
    private val resolver = context.contentResolver
    private val saved = SavedSongs(context)
    val own = OwnLibraries(context)
    val order = SongOrder(context)

    val hasChosenFolder get() = tree != null

    /** The chosen folder, or null if none is chosen or access was withdrawn. */
    private val tree: Uri?
        get() = resolver.persistedUriPermissions.filter { it.isReadPermission }.maxByOrNull { it.persistedTime }?.uri

    fun choose(folder: Uri) {
        resolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Give up access to the previous folder.
        resolver.persistedUriPermissions.map { it.uri }.filter { it != folder }.forEach {
            resolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    @Throws(IOException::class)
    fun contents(folder: Folder): FolderContents = ordered(folder, read(folder))

    private fun ordered(folder: Folder, contents: FolderContents) = contents.copy(songs = order.apply(folder.id, contents.songs))

    private fun read(folder: Folder): FolderContents = when (folder) {
        HOME -> onPhone().let { it.copy(folders = own.folders() + clouds.albums() + it.folders) }
        SAVED -> saved("")
        else ->
            if (OwnLibraries.isOwn(folder.id)) FolderContents(emptyList(), own.songs(folder.id))
            else if (Clouds.isCloud(folder.id)) clouds.contents(folder)
            else if (folder.id.startsWith(SAVED_PREFIX)) saved(folder.id.removePrefix(SAVED_PREFIX))
            else chosen(tree ?: throw IOException("No music folder"), folder.id)
    }

    /** Quick look at a folder, using what a cloud drive showed last time if possible. */
    @Throws(IOException::class)
    fun glance(folder: Folder): FolderContents = remembered(folder) ?: contents(folder)

    fun remembered(folder: Folder): FolderContents? = if (Clouds.isCloud(folder.id)) clouds.remembered(folder)?.let { ordered(folder, it) } else null

    private fun saved(path: String): FolderContents {
        val start = if (path.isEmpty()) SAVED_PREFIX else "$SAVED_PREFIX$path/"
        return FolderContents(saved.folders(path).map { Folder("$start$it", it) }, saved.list(path))
    }

    /** Every song Harmony can see, for picking from. */
    @Throws(IOException::class)
    fun allSongs(): List<Song> {
        val top = onPhone()
        return top.folders.flatMap(::songsUnder) + top.songs + clouds.rememberedSongs()
    }

    private fun onPhone(): FolderContents {
        val tree = tree
        val id = tree?.let(DocumentsContract::getTreeDocumentId)
        val chosen = if (tree != null && id != null) chosen(tree, id) else FolderContents(emptyList(), emptyList())
        // If the chosen folder already contains Music/Harmony, listing it again would show songs twice.
        val alreadyInside = tree?.authority == PHONE_STORAGE && id in setOf("primary:", "primary:Music", "primary:Music/${SavedSongs.FOLDER}")
        if (alreadyInside || saved.isEmpty()) return chosen
        return chosen.copy(folders = listOf(SAVED) + chosen.folders)
    }

    private fun chosen(tree: Uri, folderId: String): FolderContents {
        val folders = mutableListOf<Folder>()
        val songs = mutableListOf<Song>()
        query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)) { id, name, type ->
            when {
                name.startsWith(".") -> Unit
                type == Document.MIME_TYPE_DIR -> folders += Folder(id, name)
                isAudio(name, type) -> songs += Song(DocumentsContract.buildDocumentUriUsingTree(tree, id), name)
            }
        }
        return FolderContents(folders.sortedWith(compareBy(NaturalOrder) { it.name }), songs.sortedWith(compareBy(NaturalOrder) { it.fileName }))
    }

    /** Every song in [folder] and the folders inside it, in the order they're shown. */
    @Throws(IOException::class)
    fun songsUnder(folder: Folder): List<Song> {
        val seen = mutableSetOf<String>()
        fun inside(folder: Folder): List<Song> {
            // Google Drive's shortcuts can lead back to a folder further up.
            if (!seen.add(folder.id)) return emptyList()
            val contents = contents(folder)
            return contents.folders.flatMap(::inside) + contents.songs
        }
        // Your own libraries repeat songs that are in folders too.
        if (folder != HOME) return inside(folder).distinctBy { it.uri }
        val home = contents(HOME)
        val inFolders = home.folders.flatMap {
            try {
                inside(it)
            } catch (e: CloudException) {
                // The songs on the phone still play without internet.
                emptyList()
            }
        }
        return (inFolders + home.songs).distinctBy { it.uri }
    }

    private fun <T> query(uri: Uri, read: (id: String, name: String, type: String) -> T): List<T> {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        try {
            val cursor = resolver.query(uri, columns, null, null, null) ?: throw IOException("Folder can't be read")
            return cursor.use {
                buildList { while (it.moveToNext()) add(read(it.getString(0), it.getString(1).orEmpty(), it.getString(2).orEmpty())) }
            }
        } catch (e: RuntimeException) {
            // Storage apps report a missing folder or withdrawn access with various runtime exceptions.
            throw IOException(e)
        }
    }

    companion object {
        const val PHONE_STORAGE = "com.android.externalstorage.documents"

        /** What the Library tab opens with. */
        val HOME = Folder("mymusic:home", "")

        /** Songs saved by the converter. */
        val SAVED = Folder("mymusic:saved", SavedSongs.FOLDER)
        const val SAVED_PREFIX = "mymusic:saved/"

        /** Where a folder is in the phone's internal storage, or null if it isn't there. */
        fun placeOf(folder: Folder): String? = when {
            folder == SAVED -> SavedSongs.PLACE
            folder.id.startsWith(SAVED_PREFIX) -> "${SavedSongs.PLACE}/${folder.id.removePrefix(SAVED_PREFIX)}"
            folder.id.startsWith("primary:") -> folder.id.removePrefix("primary:").ifEmpty { null }
            else -> null
        }

        private val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "mka")
        private val playlistTypes = setOf("audio/x-mpegurl", "audio/mpegurl", "audio/x-scpls")

        internal fun isAudio(name: String, type: String): Boolean =
            (type.startsWith("audio/") && type !in playlistTypes) || name.substringAfterLast('.', "").lowercase() in audioExtensions
    }
}

/** Sorts "2 Song" before "10 Song" and ignores capitals. */
object NaturalOrder : Comparator<String> {
    private val chunks = Regex("""\d+|\D+""")

    override fun compare(a: String, b: String): Int {
        val left = chunks.findAll(a).map { it.value }.toList()
        val right = chunks.findAll(b).map { it.value }.toList()
        for ((x, y) in left.zip(right)) {
            val result = if (x[0].isDigit() && y[0].isDigit()) {
                x.toBigInteger().compareTo(y.toBigInteger())
            } else {
                String.CASE_INSENSITIVE_ORDER.compare(x, y)
            }
            if (result != 0) return result
        }
        return left.size - right.size
    }
}
