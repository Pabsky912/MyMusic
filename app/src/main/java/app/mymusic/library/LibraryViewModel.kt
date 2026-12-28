package app.mymusic.library

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mymusic.MyMusicApp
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

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyMusicApp
    private val library = MusicLibrary(app, app.clouds)
    private val clouds = app.clouds
    private val downloads = app.playlists
    val downloading = downloads.state
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()
    private var loading: Job? = null

    val looks = FolderLooks(app)
    val songInfo = SongInfoReader(app, clouds)
    private val summaries = mutableMapOf<String, FolderSummary>()

    private val _editing = MutableStateFlow<Editing?>(null)
    val editing = _editing.asStateFlow()
    private val _adding = MutableStateFlow<Adding?>(null)
    val adding = _adding.asStateFlow()
    private val _reordering = MutableStateFlow<Reordering?>(null)
    val reordering = _reordering.asStateFlow()
    private val _sending = MutableStateFlow<List<Song>?>(null)

    /** Songs waiting for you to pick an app to send them to. */
    val sending = _sending.asStateFlow()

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

    fun send(songs: List<Song>?) {
        _sending.value = songs
    }

    fun edit(folder: Folder) {
        _editing.value = Editing(folder, looks.all.value[folder.id] ?: FolderLook())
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
        downloads.start { if (song == null) app.cloudSource.list(folder, path) else Playlist(song.title, listOf(CloudSource.entry(song, path))) }
    }

    fun cancelDownload() = downloads.cancel()

    fun dismissDownload() = downloads.dismiss()

    /** Deletes one of your own libraries, or takes out a cloud album. Its songs stay where they are. */
    fun takeOut(folder: Folder) {
        when {
            OwnLibraries.isOwn(folder.id) -> library.own.delete(folder.id)
            isCloudAlbum(folder) -> clouds.removeAlbum(folder.id)
            else -> return
        }
        looks.remove(folder.id)
        library.order.clear(folder.id)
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

    fun removeFromOwn(folder: Folder, song: Song) {
        library.own.remove(folder.id, song)
        summaries -= folder.id
        refresh()
    }

    private companion object {
        /** Enough to find four covers without opening every song in a big folder. */
        const val SONGS_TRIED = 16
    }
}
