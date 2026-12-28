package app.mymusic.converter

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.R
import app.mymusic.isDark
import app.mymusic.finder.FinderState
import app.mymusic.finder.ReviewScreen
import app.mymusic.library.SavedSongs
import app.mymusic.library.ShowInFiles
import app.mymusic.library.Song
import app.mymusic.songs.Copy
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun ConverterScreen(viewModel: ConverterViewModel, onPlay: (Song) -> Unit, /** How much of the bottom is behind the bar. */ barHeight: Dp, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Android's own save screen: it lists phone folders and any cloud apps that support it,
    // so Harmony needs no storage permission and no access to your drives.
    val mimeType = AudioFormat.entries.firstOrNull { it.extension == state.song?.extension }?.mimeType ?: "audio/*"
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { uri ->
        uri?.let(viewModel::save)
    }
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The download runs either way; the answer only decides whether its progress shows as a notification.
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val askForNotifications = { if (Build.VERSION.SDK_INT >= 33) askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
    val showProgress = {
        DownloadService.start(context)
        askForNotifications()
    }
    fun convert(anyway: Boolean) {
        viewModel.convert(anyway)
        if (viewModel.state.value.busy) showProgress()
    }
    val convertPlaylist = { if (viewModel.convertPlaylist()) showProgress() }
    val finder by viewModel.finder.state.collectAsStateWithLifecycle()
    if (finder.found.isNotEmpty() && !finder.running) {
        ReviewScreen(finder, viewModel.finder, canDownload = !playlist.running, onDownload = {
            viewModel.downloadFound()
            showProgress()
        }, modifier.padding(bottom = barHeight))
        return
    }
    Column(
        modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp).padding(bottom = barHeight),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(stringResource(R.string.converter_title), style = MaterialTheme.typography.headlineMedium)

        if (playlist.running || playlist.finished || playlist.problem != null) {
            PlaylistCard(playlist, viewModel::cancelPlaylist, viewModel::dismissPlaylist, onDownloadAlike = {
                viewModel.downloadAlike()
                showProgress()
            })
        }

        val song = state.song
        when {
            state.busy -> Working(state, viewModel::cancel)
            song != null -> Ready(song, state.alike, onSaveToLibrary = { if (SavedSongs.SUPPORTED) viewModel.saveToLibrary() }, onSave = {
                try {
                    picker.launch(song.name)
                } catch (_: ActivityNotFoundException) {
                    viewModel.onNoSaveScreen()
                }
            }, onDiscard = viewModel::discard)
            else -> LinkForm(state, viewModel::onLinkChanged, viewModel::onFormatChanged, { convert(false) }, convertPlaylist.takeUnless { playlist.running })
        }

        state.owned?.let { song ->
            Text(stringResource(R.string.owned, song.title))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { onPlay(song) }) { Text(stringResource(R.string.play_now)) }
                OutlinedButton(onClick = { convert(true) }) { Text(stringResource(R.string.convert_anyway)) }
            }
        }
        state.savedName?.let {
            Text(stringResource(R.string.saved, it), color = MaterialTheme.colorScheme.primary)
            if (state.savedSong != null) ShowInFiles(SavedSongs.PLACE)
            state.savedSong?.let { song -> OutlinedButton(onClick = { onPlay(song) }) { Text(stringResource(R.string.play_now)) } }
        }
        state.problem?.let { ProblemMessage(it, state.problemDetail) }

        HorizontalDivider()
        SpotifySection(viewModel, finder, onStarted = showProgress, onListOpened = askForNotifications)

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
    onConvertPlaylist: (() -> Unit)?,
) {
    val hasPlaylist = YouTubeLink.parsePlaylist(state.link) != null
    val onlyPlaylist = hasPlaylist && YouTubeLink.parse(state.link) == null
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
        keyboardActions = KeyboardActions(onGo = { if (!onlyPlaylist) onConvert() else onConvertPlaylist?.invoke() }),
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
    if (!onlyPlaylist) {
        Button(onClick = onConvert, enabled = state.link.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (hasPlaylist) R.string.convert_song else R.string.convert))
        }
    }
    if (hasPlaylist) {
        Button(onClick = { onConvertPlaylist?.invoke() }, enabled = onConvertPlaylist != null, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.convert_playlist))
        }
    }
}

