package app.mymusic

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.cloud.CloudViewModel
import app.mymusic.cloud.Clouds
import app.mymusic.converter.ConverterScreen
import app.mymusic.converter.ConverterViewModel
import app.mymusic.library.LibraryScreen
import app.mymusic.library.LibraryViewModel
import app.mymusic.library.Song
import app.mymusic.player.MiniPlayer
import app.mymusic.player.NowPlaying
import app.mymusic.player.PlayerViewModel
import app.mymusic.player.PlayerSheet
import app.mymusic.player.QueueScreen
import app.mymusic.songs.SongsScreen
import app.mymusic.songs.SongsViewModel
import app.mymusic.trimmer.TrimViewModel
import kotlinx.coroutines.delay

/**
 * [sharedLinks] goes up each time a link is shared to the app, which opens the converter. [cloudReturns] goes up when
 * the browser comes back from a sign-in, which opens the library.
 */
@Composable
fun AppScreen(
    library: LibraryViewModel,
    cloud: CloudViewModel,
    trimmer: TrimViewModel,
    player: PlayerViewModel,
    converter: ConverterViewModel,
    songs: SongsViewModel,
    sharedLinks: Int,
    cloudReturns: Int,
    openedSongs: Int,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.LIBRARY) }
    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val addToQueue = { song: Song ->
        if (player.addToQueue(song)) Toast.makeText(context, R.string.queue_done, Toast.LENGTH_SHORT).show()
    }
    val favourites by library.favourites.collectAsStateWithLifecycle()
    val playing by player.state.collectAsStateWithLifecycle()

    LaunchedEffect(sharedLinks) {
        if (sharedLinks > 0) {
            tab = Tab.CONVERT
            nowPlayingOpen = false
            queueOpen = false
        }
    }

    LaunchedEffect(openedSongs) {
        if (openedSongs > 0) {
            nowPlayingOpen = true
            queueOpen = false
        }
    }

    LaunchedEffect(cloudReturns) {
        if (cloudReturns > 0) {
            tab = Tab.LIBRARY
            nowPlayingOpen = false
            queueOpen = false
        }
    }

    val playerShown = nowPlayingOpen && playing.songId != null
    // Screen readers shouldn't wander into what's behind the player.
    Scaffold(
        if (playerShown) Modifier.clearAndSetSemantics { } else Modifier,
        bottomBar = {
            Column {
                playing.failedTitle?.let {
                    LaunchedEffect(it) {
                        delay(6_000)
                        player.dismissFailure()
                    }
                    Text(
                        stringResource(if (Clouds.isCloudSong(playing.songId)) R.string.error_play_cloud else R.string.error_play, it),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp),
                    )
                }
                if (playing.songId != null) {
                    MiniPlayer(playing, player, playing.songId in favourites, library::toggleFavourite, onOpen = { nowPlayingOpen = true })
                }
                BottomBar(tab, onSelect = { tab = it })
            }
        },
    ) { padding ->
        // The lists go on behind the bar and the small player, and end above them.
        val barHeight = padding.calculateBottomPadding()
        val modifier = Modifier.padding(top = padding.calculateTopPadding()).consumeWindowInsets(padding)
        when (tab) {
            Tab.LIBRARY -> LibraryScreen(library, cloud, trimmer, playing, player, addToQueue, onOpenQueue = {
                nowPlayingOpen = true
                queueOpen = true
            }, barHeight, modifier)
            Tab.SONGS -> SongsScreen(songs, library, cloud, playing, player, addToQueue, onOpenLibrary = { tab = Tab.LIBRARY }, barHeight, modifier)
            Tab.CONVERT -> ConverterScreen(converter, onPlay = { library.playFrom(it, player::play) }, barHeight, modifier)
        }
    }

    if (playerShown) {
        PlayerSheet(onClosed = { nowPlayingOpen = false }) { close ->
            NowPlaying(playing, player, isFavourite = playing.songId in favourites, onFavourite = library::toggleFavourite, onQueue = { queueOpen = true }, onClose = close)
        }
        if (queueOpen) {
            BackHandler { queueOpen = false }
            QueueScreen(playing, player, onClose = { queueOpen = false })
        }
    }
}
