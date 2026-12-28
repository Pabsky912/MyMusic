package app.mymusic

import android.app.Application
import app.mymusic.converter.Converter
import app.mymusic.converter.PlaylistDownloader
import app.mymusic.converter.YouTubeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MyMusicApp : Application() {
    val converter by lazy { Converter(this) }
    val playlists by lazy { PlaylistDownloader(YouTubeSource(this, converter), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
}
