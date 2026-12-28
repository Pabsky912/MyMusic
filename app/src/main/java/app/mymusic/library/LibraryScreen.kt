package app.mymusic.library

import android.Manifest
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.R
import app.mymusic.cloud.CloudProblem
import app.mymusic.cloud.CloudProblemText
import app.mymusic.cloud.CloudScreen
import app.mymusic.cloud.CloudViewModel
import app.mymusic.cloud.Clouds
import app.mymusic.converter.DownloadService
import app.mymusic.converter.PlaylistCard
import app.mymusic.trimmer.TrimScreen
import app.mymusic.trimmer.TrimViewModel
import kotlinx.coroutines.delay

/** Opens the picker at the phone's Music folder where Android allows it. */
private val musicFolder: Uri = DocumentsContract.buildDocumentUri(MusicLibrary.PHONE_STORAGE, "primary:Music")

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    clouds: CloudViewModel,
    trimmer: TrimViewModel,
    playingId: String?,
    onPlay: (songs: List<Song>, start: Int) -> Unit,
    onShuffle: (List<Song>) -> Unit,
    onQueue: (Song) -> Unit,
    /** Songs that are gone, so they can leave the player's queue. */
    onDeleted: (Set<String>) -> Unit,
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
    val looks by viewModel.looks.all.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    val favourites by viewModel.favourites.collectAsStateWithLifecycle()
    val editing by viewModel.editing.collectAsStateWithLifecycle()
    val adding by viewModel.adding.collectAsStateWithLifecycle()
    val reordering by viewModel.reordering.collectAsStateWithLifecycle()
    val trimming by trimmer.state.collectAsStateWithLifecycle()
    val trimmed by trimmer.saved.collectAsStateWithLifecycle()
    val sending by viewModel.sending.collectAsStateWithLifecycle()

    val downloading by viewModel.downloading.collectAsStateWithLifecycle()
    val cloudState by clouds.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun download(song: Song? = null) {
        viewModel.download(song)
        DownloadService.start(context)
        if (Build.VERSION.SDK_INT >= 33) askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    // Signing in may have made an album readable again.
    LaunchedEffect(cloudState == null) { if (cloudState == null) viewModel.refresh() }

    cloudState?.let {
        CloudScreen(it, clouds, onAdd = { folder ->
            clouds.close()
            viewModel.addAlbum(folder)
        }, onPlay, modifier)
        return
    }
    deleting?.let { DeleteDialog(it, viewModel, onDeleted) }
    editing?.let {
        LookEditor(it, viewModel, modifier)
        return
    }
    adding?.let {
        AddSongsScreen(it, onAdd = viewModel::add, onClose = viewModel::stopAdding, modifier)
        return
    }
    reordering?.let {
        ReorderScreen(it, onSave = viewModel::saveOrder, onClose = viewModel::stopReordering, modifier)
        return
    }
    trimming?.let {
        TrimScreen(it, trimmer, onSaved = viewModel::refresh, modifier)
        return
    }
    sending?.let { SendDialog(it, onClose = { viewModel.send(null) }) }
    BackHandler(enabled = state.path.size > 1, onBack = viewModel::back)

    val folder = state.path.last()
    val inside = state.path.size > 1
    val own = OwnLibraries.isOwn(folder.id)
    val cloud = Clouds.cloudOf(folder)
    fun nameOf(folder: Folder) = looks[folder.id]?.name ?: folder.name

    Column(modifier.fillMaxSize()) {
        Header(if (inside) nameOf(folder) else null, state.hasChosenFolder, onBack = viewModel::back, onChoose = choose)
        // Keeps its space when hidden, so the page doesn't jump.
        Box(Modifier.fillMaxWidth().height(4.dp)) { if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) }
        trimmed?.let {
            LaunchedEffect(it) {
                delay(8_000)
                trimmer.dismissSaved()
            }
            Text(stringResource(R.string.trim_saved, it.first, it.second), Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.primary)
        }
        val contents = state.contents
        when {
            noPicker -> Message(R.string.error_no_folder_picker)
            state.failed -> Message(R.string.error_folder, R.string.choose_folder, choose)
            contents == null -> Unit
            else -> LazyVerticalGrid(
                GridCells.Fixed(2),
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val empty = contents.folders.isEmpty() && contents.songs.isEmpty()
                if (inside) {
                    wide("top") {
                        FolderTop(folder, contents, looks[folder.id], viewModel, onEdit = { viewModel.edit(folder) }) {
                            if (own) OutlinedButton(onClick = { viewModel.startAdding(folder) }) { Text(stringResource(R.string.add_songs)) }
                            if (contents.songs.size > 1) {
                                OutlinedButton(onClick = { viewModel.startReordering(folder, contents.songs) }) { Text(stringResource(R.string.change_order)) }
                            }
                            viewModel.deleteKind(folder)?.let { kind -> DeleteButton(kind) { viewModel.askToDelete(folder) } }
                        }
                    }
                }
                MusicLibrary.placeOf(folder)?.let { wide("place") { ShowInFiles(it, Modifier.padding(bottom = 8.dp)) } }
                if (cloud != null && (downloading.running || downloading.finished || downloading.problem != null)) {
                    wide("downloading") {
                        Box(Modifier.padding(bottom = 16.dp)) { PlaylistCard(downloading, viewModel::cancelDownload, viewModel::dismissDownload, onDownloadAlike = {
                            viewModel.downloadAlike()
                            DownloadService.start(context)
                        }) }
                    }
                }
                val problem = state.cloudProblem
                if (cloud != null && problem != null) {
                    wide("problem") {
                        Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CloudProblemText(problem, cloud)
                            if (problem == CloudProblem.NETWORK) Button(onClick = viewModel::refresh) { Text(stringResource(R.string.try_again)) }
                            else Button(onClick = { clouds.openToSignIn(cloud) }) { Text(stringResource(R.string.cloud_sign_in)) }
                        }
                    }
                }
                if (empty) {
                    if (problem == null) wide("empty") {
                        when {
                            own -> Message(if (folder.id == OwnLibraries.FAVOURITES) R.string.favourites_empty else R.string.library_empty)
                            state.hasChosenFolder || inside -> Message(R.string.folder_empty)
                            else -> Message(R.string.library_welcome, R.string.choose_folder, choose)
                        }
                    }
                } else {
                    wide("buttons") {
                        Row(Modifier.padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { viewModel.collect { onPlay(it, 0) } }) { Text(stringResource(R.string.play_all)) }
                            ShuffleButton { viewModel.collect(onShuffle) }
                            if (!inside) AddButton(onNewLibrary = viewModel::newLibrary, onCloud = clouds::open)
                            else if (cloud != null) TextButton(onClick = { download() }, enabled = !downloading.running) { Text(stringResource(R.string.download)) }
                            else TextButton(onClick = {
                                viewModel.collect { all -> all.filter { Clouds.cloudOf(it.uri) == null }.takeIf { it.isNotEmpty() }?.let(viewModel::send) }
                            }) { Text(stringResource(R.string.send_to)) }
                        }
                    }
                }
                items(contents.folders, key = { it.id }) {
                    FolderTile(it, nameOf(it), looks[it.id], viewModel, onOpen = { viewModel.open(it) }, onEdit = { viewModel.edit(it) })
                }
                if (!inside) {
                    item(key = "new") { NewTile(R.string.new_library, R.drawable.ic_add, viewModel::newLibrary) }
                    item(key = "cloud") { NewTile(R.string.cloud_add, R.drawable.ic_cloud, clouds::open) }
                }
                itemsIndexed(contents.songs, key = { _, song -> song.uri.toString() }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { index, song ->
                    SongRow(
                        song,
                        viewModel.songInfo,
                        highlighted = song.uri.toString() == playingId,
                        favourite = song.uri.toString() in favourites,
                        onFavourite = viewModel::toggleFavourite,
                        onPlay = { onPlay(contents.songs, index) },
                        onQueue = { onQueue(song) },
                        onTrim = { trimmer.open(song, folder) },
                        onSend = { viewModel.send(listOf(song)) },
                        onDownload = if (downloading.running) null else ({ download(song) }),
                        onRemove = if (inside) ({ viewModel.takeOut(folder, song) }) else null,
                        onDelete = if (viewModel.canDelete(song)) ({ viewModel.askToDelete(song) }) else null,
                    )
                }
                if (inside && contents.removed > 0) {
                    wide("removed") {
                        TextButton(onClick = { viewModel.bringBack(folder) }) { Text(pluralStringResource(R.plurals.bring_back, contents.removed, contents.removed)) }
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun Header(title: String?, hasChosenFolder: Boolean, onBack: () -> Unit, onChoose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (title != null) {
            IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
        }
        Text(
            title ?: stringResource(R.string.library),
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (title == null) {
            TextButton(onClick = onChoose) {
                Text(stringResource(if (hasChosenFolder) R.string.change_folder else R.string.choose_folder))
            }
        }
    }
}

@Composable
private fun rememberSummary(folder: Folder, viewModel: LibraryViewModel, contents: FolderContents? = null): FolderSummary? {
    val summary by produceState(viewModel.rememberedSummary(folder), folder.id, contents) { value = viewModel.summary(folder) }
    return summary
}

@Composable
private fun sizeOf(summary: FolderSummary?): String = when {
    summary == null -> ""
    summary.songs == 0 && summary.folders > 0 -> pluralStringResource(R.plurals.folders, summary.folders, summary.folders)
    else -> pluralStringResource(R.plurals.songs, summary.songs, summary.songs)
}

@Composable
private fun describe(folder: Folder, summary: FolderSummary?): String =
    listOfNotNull(sizeOf(summary).ifEmpty { null }, Clouds.cloudOf(folder)?.label).joinToString(" · ")

@Composable
private fun FolderTile(folder: Folder, name: String, look: FolderLook?, viewModel: LibraryViewModel, onOpen: () -> Unit, onEdit: () -> Unit) {
    val summary = rememberSummary(folder, viewModel)
    Column(Modifier.clip(coverShape).clickable(onClick = onOpen).padding(bottom = 16.dp)) {
        FolderCover(look ?: FolderLook.first(folder.id), summary?.covers.orEmpty(), viewModel.looks, Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(top = 8.dp)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(describe(folder, summary), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            EditButton(name, onEdit)
        }
    }
}

/** Next to the cover, not on it, so it never hides a sticker. */
@Composable
private fun EditButton(name: String, onClick: () -> Unit) {
    IconButton(onClick) {
        Icon(
            painterResource(R.drawable.ic_edit),
            "${stringResource(R.string.edit_look)}: $name",
            Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The same as the tiles at the end, without scrolling past every folder. */
@Composable
private fun AddButton(onNewLibrary: () -> Unit, onCloud: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(stringResource(R.string.add)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.new_library)) }, onClick = {
                open = false
                onNewLibrary()
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.cloud_add)) }, onClick = {
                open = false
                onCloud()
            })
        }
    }
}

@Composable
private fun NewTile(label: Int, icon: Int, onClick: () -> Unit) {
    Column(Modifier.clip(coverShape).clickable(onClick = onClick).padding(bottom = 16.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).border(1.dp, MaterialTheme.colorScheme.outlineVariant, coverShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(stringResource(label), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun FolderTop(
    folder: Folder,
    contents: FolderContents,
    look: FolderLook?,
    viewModel: LibraryViewModel,
    onEdit: () -> Unit,
    action: @Composable () -> Unit,
) {
    val summary = rememberSummary(folder, viewModel, contents)
    Row(
        Modifier.padding(top = 4.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FolderCover(look ?: FolderLook.first(folder.id), summary?.covers.orEmpty(), viewModel.looks, Modifier.size(144.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(describe(folder, summary), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                EditButton(look?.name ?: folder.name, onEdit)
            }
            action()
        }
    }
}

@Composable
private fun SongRow(
    song: Song,
    reader: SongInfoReader,
    highlighted: Boolean,
    favourite: Boolean,
    onFavourite: (Song) -> Unit,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onTrim: () -> Unit,
    onSend: () -> Unit,
    onDownload: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val cloud = Clouds.cloudOf(song.uri)
    val info by produceState(reader.remembered(song), song) { value = reader.read(song) }
    SwipeToQueue(onQueue) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onLongClickLabel = stringResource(R.string.more), onLongClick = { menuOpen = true }, onClick = onPlay)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SongCover(info?.cover, Modifier.size(52.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title,
                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                )
                listOfNotNull(info?.artist, cloud?.label).joinToString(" · ").ifEmpty { null }?.let {
                    Text(
                        it,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FavouriteButton(song, favourite, onFavourite)
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(painterResource(R.drawable.ic_more), "${stringResource(R.string.more)}: ${song.title}")
                }
                DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.queue_add)) }, onClick = {
                        menuOpen = false
                        onQueue()
                    })
                    if (cloud != null) {
                        // A cloud song has to be on the phone before it can be changed or sent.
                        DropdownMenuItem(text = { Text(stringResource(R.string.download)) }, enabled = onDownload != null, onClick = {
                            menuOpen = false
                            onDownload?.invoke()
                        })
                    } else {
                        DropdownMenuItem(text = { Text(stringResource(R.string.trim)) }, onClick = {
                            menuOpen = false
                            onTrim()
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.send_to)) }, onClick = {
                            menuOpen = false
                            onSend()
                        })
                    }
                    if (onRemove != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.remove_from_playlist)) }, onClick = {
                            menuOpen = false
                            onRemove()
                        })
                    }
                    if (onDelete != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete_from_phone), color = MaterialTheme.colorScheme.error) }, onClick = {
                            menuOpen = false
                            onDelete()
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun Message(text: Int, action: Int? = null, onAction: () -> Unit = {}) {
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
        if (action != null) Button(onClick = onAction) { Text(stringResource(action)) }
    }
}

@Composable
private fun SendDialog(songs: List<Song>, onClose: () -> Unit) {
    val context = LocalContext.current
    val tooMany = songs.size > SendSongs.MOST
    var failed by remember { mutableStateOf(false) }
    val targets = remember(songs) { if (tooMany) emptyList() else SendSongs.targets(context, songs) }
    fun send(target: SendTarget?) {
        if (SendSongs.send(context, songs, target)) onClose() else failed = true
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.send_to)) },
        text = {
            Column {
                if (tooMany) {
                    Text(stringResource(R.string.send_too_many, SendSongs.MOST))
                } else {
                    targets.forEach { SendLine(it.label, noteFor(it)?.let { note -> stringResource(note) }) { send(it) } }
                    SendLine(stringResource(R.string.send_other), null) { send(null) }
                }
                if (failed) Text(stringResource(R.string.send_failed), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

private fun noteFor(target: SendTarget): Int? = when (target) {
    SendTarget.WHATSAPP, SendTarget.WHATSAPP_BUSINESS -> R.string.send_as_files
    SendTarget.WHATSAPP_AUDIO, SendTarget.WHATSAPP_BUSINESS_AUDIO -> R.string.send_as_audio
    else -> null
}

@Composable
private fun SendLine(label: String, note: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
