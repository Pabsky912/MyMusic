package app.mymusic.converter

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.R
import app.mymusic.library.SavedSongs
import app.mymusic.library.Song
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ConverterScreen(viewModel: ConverterViewModel, onPlay: (Song) -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Android's own save screen: it lists phone folders and any cloud apps that support it,
    // so MyMusic needs no storage permission and no access to your drives.
    val mimeType = AudioFormat.entries.firstOrNull { it.extension == state.song?.extension }?.mimeType ?: "audio/*"
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri ->
        uri?.let(viewModel::save)
    }
    Column(
        modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(stringResource(R.string.converter_title), style = MaterialTheme.typography.headlineMedium)

        val song = state.song
        when {
            state.busy -> Working(state, viewModel::cancel)
            song != null -> Ready(song, onSaveToLibrary = { if (SavedSongs.SUPPORTED) viewModel.saveToLibrary() }, onSave = {
                try {
                    picker.launch(song.name)
                } catch (_: ActivityNotFoundException) {
                    viewModel.onNoSaveScreen()
                }
            }, onDiscard = viewModel::discard)
            else -> LinkForm(state, viewModel::onLinkChanged, viewModel::onFormatChanged, viewModel::convert)
        }

        state.savedName?.let {
            Text(stringResource(R.string.saved, it), color = MaterialTheme.colorScheme.primary)
            state.savedSong?.let { song -> OutlinedButton(onClick = { onPlay(song) }) { Text(stringResource(R.string.play_now)) } }
        }
        state.problem?.let { ProblemMessage(it, state.problemDetail) }

        Text(
            stringResource(R.string.privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LinkForm(
    state: ConverterState,
    onLinkChanged: (String) -> Unit,
    onFormatChanged: (AudioFormat) -> Unit,
    onConvert: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    OutlinedTextField(
        value = state.link,
        onValueChange = onLinkChanged,
        label = { Text(stringResource(R.string.link_label)) },
        singleLine = true,
        // The clipboard is only read when you tap Paste.
        trailingIcon = {
            TextButton(onClick = {
                scope.launch {
                    clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.coerceToText(context)?.let { onLinkChanged(it.toString()) }
                }
            }) { Text(stringResource(R.string.paste)) }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onConvert() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilterChip(
            selected = state.format == AudioFormat.MP3,
            onClick = { onFormatChanged(AudioFormat.MP3) },
            label = { Text(stringResource(R.string.format_mp3)) },
        )
        FilterChip(
            selected = state.format == AudioFormat.M4A,
            onClick = { onFormatChanged(AudioFormat.M4A) },
            label = { Text(stringResource(R.string.format_m4a)) },
        )
    }
    Button(onClick = onConvert, enabled = state.link.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.convert))
    }
}

@Composable
private fun Working(state: ConverterState, onCancel: () -> Unit) {
    val label = when (state.step) {
        Step.UPDATING -> R.string.step_updating
        Step.DOWNLOADING -> R.string.step_downloading
        Step.CONVERTING -> R.string.step_converting
        Step.SAVING -> R.string.step_saving
        else -> R.string.step_preparing
    }
    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    val progress = state.progress
    if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    Text(stringResource(R.string.keep_open), style = MaterialTheme.typography.bodyMedium)
    if (state.step != Step.SAVING) {
        OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun Ready(song: File, onSaveToLibrary: () -> Unit, onSave: () -> Unit, onDiscard: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(song.nameWithoutExtension, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.save_hint), style = MaterialTheme.typography.bodyMedium)
            if (SavedSongs.SUPPORTED) {
                Button(onClick = onSaveToLibrary, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save_to_library)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onSave) { Text(stringResource(R.string.save_to)) }
                TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) }
            }
        }
    }
}

@Composable
private fun ProblemMessage(problem: Problem, detail: String?) {
    val message = when (problem) {
        Problem.BAD_LINK -> R.string.error_bad_link
        Problem.NETWORK -> R.string.error_network
        Problem.BOT_CHECK -> R.string.error_bot_check
        Problem.UNAVAILABLE -> R.string.error_unavailable
        Problem.NO_SAVE_SCREEN -> R.string.error_no_save_screen
        Problem.SAVE -> R.string.error_save
        Problem.UNKNOWN -> R.string.error_unknown
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(message), color = MaterialTheme.colorScheme.error)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}
