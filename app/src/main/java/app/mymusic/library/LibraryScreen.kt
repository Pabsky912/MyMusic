package app.mymusic.library

import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.R

/** Opens the picker at the phone's Music folder where Android allows it. */
private val musicFolder: Uri = DocumentsContract.buildDocumentUri(MusicLibrary.PHONE_STORAGE, "primary:Music")

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    playingId: String?,
    onPlay: (songs: List<Song>, start: Int) -> Unit,
    onShuffle: (List<Song>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var noPicker by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(viewModel::choose) }
    val choose = {
        try {
            picker.launch(musicFolder)
        } catch (_: ActivityNotFoundException) {
            noPicker = true
        }
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    BackHandler(enabled = state.path.size > 1, onBack = viewModel::back)

    Column(modifier.fillMaxSize()) {
        Header(state, onBack = viewModel::back, onChoose = choose)
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val contents = state.contents
        when {
            noPicker -> Message(R.string.error_no_folder_picker)
            state.failed -> Message(R.string.error_folder, R.string.choose_folder, choose)
            contents == null -> Unit
            contents.folders.isEmpty() && contents.songs.isEmpty() ->
                if (state.hasChosenFolder) Message(R.string.folder_empty)
                else Message(R.string.library_welcome, R.string.choose_folder, choose)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { viewModel.collect { onPlay(it, 0) } }) { Text(stringResource(R.string.play_all)) }
                        OutlinedButton(onClick = { viewModel.collect(onShuffle) }) { Text(stringResource(R.string.shuffle)) }
                    }
                }
                items(contents.folders, key = { it.id }) { folder ->
                    Line(R.drawable.ic_folder, folder.name, highlighted = false) { viewModel.open(folder) }
                }
                itemsIndexed(contents.songs, key = { _, song -> song.uri.toString() }) { index, song ->
                    Line(R.drawable.ic_music, song.title, highlighted = song.uri.toString() == playingId) {
                        onPlay(contents.songs, index)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(state: LibraryState, onBack: () -> Unit, onChoose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val inside = state.path.size > 1
        if (inside) {
            IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
        }
        Text(
            if (inside) state.path.last().name else stringResource(R.string.library),
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        // With nothing to show, the message below has this button instead.
        if (!inside && (state.hasChosenFolder || state.contents?.folders?.isNotEmpty() == true)) {
            TextButton(onClick = onChoose) {
                Text(stringResource(if (state.hasChosenFolder) R.string.change_folder else R.string.choose_folder))
            }
        }
    }
}

@Composable
private fun Line(icon: Int, text: String, highlighted: Boolean, onClick: () -> Unit) {
    val color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = if (highlighted) color else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Message(text: Int, action: Int? = null, onAction: () -> Unit = {}) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
        if (action != null) Button(onClick = onAction) { Text(stringResource(action)) }
    }
}
