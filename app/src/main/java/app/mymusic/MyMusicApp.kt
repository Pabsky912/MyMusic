package app.mymusic

import android.app.Application
import app.mymusic.converter.Converter
import app.mymusic.converter.PlaylistDownloader
import app.mymusic.converter.YouTubeSource
import app.mymusic.finder.SongFinder
import app.mymusic.finder.YouTubeFinderSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MyMusicApp : Application() {
    val converter by lazy { Converter(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val playlists by lazy { PlaylistDownloader(YouTubeSource(this, converter), scope) }
    val finder by lazy { SongFinder(YouTubeFinderSource(converter), scope) }
}
