package app.mymusic.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mymusic.R

/** Asks before anything is deleted, and says afterwards if something couldn't be. */
@Composable
fun DeleteDialog(state: Deleting, viewModel: LibraryViewModel, onDeleted: (Set<String>) -> Unit) {
    val android = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.finishDelete(allowed = it.resultCode == android.app.Activity.RESULT_OK, onDeleted)
    }
    LaunchedEffect(state.question) {
        state.question?.let {
            viewModel.askedAndroid()
            android.launch(IntentSenderRequest.Builder(it).build())
        }
    }
    val plan = state.plan
    val text = when {
        state.left > 0 -> pluralStringResource(R.plurals.delete_left, state.left, state.left)
        state.folderStays -> stringResource(R.string.delete_folder_stays)
        state.kind == Deleting.Kind.LIBRARY -> stringResource(R.string.delete_library_question)
        state.kind == Deleting.Kind.CLOUD_ALBUM -> stringResource(R.string.cloud_remove_question)
        plan == null -> stringResource(R.string.delete_checking)
        state.kind == Deleting.Kind.SONG -> stringResource(R.string.delete_song_question, state.name, state.place)
        plan.songs.isEmpty() -> stringResource(R.string.delete_empty_question, state.name)
        else -> pluralStringResource(R.plurals.delete_folder_question, plan.songs.size, state.name, plan.songs.size)
    }
    val done = state.left > 0 || state.folderStays
    AlertDialog(
        onDismissRequest = { if (!state.running) viewModel.stopDeleting() },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text)
                if (!done && state.alsoIn.isNotEmpty()) Text(stringResource(R.string.delete_also_in, state.alsoIn.joinToString(", ")))
                if (!done && plan != null && plan.hidden > 0) Text(pluralStringResource(R.plurals.delete_hidden, plan.hidden, plan.hidden))
                if (state.running || (plan == null && state.onPhone)) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (done) TextButton(onClick = viewModel::stopDeleting) { Text(stringResource(R.string.ok)) }
            else TextButton(onClick = { viewModel.delete(onDeleted) }, enabled = !state.running && (plan != null || !state.onPhone)) {
                val label = when (state.kind) {
                    Deleting.Kind.LIBRARY -> R.string.delete_library
                    Deleting.Kind.CLOUD_ALBUM -> R.string.cloud_remove
                    else -> R.string.delete_from_phone
                }
                Text(stringResource(label), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = if (done) null else ({
            TextButton(onClick = viewModel::stopDeleting, enabled = !state.running) { Text(stringResource(R.string.cancel)) }
        }),
    )
}
