package app.mymusic

import android.app.Application
import app.mymusic.cloud.CloudSource
import app.mymusic.cloud.Clouds
import app.mymusic.converter.Converter
import app.mymusic.converter.PlaylistDownloader
import app.mymusic.converter.YouTubeSource
import app.mymusic.finder.SongFinder
import app.mymusic.finder.YouTubeFinderSource
import app.mymusic.library.MusicLibrary
import app.mymusic.songs.SongIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/** What Harmony calls itself to websites. Android's own text would give away the phone's model. */
const val USER_AGENT = "Harmony"

class HarmonyApp : Application() {
    val appearance by lazy { Appearance(this) }
    val converter by lazy { Converter(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val clouds by lazy { Clouds(this) }
    val library: MusicLibrary by lazy { MusicLibrary(this, clouds) { songs.phoneSongs(it) } }
    val songs: SongIndex by lazy { SongIndex(this, library, clouds, scope) }
    val youTube by lazy { YouTubeSource(this, converter, songs, library.links) }
    val cloudSource by lazy { CloudSource(this, clouds, youTube, library.links, songs) }
    val playlists by lazy { PlaylistDownloader(cloudSource, scope) }
    /** Stops the single song being converted, or null if there isn't one. */
    val converting = MutableStateFlow<(() -> Unit)?>(null)
    val finder by lazy { SongFinder(YouTubeFinderSource(converter), scope) }
}
