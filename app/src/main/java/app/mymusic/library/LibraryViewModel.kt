package app.mymusic.library

import android.app.Application
import android.net.Uri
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

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val library = MusicLibrary(app)
    private val _state = MutableStateFlow(LibraryState())
    val state = _state.asStateFlow()
    private var loading: Job? = null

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

    /** Collects every song in the open folder and below, then hands them to [play]. */
    fun collect(play: (List<Song>) -> Unit) {
        val folder = _state.value.path.last()
        viewModelScope.launch {
            try {
                val songs = withContext(Dispatchers.IO) { library.songsUnder(folder) }
                if (songs.isNotEmpty()) play(songs)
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
}
