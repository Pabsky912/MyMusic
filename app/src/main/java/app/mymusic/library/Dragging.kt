package app.mymusic.library

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mymusic.R

/** Follows one row under a finger. Works with keys, because places change while dragging. */
class Dragging(private val list: LazyListState, private val move: (from: Any, to: Any) -> Unit, private val placeOf: (Any) -> Int) {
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

    /** Keeps the list moving while a row is held near the top or bottom. */
    @Composable
    fun ScrollAtEdges() {
        val edge = with(LocalDensity.current) { 72.dp.toPx() }
        LaunchedEffect(key) {
            while (key != null) {
                withFrameNanos { }
                val pull = pull(edge)
                if (pull != 0f && list.scrollBy(pull * edge / 6) != 0f) swap()
            }
        }
    }
}

/** The part of a row that drags it. */
@Composable
fun DragHandle(key: Any, dragging: Dragging, onDone: () -> Unit = {}) {
    val done by rememberUpdatedState(onDone)
    Box(
        Modifier.size(56.dp).pointerInput(key, dragging) {
            detectDragGestures(onDragStart = { dragging.start(key) }, onDragEnd = {
                dragging.stop()
                done()
            }, onDragCancel = {
                dragging.stop()
                done()
            }) { change, by ->
                change.consume()
                dragging.drag(by.y)
            }
        },
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(R.drawable.ic_drag), stringResource(R.string.drag_to_move), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}
