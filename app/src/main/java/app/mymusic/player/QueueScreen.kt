package app.mymusic.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.R
import app.mymusic.library.DragHandle
import app.mymusic.library.Dragging
import app.mymusic.library.QueueYellow
import androidx.compose.ui.graphics.Color

/** What plays next. Drag songs to change the order, or take them out. */
@Composable
fun QueueScreen(playing: PlayerState, viewModel: PlayerViewModel, onClose: () -> Unit) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    var next by remember { mutableStateOf(queue.next) }
    val list = rememberLazyListState()
    fun placeOf(key: Any) = next.indexOfFirst { it.key == key }
    val dragging = remember {
        Dragging(list, { from, to ->
            val start = placeOf(from)
            val end = placeOf(to)
            if (start >= 0 && end >= 0) next = next.toMutableList().apply { add(end, removeAt(start)) }
        }, ::placeOf)
    }
    // Waits for the finger to lift, so a song ending doesn't upset the list under it.
    LaunchedEffect(queue, dragging.key) { if (dragging.key == null) next = queue.next }
    dragging.ScrollAtEdges()
    fun drop(key: String) {
        val place = placeOf(key)
        if (place >= 0) viewModel.moveAfter(key, next.getOrNull(place - 1)?.key)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                Text(stringResource(R.string.queue), Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
                if (next.any { it.added }) TextButton(onClick = viewModel::clearAdded) { Text(stringResource(R.string.queue_clear)) }
            }
            Text(stringResource(R.string.queue_now), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(playing.title, Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            HorizontalDivider()
            Text(
                stringResource(if (next.isEmpty()) R.string.queue_empty else R.string.queue_next),
                Modifier.padding(16.dp, 12.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val up = stringResource(R.string.move_up)
            val down = stringResource(R.string.move_down)
            LazyColumn(Modifier.fillMaxSize(), list) {
                items(next, key = { it.key }) { item ->
                    val held = dragging.key == item.key
                    Row(
                        Modifier.fillMaxWidth()
                            .zIndex(if (held) 1f else 0f)
                            .graphicsLayer { translationY = dragging.shift(item.key) }
                            .background(if (held) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                            .heightIn(min = 56.dp)
                            .clickable { viewModel.jumpTo(item.key) }
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction(up) {
                                        val place = placeOf(item.key)
                                        if (place > 0) viewModel.moveAfter(item.key, next.getOrNull(place - 2)?.key)
                                        true
                                    },
                                    CustomAccessibilityAction(down) {
                                        next.getOrNull(placeOf(item.key) + 1)?.let { viewModel.moveAfter(item.key, it.key) }
                                        true
                                    },
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(item.song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (item.added) Text(stringResource(R.string.queue_added), Modifier.background(QueueYellow).padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = Color.Black)
                        }
                        IconButton(onClick = { viewModel.removeFromQueue(item.key) }) {
                            Icon(painterResource(R.drawable.ic_close), "${stringResource(R.string.queue_remove)}: ${item.song.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DragHandle(item.key, dragging) { drop(item.key) }
                    }
                }
            }
        }
    }
}
