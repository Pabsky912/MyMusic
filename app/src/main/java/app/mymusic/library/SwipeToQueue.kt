package app.mymusic.library

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.mymusic.R
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Highlighter yellow. */
val QueueYellow = Color(0xFFFFF200)

/** Slide a song to the right to add it to the queue. It springs back, because it stays in its list. */
@Composable
fun SwipeToQueue(onQueue: () -> Unit, content: @Composable () -> Unit) {
    val queue by rememberUpdatedState(onQueue)
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    Box(Modifier.fillMaxWidth()) {
        if (shift.value > 0) {
            Box(Modifier.matchParentSize().background(QueueYellow), contentAlignment = Alignment.CenterStart) {
                Icon(painterResource(R.drawable.ic_queue), null, Modifier.padding(start = 20.dp).size(28.dp), tint = Color.Black)
            }
        }
        Box(
            Modifier
                .offset { IntOffset(shift.value.roundToInt(), 0) }
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(Unit) {
                    val enough = 72.dp.toPx()
                    val most = 112.dp.toPx()
                    fun springBack() = scope.launch { shift.animateTo(0f) }
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (shift.value >= enough) queue()
                            springBack()
                        },
                        onDragCancel = { springBack() },
                    ) { change, by ->
                        change.consume()
                        val before = shift.value
                        val after = (before + by).coerceIn(0f, most)
                        if (before < enough && after >= enough) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        scope.launch { shift.snapTo(after) }
                    }
                },
        ) { content() }
    }
}
