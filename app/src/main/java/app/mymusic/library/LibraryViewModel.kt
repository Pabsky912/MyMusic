package app.mymusic.library

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mymusic.HarmonyApp
import app.mymusic.cloud.CloudException
import app.mymusic.cloud.CloudProblem
import app.mymusic.cloud.CloudSource
import app.mymusic.cloud.Clouds
import app.mymusic.converter.Playlist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class LibraryState(
    /** From the start of the library down to the open folder. */
    val path: List<Folder> = listOf(MusicLibrary.HOME),
    val hasChosenFolder: Boolean = true,
    val contents: FolderContents? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val cloudProblem: CloudProblem? = null,
)

/** What a folder's tile shows. */
class FolderSummary(val songs: Int, val folders: Int, val covers: List<ImageBitmap>)

/** A folder whose look is being changed. Nothing is kept until it's saved. */
data class Editing(val folder: Folder, val look: FolderLook, val isNew: Boolean = false, val photoFailed: Boolean = false)

/** Choosing songs for one of your own libraries. */
data class Adding(val folder: Folder, val songs: List<Song>? = null, val failed: Boolean = false)

/** Putting a folder's songs in another order. */
data class Reordering(val folder: Folder, val songs: List<Song>)

/** Deleting something, from the question to the result. */
data class Deleting(
    val kind: Kind,
    val name: String,
    val folder: Folder? = null,
    /** Null while it's being worked out. Only files on the phone need one. */
    val plan: DeletePlan? = null,
    val alsoIn: List<String> = emptyList(),
    /** Where a single song is. */
    val place: String = "",
    val running: Boolean = false,
    /** Android's own question, waiting to be shown. */
    val question: IntentSender? = null,
    /** Songs that couldn't be deleted. */
    val left: Int = 0,
    val folderStays: Boolean = false,
) {
    enum class Kind { FOLDER, SONG, /** Its songs stay. */ LIBRARY, CLOUD_ALBUM }

    val onPhone get() = kind == Kind.FOLDER || kind == Kind.SONG
}

