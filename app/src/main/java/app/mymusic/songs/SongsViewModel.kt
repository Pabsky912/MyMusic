package app.mymusic.songs

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mymusic.MyMusicApp
import app.mymusic.cloud.Cloud
import app.mymusic.finder.SongMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class SongFilter {
    ALL, PHONE, ONEDRIVE, GOOGLE_DRIVE, /** More than one copy on the phone. */ REPEATED;

    fun accepts(song: TrackedSong) = when (this) {
        ALL -> true
        PHONE -> song.timesOnPhone > 0
        ONEDRIVE -> song.isIn(Cloud.ONEDRIVE)
        GOOGLE_DRIVE -> song.isIn(Cloud.GOOGLE_DRIVE)
        REPEATED -> song.timesOnPhone > 1
    }
}

class SongList(val songs: List<TrackedSong>, val counts: Map<SongFilter, Int>)

class SongsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyMusicApp
    val index = app.songs
    private val _filter = MutableStateFlow(SongFilter.ALL)
    val filter = _filter.asStateFlow()
    private val _search = MutableStateFlow("")
    val search = _search.asStateFlow()

    /** Null until the phone has been read. */
    val shown = combine(index.state.map { it.songs }, _filter, _search) { songs, filter, search ->
        val words = SongMatcher.words(search)
        songs?.let { all ->
            SongList(
                all.filter { song -> filter.accepts(song) && (words.isEmpty() || SongMatcher.plain("${song.best.song.title} ${song.artist.orEmpty()}").let { text -> words.all { it in text } }) },
                SongFilter.entries.associateWith { all.count(it::accepts) },
            )
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun show(filter: SongFilter) {
        _filter.value = filter
    }

    fun search(text: String) {
        _search.value = text
    }

    /** Runs while the screen is open. */
    suspend fun followDownloads() = index.follow(app.playlists.state.map { it.saved })
}
