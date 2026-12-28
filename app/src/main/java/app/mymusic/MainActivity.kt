package app.mymusic

import android.content.ContentResolver
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.mymusic.cloud.AppIdentity
import app.mymusic.cloud.CloudViewModel
import app.mymusic.converter.ConverterViewModel
import app.mymusic.library.LibraryViewModel
import app.mymusic.player.PlayerViewModel
import app.mymusic.songs.SongsViewModel
import app.mymusic.trimmer.TrimViewModel

class MainActivity : ComponentActivity() {
    private val converter: ConverterViewModel by viewModels()
    private val library: LibraryViewModel by viewModels()
    private val cloud: CloudViewModel by viewModels()
    private val trimmer: TrimViewModel by viewModels()
    private val songs: SongsViewModel by viewModels()
    private val player: PlayerViewModel by viewModels()
    private var sharedLinks by mutableIntStateOf(0)
    private var cloudReturns by mutableIntStateOf(0)
    private var openedSongs by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark icons on white.
        val bars = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) handle(intent)
        setContent { HarmonyTheme { AppScreen(library, cloud, trimmer, player, converter, songs, sharedLinks, cloudReturns, openedSongs) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let {
                converter.onLinkShared(it)
                sharedLinks++
            }
        }
        if (intent.action == Intent.ACTION_VIEW) {
            intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }?.let {
                player.open(it)
                openedSongs++
            }
            intent.data?.takeIf { it.scheme == AppIdentity.SCHEME }?.let {
                cloud.onMicrosoftAnswer(it)
                cloudReturns++
            }
        }
    }
}

/** White, with the phone's own accent colours, whether or not the phone is in dark mode. */
@Composable
private fun HarmonyTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(context) else lightColorScheme()
    MaterialTheme(colorScheme = colors.copy(background = Color.White, surface = Color.White, onBackground = Ink, onSurface = Ink), content = content)
}

private val Ink = Color(0xFF121212)