@Composable
private fun SpotifySection(viewModel: ConverterViewModel, state: FinderState, onStarted: () -> Unit, onListOpened: () -> Unit) {
    val text by viewModel.spotifyText.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            viewModel.openList(it)
            onListOpened()
        }
    }
    val automatic by viewModel.automatic.collectAsStateWithLifecycle()

    Text(stringResource(R.string.spotify_title), style = MaterialTheme.typography.headlineSmall)
    SpotifyWarning()
    if (state.running) {
        if (state.total == 0) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.spotify_reading))
        } else {
            LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.spotify_searching, state.done, state.total))
        }
        Text(stringResource(R.string.keep_open), style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = viewModel.finder::cancel) { Text(stringResource(R.string.cancel)) }
        return
    }
    if (state.sent > 0) Text(pluralStringResource(R.plurals.finder_sent, state.sent, state.sent), color = MaterialTheme.colorScheme.primary)
    if (state.sent > 0 && state.mayBeCut) Text(stringResource(R.string.spotify_cut, state.total), color = MaterialTheme.colorScheme.error)
    OutlinedTextField(
        value = text,
        onValueChange = viewModel::onSpotifyChanged,
        label = { Text(stringResource(R.string.spotify_label)) },
        maxLines = 5,
        trailingIcon = {
            TextButton(onClick = {
                scope.launch {
                    clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.coerceToText(context)?.let { viewModel.onSpotifyChanged(it.toString()) }
                }
            }) { Text(stringResource(R.string.paste)) }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        Modifier.fillMaxWidth().toggleable(automatic, role = Role.Switch, onValueChange = viewModel::setAutomatic),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.automatic), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.automatic_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(automatic, onCheckedChange = null)
    }
    Button(onClick = {
        viewModel.findSongs()
        onStarted()
    }, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.spotify_find))
    }
    OutlinedButton(onClick = {
        try {
            opener.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream"))
        } catch (_: ActivityNotFoundException) {
            viewModel.onNoSaveScreen()
        }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.spotify_open)) }
    state.problem?.let { ProblemMessage(it, state.problemDetail) }
}

/** One blue line that opens to the full warning. */
@Composable
private fun SpotifyWarning() {
    var open by rememberSaveable { mutableStateOf(false) }
    // The theme takes its colours from your wallpaper, so it may have no blue.
    val blue = if (isDark()) Color(0xFF90CAF9) else Color(0xFF1565C0)
    Column(
        Modifier.fillMaxWidth()
            .toggleable(open, role = Role.Switch) { open = it }
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.spotify_warning_short), Modifier.weight(1f), color = blue, style = MaterialTheme.typography.titleSmall)
            Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(if (open) 180f else 0f), tint = blue)
        }
        AnimatedVisibility(open) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.spotify_warning), color = blue, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.spotify_help), color = blue, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private const val NAMES_SHOWN = 8

@Composable
fun PlaylistCard(state: PlaylistState, onCancel: () -> Unit, onDismiss: () -> Unit, onDownloadAlike: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.title.ifEmpty { stringResource(R.string.playlist) }, style = MaterialTheme.typography.titleMedium)
            if (state.running) {
                if (state.total == 0) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.playlist_reading))
                } else {
                    LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.playlist_progress, state.done, state.total))
                }
                Text(stringResource(R.string.playlist_background), style = MaterialTheme.typography.bodySmall)
            } else if (state.total > 0) {
                Text(stringResource(R.string.playlist_saved, state.saved + state.skipped, state.total))
                if (state.saved + state.skipped > 0) ShowInFiles(SavedSongs.PLACE)
            }
            if (state.alike.isNotEmpty()) {
                val names = state.alike.take(NAMES_SHOWN).joinToString("\n") { it.facts.name }
                val more = state.alike.size - NAMES_SHOWN
                Text(
                    stringResource(R.string.playlist_alike, if (more > 0) names + "\n" + stringResource(R.string.and_more, more) else names),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!state.running) TextButton(onClick = onDownloadAlike) { Text(stringResource(R.string.download_anyway)) }
            }
            if (state.failed.isNotEmpty()) {
                Text(
                    stringResource(R.string.playlist_failed, state.failed.joinToString("\n")),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            state.problem?.let {
                ProblemMessage(it, state.problemDetail)
                if (state.total > 0) Text(stringResource(R.string.playlist_resume), style = MaterialTheme.typography.bodySmall)
            }
            if (state.running) OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            else TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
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
private fun Ready(song: File, alike: Copy?, onSaveToLibrary: () -> Unit, onSave: () -> Unit, onDiscard: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(song.nameWithoutExtension, style = MaterialTheme.typography.titleMedium)
            alike?.let { Text(stringResource(R.string.alike, it.song.title, it.folder), color = MaterialTheme.colorScheme.primary) }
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
        Problem.NEEDS_ANDROID_10 -> R.string.error_needs_android_10
        Problem.EMPTY_PLAYLIST -> R.string.error_empty_playlist
        Problem.SPOTIFY_UNREADABLE -> R.string.error_spotify
        Problem.CLOUD_SIGN_IN -> R.string.error_cloud_sign_in
        Problem.SAVE -> R.string.error_save
        Problem.UNKNOWN -> R.string.error_unknown
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(message), color = MaterialTheme.colorScheme.error)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}
