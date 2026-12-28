package app.mymusic.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Slides up over the playlist. Swiping down lowers it again and shows the playlist as it was. */
@Composable
fun PlayerSheet(onClosed: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        val down = remember { Animatable(height) }
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) { down.animateTo(0f) }
        fun close() {
            scope.launch {
                down.animateTo(height)
                onClosed()
            }
        }
        BackHandler { close() }
        Box(
            Modifier.fillMaxSize()
                .offset { IntOffset(0, down.value.roundToInt()) }
                .pointerInput(height) {
                    val fast = 800.dp.toPx()
                    val speed = VelocityTracker()
                    fun settle(quick: Boolean) {
                        if (quick || down.value > height / 4) close() else scope.launch { down.animateTo(0f) }
                    }
                    detectVerticalDragGestures(
                        onDragStart = { speed.resetTracking() },
                        onDragEnd = { settle(speed.calculateVelocity().y > fast) },
                        onDragCancel = { settle(false) },
                    ) { change, by ->
                        change.consume()
                        val now = (down.value + by).coerceAtLeast(0f)
                        // The sheet moves with the finger, so the finger's place on it hardly changes.
                        speed.addPosition(change.uptimeMillis, change.position.copy(y = change.position.y + down.value))
                        scope.launch { down.snapTo(now) }
                    }
                },
        ) { content(::close) }
    }
}
