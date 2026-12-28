package app.mymusic.player

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.mymusic.R
import app.mymusic.library.FavouriteButton
import app.mymusic.library.Song
import app.mymusic.library.decodeSmall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The strip above the tabs. Tap it to open [NowPlaying]. */
@Composable
fun MiniPlayer(state: PlayerState, onOpen: () -> Unit, onShuffle: () -> Unit, onPlayPause: () -> Unit, onNext: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(state.cover, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                state.artist?.let {
                    Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
            ShuffleToggle(state, onShuffle)
            IconButton(onClick = onPlayPause) { PlayPauseIcon(state.playing) }
            IconButton(onClick = onNext) { Icon(painterResource(R.drawable.ic_next), stringResource(R.string.next)) }
        }
    }
}

@Composable
fun NowPlaying(state: PlayerState, viewModel: PlayerViewModel, isFavourite: Boolean, onFavourite: (Song) -> Unit, onQueue: () -> Unit, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                Row {
                    IconButton(onClick = onQueue) { Icon(painterResource(R.drawable.ic_queue), stringResource(R.string.queue)) }
                    state.song?.let { FavouriteButton(it, isFavourite, onFavourite) }
                }
            }
            // The cover takes the space that's left, so the buttons always fit on small screens.
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Cover(state.cover, Modifier.widthIn(max = 360.dp).aspectRatio(1f))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    state.title,
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                state.artist?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SeekBar(state, viewModel)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShuffleToggle(state, viewModel::toggleShuffle)
                IconButton(onClick = viewModel::previous) {
                    Icon(painterResource(R.drawable.ic_previous), stringResource(R.string.previous), Modifier.size(36.dp))
                }
                FilledIconButton(onClick = viewModel::playPause, modifier = Modifier.size(72.dp)) {
                    PlayPauseIcon(state.playing, Modifier.size(40.dp))
                }
                IconButton(onClick = viewModel::next) {
                    Icon(painterResource(R.drawable.ic_next), stringResource(R.string.next), Modifier.size(36.dp))
                }
                IconButton(onClick = viewModel::cycleRepeat) {
                    when (state.repeat) {
                        Player.REPEAT_MODE_ONE -> ModeIcon(R.drawable.ic_repeat_one, R.string.repeat_one, true)
                        Player.REPEAT_MODE_ALL -> ModeIcon(R.drawable.ic_repeat, R.string.repeat_all, true)
                        else -> ModeIcon(R.drawable.ic_repeat, R.string.repeat_off, false)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShuffleToggle(state: PlayerState, onClick: () -> Unit) {
    IconButton(onClick) { ModeIcon(R.drawable.ic_shuffle, if (state.shuffle) R.string.shuffle_on else R.string.shuffle_off, state.shuffle) }
}

@Composable
private fun SeekBar(state: PlayerState, viewModel: PlayerViewModel) {
    var position by remember { mutableLongStateOf(viewModel.positionMs) }
    var dragging by remember { mutableStateOf(false) }
    var dragged by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.songId, state.playing) {
        do {
            position = viewModel.positionMs
            delay(500)
        } while (state.playing)
    }
    val length = state.durationMs.coerceAtLeast(1).toFloat()
    val shown = if (dragging) dragged else position.toFloat().coerceIn(0f, length)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = shown,
            onValueChange = {
                dragging = true
                dragged = it
            },
            onValueChangeFinished = {
                viewModel.seekTo(dragged.toLong())
                position = dragged.toLong()
                dragging = false
            },
            valueRange = 0f..length,
            enabled = state.durationMs > 0,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(time(shown.toLong()), style = MaterialTheme.typography.bodySmall)
            Text(time(state.durationMs), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun time(ms: Long) = DateUtils.formatElapsedTime(ms / 1000)

@Composable
private fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) = Icon(
    painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
    stringResource(if (playing) R.string.pause else R.string.play),
    modifier,
)

@Composable
private fun ModeIcon(icon: Int, label: Int, on: Boolean) = Icon(
    painterResource(icon),
    stringResource(label),
    tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun Cover(data: ByteArray?, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, data) {
        value = withContext(Dispatchers.Default) { data?.let { decodeSmall(it, 800)?.asImageBitmap() } }
    }
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val cover = image
        if (cover != null) {
            Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(painterResource(R.drawable.ic_music), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
