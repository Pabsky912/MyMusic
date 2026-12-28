package app.mymusic.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.mymusic.R
import app.mymusic.cloud.CloudException
import app.mymusic.cloud.Clouds
import app.mymusic.songs.Artists
import app.mymusic.songs.Copy
import app.mymusic.songs.LinkedSongs
import java.io.IOException

data class Folder(val id: String, val name: String)

data class Song(val uri: Uri, val fileName: String) {
    val title get() = fileName.substringBeforeLast('.')
}

data class FolderContents(val folders: List<Folder>, val songs: List<Song>, /** How many songs you took out. */ val removed: Int = 0)

/** A song on the phone and the name of its folder. */
data class PhoneFile(val song: Song, val folder: String)

/**
 * Your saved songs, plus the one folder you chose in Android's folder picker. Harmony can't see anything else.
 * Folders are read when opened, so there is no index to build and new songs show up straight away.
 */
class MusicLibrary(
    context: Context,
    private val clouds: Clouds,
    /** Every song on the phone with its artist. Without "fresh", only if they've been read before. */
    private val phoneSongs: (fresh: Boolean) -> List<Copy>?,
) {
    private val resolver = context.contentResolver
    private val saved = SavedSongs(context)
    val own = OwnLibraries(context)
    val order = SongOrder(context)
    val links = LinkedSongs(context)
    val removed = RemovedSongs(context)
    private val favourites = Folder(OwnLibraries.FAVOURITES, context.getString(R.string.favourites))
    private val artists = Folder(ARTISTS, context.getString(R.string.artists))
    private val noArtist = context.getString(R.string.artist_unknown)
    @Volatile private var grouped: Pair<List<Copy>, Map<String, Artists.Group<Copy>>>? = null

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

    private fun ordered(folder: Folder, contents: FolderContents): FolderContents {
        val gone = removed.from(folder.id)
        val songs = if (gone.isEmpty()) contents.songs else contents.songs.filter { it.uri.toString() !in gone }
        return contents.copy(songs = order.apply(folder.id, songs), removed = contents.songs.size - songs.size)
    }

    private fun read(folder: Folder): FolderContents = when (folder) {
        HOME -> {
            val phone = onPhone()
            val folders = own.folders() + clouds.albums() + phone.folders
            // A new, empty app shows how to begin instead.
            val nothing = folders.isEmpty() && phone.songs.isEmpty() && own.favourites.value.isEmpty()
            phone.copy(folders = if (nothing) emptyList() else listOfNotNull(favourites, artists.takeIf { phone.folders.isNotEmpty() || phone.songs.isNotEmpty() }) + folders)
        }
        SAVED -> saved("")
        else ->
            if (folder.id == ARTISTS || isArtist(folder.id)) byArtist(folder, fresh = true) ?: FolderContents(emptyList(), emptyList())
            else if (OwnLibraries.isOwn(folder.id)) FolderContents(emptyList(), own.songs(folder.id))
            else if (Clouds.isCloud(folder.id)) clouds.contents(folder)
            else if (folder.id.startsWith(SAVED_PREFIX)) saved(folder.id.removePrefix(SAVED_PREFIX))
            else chosen(tree ?: throw IOException("No music folder"), folder.id)
    }

    /** Quick look at a folder, using what a cloud drive showed last time if possible. */
    @Throws(IOException::class)
    fun glance(folder: Folder): FolderContents = remembered(folder) ?: contents(folder)

    fun remembered(folder: Folder): FolderContents? = when {
        Clouds.isCloud(folder.id) -> clouds.remembered(folder)
        folder.id == ARTISTS || isArtist(folder.id) -> byArtist(folder, fresh = false)
        else -> null
    }?.let { ordered(folder, it) }

    /** A page for each artist, or one artist's songs. */
    private fun byArtist(folder: Folder, fresh: Boolean): FolderContents? {
        val songs = phoneSongs(fresh) ?: return null
        val groups = grouped?.takeIf { it.first === songs }?.second
            ?: Artists.group(songs) { it.facts }.associateBy { it.key }.also { grouped = songs to it }
        if (folder.id == ARTISTS) return FolderContents(groups.values.map { Folder("$ARTIST_PREFIX${it.key}", it.name ?: noArtist) }, emptyList())
        val found = groups[folder.id.removePrefix(ARTIST_PREFIX)]?.songs.orEmpty().map { it.song }
        return FolderContents(emptyList(), found.sortedWith(compareBy(NaturalOrder) { it.fileName }))
    }

    /** The page of a song's artist, and the page that's in. Null if nobody knows who it's by. */
    fun artistOf(song: Song): List<Folder>? {
        for (fresh in listOf(false, true)) {
            byArtist(artists, fresh)
            val groups = grouped?.second?.values ?: continue
            // The same file can have two addresses.
            val group = groups.firstOrNull { group -> group.songs.any { it.song.uri == song.uri } }
                ?: groups.firstOrNull { group -> group.songs.any { it.song.fileName == song.fileName } } ?: continue
            return group.name?.let { listOf(artists, Folder("$ARTIST_PREFIX${group.key}", it)) }
        }
        return null
    }

    private fun saved(path: String): FolderContents {
        val start = if (path.isEmpty()) SAVED_PREFIX else "$SAVED_PREFIX$path/"
        return withLinks(path, FolderContents(saved.folders(path).map { Folder("$start$it", it) }, saved.list(path)))
    }

    /** Adds songs that belong in this folder but were already somewhere else on the phone. */
    private fun withLinks(path: String, contents: FolderContents): FolderContents {
        val start = if (path.isEmpty()) SAVED_PREFIX else "$SAVED_PREFIX$path/"
        val more = links.folders(path) - contents.folders.map { it.name }.toSet()
        val folders = if (more.isEmpty()) contents.folders else (contents.folders + more.map { Folder("$start$it", it) }).sortedWith(compareBy(NaturalOrder) { it.name })
        val linked = links.songs(path).filter { link -> contents.songs.none { it.uri == link.uri } }
        val songs = if (linked.isEmpty()) contents.songs else (contents.songs + linked).sortedWith(compareBy(NaturalOrder) { it.fileName })
        return FolderContents(folders, songs)
    }

    private fun inSaved(path: String): List<PhoneFile> = saved.list(path).map { PhoneFile(it, path.substringAfterLast('/').ifEmpty { SavedSongs.FOLDER }) } +
        saved.folders(path).flatMap { inSaved(if (path.isEmpty()) it else "$path/$it") }

    /** The songs in a saved song's folder, so something can play after it. */
    fun songsAround(song: Song): List<Song> {
        val path = saved.folderOf(song.uri) ?: return listOf(song)
        val songs = contents(if (path.isEmpty()) SAVED else Folder("$SAVED_PREFIX$path", "")).songs
        return if (song in songs) songs else listOf(song)
    }

    /** Song files really inside [folder] on the phone, not ones it only points at. */
    @Throws(IOException::class)
    fun filesUnder(folder: Folder): List<Song> {
        if (folder == HOME || OwnLibraries.isOwn(folder.id) || Clouds.isCloud(folder.id) || folder.id.startsWith(ARTISTS)) return emptyList()
        if (folder == SAVED || folder.id.startsWith(SAVED_PREFIX)) return inSaved(savedPathOf(folder).orEmpty()).map { it.song }
        val tree = tree ?: throw IOException("No music folder")
        fun inside(id: String): List<Song> = files(tree, id).let { contents -> contents.folders.flatMap { inside(it.id) } + contents.songs }
        return inside(folder.id)
    }

    /** Songs that favourites, your own libraries and playlist folders point at. */
    fun mentions(): Map<Folder, List<Song>> = (listOf(favourites) + own.folders()).associateWith { own.songs(it.id) } +
        links.all().map { (path, songs) -> Folder("$SAVED_PREFIX$path", path.substringAfterLast('/').ifEmpty { SavedSongs.FOLDER }) to songs }

    val chosenIsPhoneStorage get() = tree?.authority == PHONE_STORAGE

    /** Every song file on the phone that Harmony can see, once each. */
    fun phoneFiles(): List<PhoneFile> {
        val tree = tree ?: return inSaved("")
        val top = DocumentsContract.getTreeDocumentId(tree)
        val holdsSaved = tree.authority == PHONE_STORAGE && top in aboveSaved
        fun inChosen(folder: Folder): List<PhoneFile> {
            // Already listed as saved songs.
            if (!holdsSaved && tree.authority == PHONE_STORAGE && savedPathOf(folder.id) != null) return emptyList()
            val contents = try {
                files(tree, folder.id)
            } catch (_: IOException) {
                return emptyList()
            }
            return contents.songs.map { PhoneFile(it, folder.name) } + contents.folders.flatMap(::inChosen)
        }
        val chosen = inChosen(Folder(top, top.substringAfter(':').substringAfterLast('/')))
        return if (holdsSaved) chosen else inSaved("") + chosen
    }

    /** Every song Harmony can see, for picking from. */
    @Throws(IOException::class)
    fun allSongs(): List<Song> {
        val top = onPhone()
        return top.folders.flatMap { songsUnder(it, alsoRemoved = true) } + top.songs + clouds.rememberedSongs()
    }

    private fun onPhone(): FolderContents {
        val tree = tree
        val id = tree?.let(DocumentsContract::getTreeDocumentId)
        val chosen = if (tree != null && id != null) chosen(tree, id) else FolderContents(emptyList(), emptyList())
        // If the chosen folder already contains Music/Harmony, listing it again would show songs twice.
        val alreadyInside = tree?.authority == PHONE_STORAGE && id in aboveSaved
        if (alreadyInside || saved.isEmpty() && links.folders("").isEmpty()) return chosen
        return chosen.copy(folders = listOf(SAVED) + chosen.folders)
    }

    private fun chosen(tree: Uri, folderId: String): FolderContents {
        val contents = files(tree, folderId)
        val path = if (tree.authority == PHONE_STORAGE) savedPathOf(folderId) else null
        return if (path == null) contents else withLinks(path, contents)
    }

    private fun files(tree: Uri, folderId: String): FolderContents {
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
    fun songsUnder(folder: Folder, alsoRemoved: Boolean = false): List<Song> {
        val seen = mutableSetOf<String>()
        fun inside(folder: Folder): List<Song> {
            // Google Drive's shortcuts can lead back to a folder further up.
            if (!seen.add(folder.id)) return emptyList()
            val contents = if (alsoRemoved) read(folder) else contents(folder)
            return contents.folders.flatMap(::inside) + contents.songs
        }
        // Your own libraries repeat songs that are in folders too.
        if (folder != HOME) return inside(folder).distinctBy { it.uri }
        val home = contents(HOME)
        // Artist pages only repeat what's in the other folders.
        val inFolders = home.folders.filter { it.id != ARTISTS }.flatMap {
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
        /** A page for each artist, worked out from the songs. No files are moved. */
        const val ARTISTS = "mymusic:artists"
        private const val ARTIST_PREFIX = "$ARTISTS/"

        fun isArtist(folderId: String) = folderId.startsWith(ARTIST_PREFIX)

        const val SAVED_PREFIX = "mymusic:saved/"

        /** Folders that already contain the saved songs. */
        private val aboveSaved = setOf("primary:", "primary:Music", "primary:${SavedSongs.PLACE}")

        /** "primary:Music/Harmony/Album" is "Album" among the saved songs. Null for folders outside. */
        internal fun savedPathOf(documentId: String): String? {
            val top = "primary:${SavedSongs.PLACE}"
            return if (documentId == top) "" else if (documentId.startsWith("$top/")) documentId.removePrefix("$top/") else null
        }

        /** Where a folder is inside Music/Harmony, however it was opened. */
        internal fun savedPathOf(folder: Folder): String? = when {
            folder == SAVED -> ""
            folder.id.startsWith(SAVED_PREFIX) -> folder.id.removePrefix(SAVED_PREFIX)
            else -> savedPathOf(folder.id)
        }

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
