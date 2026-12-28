package app.mymusic.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.mymusic.R

/** Follows one row under a finger. Works with keys, because places change while dragging. */
private class Dragging(private val list: LazyListState, private val move: (from: Any, to: Any) -> Unit, private val placeOf: (Any) -> Int) {
    var key by mutableStateOf<Any?>(null)
        private set

    /** Where the row's top is on screen. */
    private var top by mutableFloatStateOf(0f)

    private fun row(key: Any?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    fun start(key: Any) {
        top = (row(key) ?: return).offset.toFloat()
        this.key = key
    }

    fun drag(by: Float) {
        top += by
        swap()
    }

    fun stop() {
        key = null
    }

    /** How far the row is from its place in the list. */
    fun shift(key: Any): Float = if (key == this.key) row(key)?.let { top - it.offset } ?: 0f else 0f

    /** Near the top or bottom, how fast the list should move, from -1 to 1. */
    fun pull(edge: Float): Float {
        val size = (row(key) ?: return 0f).size
        val view = list.layoutInfo
        return when {
            top < view.viewportStartOffset + edge -> (top - view.viewportStartOffset - edge) / edge
            top + size > view.viewportEndOffset - edge -> (top + size - view.viewportEndOffset + edge) / edge
            else -> 0f
        }.coerceIn(-1f, 1f)
    }

    fun swap() {
        val key = key ?: return
        val row = row(key) ?: return
        // The last move hasn't been drawn yet, so positions on screen are still the old ones.
        if (row.index != placeOf(key)) return
        val middle = top + row.size / 2f
        val over = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != key && middle >= it.offset && middle < it.offset + it.size } ?: return
        // Otherwise the list would scroll along with its first row.
        if (minOf(row.index, over.index) <= list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        move(key, over.key)
    }
}

/** Drags songs into a new order. */
@Composable
fun ReorderScreen(reordering: Reordering, onSave: (List<Song>) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var songs by remember(reordering) { mutableStateOf(reordering.songs) }
    val list = rememberLazyListState()
    fun placeOf(key: Any) = songs.indexOfFirst { it.uri.toString() == key }
    fun move(from: Int, to: Int) {
        if (from in songs.indices && to in songs.indices) songs = songs.toMutableList().apply { add(to, removeAt(from)) }
    }
    val dragging = remember(reordering) { Dragging(list, { from, to -> move(placeOf(from), placeOf(to)) }, ::placeOf) }
    val edge = with(LocalDensity.current) { 72.dp.toPx() }
    BackHandler(onBack = onClose)

    LaunchedEffect(dragging.key) {
        while (dragging.key != null) {
            withFrameNanos { }
            val pull = dragging.pull(edge)
            if (pull != 0f && list.scrollBy(pull * edge / 6) != 0f) dragging.swap()
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cancel)) }
            Text(stringResource(R.string.change_order), Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { songs = songs.sortedWith(compareBy(NaturalOrder) { it.fileName }) }) { Text(stringResource(R.string.order_by_name)) }
            Button(onClick = { onSave(songs) }, Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.save)) }
        }
        Text(stringResource(R.string.change_order_hint), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        val up = stringResource(R.string.move_up)
        val down = stringResource(R.string.move_down)
        LazyColumn(Modifier.fillMaxSize(), list) {
            items(songs, key = { it.uri.toString() }) { song ->
                val key = song.uri.toString()
                val held = dragging.key == key
                Row(
                    Modifier.fillMaxWidth()
                        .zIndex(if (held) 1f else 0f)
                        .graphicsLayer { translationY = dragging.shift(key) }
                        .background(if (held) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)
                        .height(56.dp)
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(up) { placeOf(key).let { move(it, it - 1) }.let { true } },
                                CustomAccessibilityAction(down) { placeOf(key).let { move(it, it + 1) }.let { true } },
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(song.title, Modifier.weight(1f).padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(
                        Modifier.size(56.dp).pointerInput(key, dragging) {
                            detectDragGestures(onDragStart = { dragging.start(key) }, onDragEnd = dragging::stop, onDragCancel = dragging::stop) { change, by ->
                                change.consume()
                                dragging.drag(by.y)
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(painterResource(R.drawable.ic_drag), stringResource(R.string.drag_to_move), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}
