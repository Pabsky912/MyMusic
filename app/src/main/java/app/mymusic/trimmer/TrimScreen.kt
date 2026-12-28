package app.mymusic.trimmer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mymusic.R
import app.mymusic.library.SavedSongs
import java.util.Locale
import kotlin.math.abs

@Composable
fun TrimScreen(state: TrimState, viewModel: TrimViewModel, onSaved: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = viewModel::close)
    val wave = state.wave
    val changed = wave != null && state.cut != Cut(0, wave.durationMs)
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel::close) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(stringResource(R.string.trim), Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
            Button(
                onClick = { viewModel.save(onSaved) },
                enabled = changed && !state.saving && SavedSongs.SUPPORTED,
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(stringResource(R.string.save)) }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(state.song.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!SavedSongs.SUPPORTED) Text(stringResource(R.string.trim_needs_android_10), color = MaterialTheme.colorScheme.error)
            if (state.failed) Text(stringResource(R.string.trim_failed), color = MaterialTheme.colorScheme.error)
            if (wave == null) {
                if (!state.failed) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.trim_reading))
                }
                return@Column
            }
            WaveEditor(wave, state, viewModel::setStart, viewModel::setEnd)
            TimeRow(R.string.trim_start, state.cut.startMs, viewModel::setStart)
            TimeRow(R.string.trim_end, state.cut.endMs, viewModel::setEnd)
            Text(stringResource(R.string.trim_length, time(state.cut.endMs - state.cut.startMs)), style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { if (state.playing) viewModel.stop() else viewModel.play() }) {
                    Text(stringResource(if (state.playing) R.string.stop else R.string.play))
                }
                OutlinedButton(onClick = { viewModel.play(state.cut.endMs - 4000) }) { Text(stringResource(R.string.trim_hear_end)) }
            }
            if (Trimmer.canFade(state.song)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilterChip(state.cut.fadeIn, { viewModel.setFades(!state.cut.fadeIn, state.cut.fadeOut) }, { Text(stringResource(R.string.fade_in)) })
                    FilterChip(state.cut.fadeOut, { viewModel.setFades(state.cut.fadeIn, !state.cut.fadeOut) }, { Text(stringResource(R.string.fade_out)) })
                }
            }
            if (state.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.trim_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The song as a sound wave, with a handle at each end of the part that's kept. */
@Composable
private fun WaveEditor(wave: Wave, state: TrimState, onStart: (Long) -> Unit, onEnd: (Long) -> Unit) {
    var width by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val step = with(density) { 4.dp.toPx() }
    val bars = remember(wave, width) { if (width > 0) wave.bars((width / step).toInt().coerceAtLeast(1)) else FloatArray(0) }
    val cut by rememberUpdatedState(state.cut)
    val kept = MaterialTheme.colorScheme.primary
    val removed = MaterialTheme.colorScheme.outlineVariant
    val line = MaterialTheme.colorScheme.error
    val shade = MaterialTheme.colorScheme.primaryContainer
    val label = stringResource(R.string.trim_wave)
    Canvas(
        Modifier.fillMaxWidth().height(160.dp)
            // Otherwise dragging from the screen's edge would go back.
            .systemGestureExclusion()
            .onSizeChanged { width = it.width }
            .semantics { contentDescription = label }
            .pointerInput(wave) {
                var movingStart = true
                var at = 0f
                detectHorizontalDragGestures(
                    onDragStart = { touch ->
                        val startX = cut.startMs * size.width / wave.durationMs.toFloat()
                        val endX = cut.endMs * size.width / wave.durationMs.toFloat()
                        movingStart = nearestIsStart(touch.x, startX, endX)
                        // Keeps the handle under the finger instead of jumping to it.
                        at = if (movingStart) startX else endX
                    },
                ) { change, moved ->
                    change.consume()
                    at += moved
                    val ms = (at / size.width * wave.durationMs).toLong()
                    if (movingStart) onStart(ms) else onEnd(ms)
                }
            },
    ) {
        fun x(ms: Long) = ms * size.width / wave.durationMs.toFloat()
        val from = x(cut.startMs)
        val to = x(cut.endMs)
        drawRect(shade, Offset(from, 0f), Size(to - from, size.height), alpha = 0.5f)
        bars.forEachIndexed { index, level ->
            val left = index * step
            val tall = (level * size.height * 0.9f).coerceAtLeast(2.dp.toPx())
            val inside = left + step / 2 in from..to
            drawRoundRect(if (inside) kept else removed, Offset(left, (size.height - tall) / 2), Size(step * 0.6f, tall), CornerRadius(step))
        }
        for (handle in listOf(from, to)) {
            val thick = 4.dp.toPx()
            val left = (handle - thick / 2).coerceIn(0f, size.width - thick)
            drawRect(kept, Offset(left, 0f), Size(thick, size.height))
            drawCircle(kept, 12.dp.toPx(), Offset(left + thick / 2, size.height / 2))
        }
        if (state.playing) {
            val now = x(state.positionMs)
            drawLine(line, Offset(now, 0f), Offset(now, size.height), 2.dp.toPx())
        }
    }
}

/** Between two handles on top of each other, the side you touch decides. */
internal fun nearestIsStart(touch: Float, start: Float, end: Float): Boolean =
    if (abs(touch - start) == abs(touch - end)) touch < start else abs(touch - start) < abs(touch - end)

/** A time with buttons for small steps, because a finger can't be exact on a long song. */
@Composable
private fun TimeRow(label: Int, ms: Long, onChange: (Long) -> Unit) {
    val name = stringResource(label)
    var typing by remember { mutableStateOf(false) }
    if (typing) TimeDialog(name, ms, onDismiss = { typing = false }) {
        onChange(it)
        typing = false
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        listOf(-1000L to "−1 s", -100L to "−0.1").forEach { (step, text) -> Step(name, text) { onChange(ms + step) } }
        TextButton({ typing = true }, Modifier.semantics { contentDescription = "$name ${time(ms)}" }, contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text(time(ms), style = MaterialTheme.typography.titleMedium, textDecoration = TextDecoration.Underline)
        }
        listOf(100L to "+0.1", 1000L to "+1 s").forEach { (step, text) -> Step(name, text) { onChange(ms + step) } }
    }
}

@Composable
private fun Step(name: String, text: String, onClick: () -> Unit) =
    TextButton(
        onClick,
        Modifier.semantics { contentDescription = "$name $text" },
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) { Text(text, maxLines = 1) }

@Composable
private fun TimeDialog(name: String, ms: Long, onDismiss: () -> Unit, onDone: (Long) -> Unit) {
    var text by remember { mutableStateOf(time(ms)) }
    val typed = parseTime(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            OutlinedTextField(
                text,
                { text = it },
                label = { Text(stringResource(R.string.trim_type_time)) },
                isError = typed == null,
                singleLine = true,
            )
        },
        confirmButton = { TextButton({ typed?.let(onDone) }, enabled = typed != null) { Text(stringResource(R.string.trim_set)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Reads "1:05", "1:05.5" or "65" seconds. Null if it isn't a time. */
internal fun parseTime(text: String): Long? {
    val match = Regex("""(?:(\d{1,3}):([0-5]?\d)|(\d{1,5}))(?:[.,](\d{1,3}))?""").matchEntire(text.trim()) ?: return null
    val (minutes, seconds, onlySeconds, part) = match.destructured
    val whole = if (onlySeconds.isNotEmpty()) onlySeconds.toLong() else minutes.toLong() * 60 + seconds.toLong()
    return whole * 1000 + part.padEnd(3, '0').toLong()
}

internal fun time(ms: Long): String = String.format(Locale.ROOT, "%d:%02d.%d", ms / 60_000, ms / 1000 % 60, ms / 100 % 10)