/** A song on its way to one of your [playlists]. */
class Filing(val song: Song, val playlists: List<Folder>)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HarmonyApp
    private val library = app.library
    private val clouds = app.clouds
    private val downloads = app.playlists
    val downloading = downloads.state
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()
    private var loading: Job? = null

    val looks = FolderLooks(app)
    val favourites = library.own.favourites
    val songInfo = SongInfoReader(app, clouds)
    private val summaries = mutableMapOf<String, FolderSummary>()

    private val _editing = MutableStateFlow<Editing?>(null)
    val editing = _editing.asStateFlow()
    private val _adding = MutableStateFlow<Adding?>(null)
    val adding = _adding.asStateFlow()
    private val _reordering = MutableStateFlow<Reordering?>(null)
    val reordering = _reordering.asStateFlow()
    private val deletion = SongDeletion(app, library)
    private val _deleting = MutableStateFlow<Deleting?>(null)
    val deleting = _deleting.asStateFlow()
    private val _filing = MutableStateFlow<Filing?>(null)
    val filing = _filing.asStateFlow()

    fun choose(folder: Uri) {
        try {
            library.choose(folder)
        } catch (_: SecurityException) {
            _state.update { it.copy(failed = true) }
            return
        }
        load(listOf(MusicLibrary.HOME))
    }

    /** Reads the open folder again, so newly saved songs appear. */
    fun refresh() = load(_state.value.path)

    fun open(folder: Folder) = load(_state.value.path + folder)

    fun back() = load(_state.value.path.dropLast(1))

    /** Collects every song in the open folder and below, then hands them to [use]. */
    fun collect(use: (List<Song>) -> Unit) {
        val folder = _state.value.path.last()
        val slow = Clouds.isCloud(folder.id)
        if (slow) _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            try {
                val songs = withContext(Dispatchers.IO) { library.songsUnder(folder) }
                if (songs.isNotEmpty()) use(songs)
            } catch (e: CloudException) {
                _state.update { if (it.path.last() == folder) it.copy(cloudProblem = e.problem) else it }
            } catch (_: IOException) {
                _state.update { it.copy(failed = true) }
            }
            if (slow) _state.update { if (it.path.last() == folder) it.copy(loading = false) else it }
        }
    }

    /** Plays a song and then the rest of its folder. */
    fun playFrom(song: Song, play: (List<Song>, Int) -> Unit) {
        viewModelScope.launch {
            val songs = withContext(Dispatchers.IO) { runCatching { library.songsAround(song) }.getOrDefault(listOf(song)) }
            play(songs, songs.indexOf(song))
        }
    }

    private fun load(path: List<Folder>) {
        loading?.cancel()
        _state.update {
            // Keep showing the same folder while it refreshes; clear it when moving to another.
            if (it.path == path) it.copy(loading = true) else LibraryState(path = path)
        }
        loading = viewModelScope.launch {
            if (_state.value.contents == null) {
                // Shows a cloud folder straight away, then checks for changes.
                val before = withContext(Dispatchers.IO) { library.remembered(path.last()) }
                if (before != null) _state.update { it.copy(contents = before) }
            }
            val loaded = withContext(Dispatchers.IO) {
                try {
                    LibraryState(path, library.hasChosenFolder, library.contents(path.last()), loading = false)
                } catch (e: CloudException) {
                    LibraryState(path, library.hasChosenFolder, library.remembered(path.last()), loading = false, cloudProblem = e.problem)
                } catch (_: IOException) {
                    LibraryState(path, library.hasChosenFolder, loading = false, failed = true)
                }
            }
            _state.value = loaded
        }
    }

    fun rememberedSummary(folder: Folder): FolderSummary? = summaries[folder.id]

    /** Reads a folder's size and up to four different covers from inside it. */
    suspend fun summary(folder: Folder): FolderSummary {
        val result = withContext(Dispatchers.IO) {
            try {
                val contents = library.glance(folder)
                val songs = contents.songs.ifEmpty {
                    contents.folders.take(4).flatMap { library.glance(it).songs.take(SONGS_TRIED / 4) }
                }
                val covers = linkedMapOf<Int, ImageBitmap>()
                for (song in songs.take(SONGS_TRIED)) {
                    val info = songInfo.read(song)
                    info.cover?.let { covers.putIfAbsent(info.coverId, it) }
                    if (covers.size == 4) break
                }
                FolderSummary(contents.songs.size, contents.folders.size, covers.values.toList())
            } catch (_: IOException) {
                FolderSummary(0, 0, emptyList())
            }
        }
        summaries[folder.id] = result
        return result
    }

    /** Asks which of your own playlists a song should go in. */
    fun startFiling(song: Song) {
        viewModelScope.launch {
            _filing.value = Filing(song, withContext(Dispatchers.IO) { library.own.folders() }.map { it.copy(name = nameOf(it)) })
        }
    }

    fun stopFiling() {
        _filing.value = null
    }

    fun file(playlist: Folder) {
        val song = _filing.value?.song ?: return
        library.own.add(playlist.id, listOf(song))
        _filing.value = null
        summaries -= playlist.id
        refresh()
    }

    fun fileInNew(name: String) = file(Folder(OwnLibraries.newId(), name).also(library.own::create))

    fun openArtist(song: Song, onUnknown: () -> Unit) {
        viewModelScope.launch {
            val pages = withContext(Dispatchers.IO) { runCatching { library.artistOf(song) }.getOrNull() }
            if (pages == null) onUnknown() else load(listOf(MusicLibrary.HOME) + pages)
        }
    }

    fun edit(folder: Folder) {
        _editing.value = Editing(folder, looks.all.value[folder.id] ?: FolderLook.first(folder.id))
    }

    fun newLibrary() {
        _editing.value = Editing(Folder(OwnLibraries.newId(), ""), FolderLook(), isNew = true)
    }

    fun changeLook(change: (FolderLook) -> FolderLook) = _editing.update { it?.copy(look = change(it.look), photoFailed = false) }

    fun usePhoto(picture: Uri) {
        viewModelScope.launch {
            val photo = withContext(Dispatchers.IO) { runCatching { looks.copyPhoto(picture) }.getOrNull() }
            if (photo == null) _editing.update { it?.copy(photoFailed = true) } else changeLook { it.copy(background = photo) }
        }
    }

    fun cancelEdit() {
        _editing.value = null
        looks.deleteUnusedPhotos()
    }

    fun saveEdit() {
        val editing = _editing.value ?: return
        val name = editing.look.name?.trim()?.ifEmpty { null }
        if (editing.isNew) {
            val folder = editing.folder.copy(name = name ?: return)
            library.own.create(folder)
            looks.save(folder.id, editing.look.copy(name = null))
            open(folder)
        } else {
            looks.save(editing.folder.id, editing.look.copy(name = name.takeIf { it != editing.folder.name }))
        }
        _editing.value = null
    }

    fun isCloudAlbum(folder: Folder) = clouds.isAlbum(folder.id)

    /** Shows a cloud folder in the library and opens it. */
    fun addAlbum(folder: Folder) {
        clouds.addAlbum(folder)
        load(listOf(MusicLibrary.HOME, folder))
    }

    /** Downloads the open cloud folder with its layout, or one [song] from it. */
    fun download(song: Song? = null) {
        val inside = _state.value.path.drop(1)
        val folder = inside.last()
        // Songs in one of your own libraries go to a folder named after it.
        val path = CloudSource.pathOf(inside.map { it.name })
        downloads.start { if (song == null) app.cloudSource.list(folder, path).let { all ->
            // Not the ones you took out.
            val gone = library.removed.folderIds.filter(Clouds::isCloud).flatMap(library.removed::from).toSet()
            all.copy(songs = all.songs.filter { it.id !in gone })
        } else Playlist(song.title, listOf(CloudSource.entry(song, path))) }
    }

    /** Downloads songs that were left out because they seemed to be on the phone already. */
    fun downloadAlike() = downloads.startAlike()

    fun cancelDownload() = downloads.cancel()

    fun dismissDownload() = downloads.dismiss()

    /** What the delete button would do to a folder, or null if it can't be deleted. */
    fun deleteKind(folder: Folder): Deleting.Kind? = when {
        folder.id == OwnLibraries.FAVOURITES -> null
        OwnLibraries.isOwn(folder.id) -> Deleting.Kind.LIBRARY
        isCloudAlbum(folder) -> Deleting.Kind.CLOUD_ALBUM
        deletion.canDelete(folder) -> Deleting.Kind.FOLDER
        else -> null
    }

    fun canDelete(song: Song) = deletion.canDelete(song)

    private fun nameOf(folder: Folder) = looks.all.value[folder.id]?.name ?: folder.name

    fun askToDelete(folder: Folder) {
        val asked = Deleting(deleteKind(folder) ?: return, nameOf(folder), folder)
        _deleting.value = asked
        if (asked.onPhone) work(asked) { deletion.plan(folder) }
    }

    fun askToDelete(song: Song) {
        val asked = Deleting(Deleting.Kind.SONG, song.title)
        _deleting.value = asked
        work(asked) { deletion.plan(song) }
    }

    private fun work(asked: Deleting, plan: () -> DeletePlan) {
        viewModelScope.launch {
            val ready = withContext(Dispatchers.IO) {
                runCatching {
                    plan().let { asked.copy(plan = it, alsoIn = it.alsoIn.map(::nameOf).distinct(), place = if (asked.folder == null) deletion.placeOf(it.songs.first().uri).orEmpty().substringBeforeLast('/') else "") }
                }.getOrNull()
            }
            if (_deleting.value === asked) _deleting.value = ready
            if (ready == null) _state.update { it.copy(failed = true) }
        }
    }

    fun stopDeleting() {
        _deleting.value = null
    }

    /** [onDeleted] gets the addresses of songs that no longer exist. */
    fun delete(onDeleted: (Set<String>) -> Unit) {
        val asked = _deleting.value ?: return
        if (asked.running) return
        if (!asked.onPhone) {
            _deleting.value = null
            asked.folder?.let(::takeOut)
            return
        }
        val plan = asked.plan ?: return
        _deleting.value = asked.copy(running = true)
        viewModelScope.launch {
            val question = withContext(Dispatchers.IO) { deletion.permission(plan) }
            if (question != null) _deleting.update { it?.copy(question = question) } else finishDelete(allowed = true, onDeleted)
        }
    }

    /** The question has been shown, so turning the phone mustn't show it again. */
    fun askedAndroid() = _deleting.update { it?.copy(question = null) }

    /** Saying no to Android's question means nothing at all is deleted. */
    fun finishDelete(allowed: Boolean, onDeleted: (Set<String>) -> Unit) {
        val asked = _deleting.value ?: return
        val plan = asked.plan
        if (!allowed || plan == null) return stopDeleting()
        viewModelScope.launch {
            val left = withContext(Dispatchers.IO) { deletion.delete(plan, asked.folder) }
            val stays = asked.folder != null && left.isEmpty() && withContext(Dispatchers.IO) { deletion.folderStays(asked.folder) }
            val kept = left.map { it.uri }.toSet()
            onDeleted((plan.songs.filter { it.uri !in kept } + if (left.isEmpty()) plan.mentions else emptyList()).map { it.uri.toString() }.toSet())
            summaries.clear()
            val folder = asked.folder
            if (folder != null && left.isEmpty()) {
                looks.all.value.keys.filter { SongDeletion.isInside(it, folder) }.forEach(looks::remove)
                library.order.folderIds.filter { SongDeletion.isInside(it, folder) }.forEach(library.order::clear)
                library.removed.folderIds.filter { SongDeletion.isInside(it, folder) }.forEach(library.removed::clear)
                _editing.value = null
            }
            _deleting.value = if (left.isEmpty() && !stays) null else asked.copy(running = false, left = left.size, folderStays = stays)
            // Leaves the folder if it has just been deleted.
            load(if (folder != null && left.isEmpty()) _state.value.path.takeWhile { it.id != folder.id } else _state.value.path)
        }
    }

    /** Deletes one of your own libraries, or takes out a cloud album. Its songs stay where they are. */
    private fun takeOut(folder: Folder) {
        when {
            OwnLibraries.isOwn(folder.id) -> library.own.delete(folder.id)
            isCloudAlbum(folder) -> clouds.removeAlbum(folder.id)
            else -> return
        }
        looks.remove(folder.id)
        library.order.clear(folder.id)
        library.removed.clear(folder.id)
        _editing.value = null
        load(_state.value.path.filter { it.id != folder.id })
    }

    fun startAdding(folder: Folder) {
        _adding.value = Adding(folder)
        viewModelScope.launch {
            val songs = withContext(Dispatchers.IO) { runCatching { library.allSongs() }.getOrNull() }
            _adding.update { if (it?.folder == folder) it.copy(songs = songs.orEmpty(), failed = songs == null) else it }
        }
    }

    fun stopAdding() {
        _adding.value = null
    }

    fun add(songs: List<Song>) {
        val folder = _adding.value?.folder ?: return
        library.own.add(folder.id, songs)
        _adding.value = null
        summaries -= folder.id
        refresh()
    }

    fun toggleFavourite(song: Song) {
        library.own.toggleFavourite(song)
        summaries -= OwnLibraries.FAVOURITES
        val open = _state.value.path.last()
        if (open == MusicLibrary.HOME || open.id == OwnLibraries.FAVOURITES) refresh()
    }

    fun startReordering(folder: Folder, songs: List<Song>) {
        _reordering.value = Reordering(folder, songs)
    }

    fun stopReordering() {
        _reordering.value = null
    }

    fun saveOrder(songs: List<Song>) {
        val folder = _reordering.value?.folder ?: return
        // Folders are sorted by name anyway, so new songs can keep finding their place.
        val byName = !OwnLibraries.isOwn(folder.id) && songs == songs.sortedWith(compareBy(NaturalOrder) { it.fileName })
        if (byName) library.order.clear(folder.id) else library.order.save(folder.id, songs)
        _reordering.value = null
        summaries -= folder.id
        refresh()
    }

    /** Takes a song out of the open folder. The file stays. */
    fun takeOut(folder: Folder, song: Song) {
        if (OwnLibraries.isOwn(folder.id)) library.own.remove(folder.id, song) else library.removed.add(folder.id, song)
        summaries -= folder.id
        refresh()
    }

    fun bringBack(folder: Folder) {
        library.removed.clear(folder.id)
        summaries -= folder.id
        refresh()
    }

    private companion object {
        /** Enough to find four covers without opening every song in a big folder. */
        const val SONGS_TRIED = 16
    }
}
