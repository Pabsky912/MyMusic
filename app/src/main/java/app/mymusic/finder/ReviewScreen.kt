package app.mymusic.finder

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mymusic.R

/** Shows what was found on YouTube, so wrong songs can be changed or left out before downloading. */
@Composable
fun ReviewScreen(state: FinderState, finder: SongFinder, canDownload: Boolean, onDownload: () -> Unit, modifier: Modifier = Modifier) {
    var onlyDoubtful by rememberSaveable { mutableStateOf(false) }
    var changing by remember { mutableStateOf<Int?>(null) }
    var askLeave by remember { mutableStateOf(false) }
    val rows = state.found.withIndex().toList()
    val doubtful = rows.count { !it.value.sure }
    val chosen = rows.count { it.value.wanted }
    BackHandler { askLeave = true }

    Column(modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { askLeave = true }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(stringResource(R.string.review_title), Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
            Button(onClick = onDownload, enabled = canDownload && chosen > 0, modifier = Modifier.padding(end = 8.dp)) {
                Text(stringResource(R.string.review_download, chosen))
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        state.name,
                        finder::rename,
                        Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.folder_name)) },
                        singleLine = true,
                    )
                    if (state.sent > 0) Text(pluralStringResource(R.plurals.finder_sent, state.sent, state.sent), color = MaterialTheme.colorScheme.primary)
                    if (!canDownload) Text(stringResource(R.string.review_wait), color = MaterialTheme.colorScheme.error)
                    if (state.mayBeCut) {
                        Text(stringResource(R.string.spotify_cut, state.total), color = MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(R.string.review_hint), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!onlyDoubtful, { onlyDoubtful = false }, { Text(stringResource(R.string.review_all, rows.size)) })
                        FilterChip(onlyDoubtful, { onlyDoubtful = true }, { Text(stringResource(R.string.review_doubtful, doubtful)) })
                    }
                }
            }
            items(rows.filter { !onlyDoubtful || !it.value.sure }, key = { it.index }) { (index, found) ->
                FoundRow(found, onWanted = { finder.setWanted(index, it) }, onChange = { changing = index })
                HorizontalDivider()
            }
        }
    }

    changing?.let { index ->
        state.found.getOrNull(index)?.let { found ->
            ChoiceDialog(found, onPick = {
                finder.pick(index, it)
                changing = null
            }, onClose = { changing = null })
        }
    }
    if (askLeave) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            text = { Text(stringResource(R.string.review_leave)) },
            confirmButton = { TextButton(onClick = finder::clear) { Text(stringResource(R.string.discard)) } },
            dismissButton = { TextButton(onClick = { askLeave = false }) { Text(stringResource(R.string.review_stay)) } },
        )
    }
}

@Composable
private fun FoundRow(found: Found, onWanted: (Boolean) -> Unit, onChange: () -> Unit) {
    val video = found.video
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            found.wanted,
            onWanted,
            Modifier.semantics { contentDescription = found.track.title },
            enabled = video != null,
        )
        Column(Modifier.weight(1f)) {
            Text(found.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            if (found.track.artist.isNotEmpty()) {
                Text(found.track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
            if (video != null) {
                Text(
                    "YouTube: ${describe(video)}",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!found.sure) {
                Text(
                    stringResource(if (video == null) R.string.review_nothing else R.string.review_check),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (video != null) TextButton(onClick = onChange) { Text(stringResource(R.string.review_change)) }
    }
}

@Composable
private fun ChoiceDialog(found: Found, onPick: (Int) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(found.track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            LazyColumn {
                items(found.choices.withIndex().toList(), key = { it.value.id }) { (index, video) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).clickable { onPick(index) }.padding(vertical = 12.dp)) {
                            Text(
                                describe(video),
                                color = if (index == found.picked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        // Opens YouTube itself, so you can listen before choosing.
                        TextButton(onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(video.link)))
                            } catch (_: ActivityNotFoundException) {
                                // No browser or YouTube app.
                            }
                        }) { Text(stringResource(R.string.review_listen)) }
                    }
                }
            }
        },
    )
}

private fun describe(video: Candidate): String =
    listOfNotNull(video.title, video.channel.ifEmpty { null }, video.seconds?.let { DateUtils.formatElapsedTime(it.toLong()) }).joinToString(" · ")
