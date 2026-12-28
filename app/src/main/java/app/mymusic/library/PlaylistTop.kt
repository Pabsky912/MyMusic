package app.mymusic.library

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.get
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The name in big letters and how much is inside. */
@Composable
fun PlaylistTop(name: String, details: String) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A rounded button in the row under the title. */
@Composable
fun Pill(label: String, icon: Int, on: Boolean = false, onClick: () -> Unit) {
    Surface(onClick, shape = CircleShape, color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)) {
        Row(Modifier.height(40.dp).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

/** The cover's colour behind the top of the page, fading into white. It scrolls away with the cover. */
@Composable
fun CoverGlow(look: FolderLook, covers: List<ImageBitmap>, list: LazyGridState) {
    val first = covers.firstOrNull()
    val fallback = MaterialTheme.colorScheme.primaryContainer
    val color by produceState(fallback, look.background, first) {
        value = (look.background as? Background.Color)?.let { Color(it.argb) } ?: first?.let { withContext(Dispatchers.Default) { mainColor(it) } } ?: fallback
    }
    val behindClock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        Modifier.fillMaxWidth().offset(y = -behindClock).height(260.dp + behindClock)
            .graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat() else -size.height * 2 }
            .background(Brush.verticalGradient(listOf(color.copy(alpha = 0.6f), color.copy(alpha = 0f)))),
    )
}

/** The strongest colour in a cover, or its average if it's all grey. */
internal fun mainColor(cover: ImageBitmap): Color {
    val small = cover.asAndroidBitmap().let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }.scale(12, 12)
    val hsv = FloatArray(3)
    var red = 0f
    var green = 0f
    var blue = 0f
    var total = 0f
    for (x in 0 until 12) for (y in 0 until 12) {
        val pixel = small[x, y]
        android.graphics.Color.colorToHSV(pixel, hsv)
        // Colourful, bright spots count for much more than black, white and grey.
        val weight = 0.02f + hsv[1] * hsv[2]
        red += weight * android.graphics.Color.red(pixel)
        green += weight * android.graphics.Color.green(pixel)
        blue += weight * android.graphics.Color.blue(pixel)
        total += weight * 255
    }
    return Color(red / total, green / total, blue / total)
}

/** Small actions on the left; shuffle and a round play button on the right. */
@Composable
fun PlayRow(playing: Boolean, shuffle: Boolean, onShuffle: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier, /** False if there's nothing to play. */ canPlay: Boolean = true, actions: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { actions() }
        if (canPlay) {
            ShuffleToggle(shuffle, onShuffle)
            PlayButton(playing, onPlay, Modifier.padding(start = 8.dp))
        }
    }
}
