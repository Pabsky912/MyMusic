package app.mymusic

import android.content.ContentResolver
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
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
        enableEdgeToEdge()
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

/** White, or nearly black in dark mode, with the phone's own accent colours. */
@Composable
private fun HarmonyTheme(content: @Composable () -> Unit) {
    val dark = isDark()
    val activity = LocalActivity.current as? ComponentActivity
    // Dark clock and battery icons on white, and the other way round.
    LaunchedEffect(dark) {
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
        activity?.enableEdgeToEdge(bars, bars)
    }
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    val paper = if (dark) Ink else Color.White
    val ink = if (dark) Color.White else Ink
    MaterialTheme(colorScheme = colors.copy(background = paper, surface = paper, onBackground = ink, onSurface = ink), content = content)
}

private val Ink = Color(0xFF121212)
