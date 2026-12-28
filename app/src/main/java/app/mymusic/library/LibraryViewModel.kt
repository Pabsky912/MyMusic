package app.mymusic.library

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
)

/** What a folder's tile shows. */
class FolderSummary(val songs: Int, val folders: Int, val covers: List<ImageBitmap>)

/** A folder whose look is being changed. Nothing is kept until it's saved. */
data class Editing(val folder: Folder, val look: FolderLook, val isNew: Boolean = false, val photoFailed: Boolean = false)

/** Choosing songs for one of your own libraries. */
data class Adding(val folder: Folder, val songs: List<Song>? = null, val failed: Boolean = false)

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val library = MusicLibrary(app)
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()
    private var loading: Job? = null

    val looks = FolderLooks(app)
    val songInfo = SongInfoReader(app)
    private val summaries = mutableMapOf<String, FolderSummary>()

    private val _editing = MutableStateFlow<Editing?>(null)
    val editing = _editing.asStateFlow()
    private val _adding = MutableStateFlow<Adding?>(null)
    val adding = _adding.asStateFlow()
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
        viewModelScope.launch {
            try {
                val songs = withContext(Dispatchers.IO) { library.songsUnder(folder) }
                if (songs.isNotEmpty()) use(songs)
            } catch (_: IOException) {
                _state.update { it.copy(failed = true) }
            }
        }
    }

    private fun load(path: List<Folder>) {
        loading?.cancel()
        _state.update {
            // Keep showing the same folder while it refreshes; clear it when moving to another.
            if (it.path == path) it.copy(loading = true) else LibraryState(path = path)
        }
        loading = viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    LibraryState(path, library.hasChosenFolder, library.contents(path.last()), loading = false)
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
                val contents = library.contents(folder)
                val songs = contents.songs.ifEmpty {
                    contents.folders.take(4).flatMap { library.contents(it).songs.take(SONGS_TRIED / 4) }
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

    /** Deletes one of your own libraries. Its songs stay where they are. */
    fun deleteOwn(folder: Folder) {
        if (!OwnLibraries.isOwn(folder.id)) return
        library.own.delete(folder.id)
        looks.remove(folder.id)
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
