package app.mymusic.library

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.BrightnessButton
import app.mymusic.R
import app.mymusic.finder.SongMatcher
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import app.mymusic.player.PlayerViewModel
import app.mymusic.player.PlayerState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.grid.LazyGridState
import android.widget.Toast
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
    playing: PlayerState,
    player: PlayerViewModel,
    onQueue: (Song) -> Unit,
    onOpenQueue: () -> Unit,
    /** How much of the bottom is behind the bar. */
    barHeight: Dp,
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
    val filing by viewModel.filing.collectAsStateWithLifecycle()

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

    val aboveBar = modifier.padding(bottom = barHeight)
    cloudState?.let {
        CloudScreen(it, clouds, onAdd = { folder ->
            clouds.close()
            viewModel.addAlbum(folder)
        }, player::play, aboveBar)
        return
    }
    deleting?.let { DeleteDialog(it, viewModel, player::forget) }
    editing?.let {
        LookEditor(it, viewModel, aboveBar)
        return
    }
    adding?.let {
        AddSongsScreen(it, onAdd = viewModel::add, onClose = viewModel::stopAdding, aboveBar)
        return
    }
    reordering?.let {
        ReorderScreen(it, onSave = viewModel::saveOrder, onClose = viewModel::stopReordering, aboveBar)
        return
    }
    trimming?.let {
        TrimScreen(it, trimmer, onSaved = viewModel::refresh, aboveBar)
        return
    }
    filing?.let {
        val done = stringResource(R.string.added_to_playlist)
        fun added(name: String) = Toast.makeText(context, done.format(name), Toast.LENGTH_SHORT).show()
        AddToPlaylist(it.playlists, onAdd = { playlist ->
            viewModel.file(playlist)
            added(playlist.name)
        }, onNew = { name ->
            viewModel.fileInNew(name)
            added(name)
        }, onClose = viewModel::stopFiling)
    }
    BackHandler(enabled = state.path.size > 1, onBack = viewModel::back)

    val folder = state.path.last()
    val inside = state.path.size > 1
    val own = OwnLibraries.isOwn(folder.id)
    val cloud = Clouds.cloudOf(folder)
    fun nameOf(folder: Folder) = looks[folder.id]?.name ?: folder.name

    val list = remember(folder.id) { LazyGridState() }
    /** Null while the filter is closed. */
    var find by remember(folder.id) { mutableStateOf<String?>(null) }
    val summary = if (inside) rememberSummary(folder, viewModel, state.contents) else null
    val look = looks[folder.id] ?: FolderLook.first(folder.id)
    val songIsHere = state.contents?.songs?.any { it.uri.toString() == playing.songId } == true
    val playingHere = playing.playing && songIsHere
    val scrolledPast by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    fun playHere() {
        // Carries on with a paused song instead of starting again.
        if (songIsHere) player.playPause() else viewModel.collect(player::playAll)
    }

    Box(modifier.fillMaxSize()) {
        if (inside) CoverGlow(look, summary?.covers.orEmpty(), list)
        Column(Modifier.fillMaxSize()) {
            if (inside) PlaylistBar(nameOf(folder), scrolledPast, playingHere, viewModel::back, ::playHere) else Header(null, state.hasChosenFolder, onBack = viewModel::back, onChoose = choose)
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
                else -> {
                    val artists = remember(contents) { mutableStateMapOf<Song, String>() }
                    LaunchedEffect(contents, find != null) {
                        // Not for cloud songs: that would download a bit of every one.
                        if (find != null) contents.songs.filter { Clouds.cloudOf(it.uri) == null }.forEach { song -> viewModel.songInfo.read(song).artist?.let { artists[song] = it } }
                    }
                    val words = SongMatcher.words(find.orEmpty())
                    val shownSongs = if (words.isEmpty()) contents.songs else contents.songs.filter { song ->
                        val text = SongMatcher.plain("${song.title} ${(artists[song] ?: viewModel.songInfo.remembered(song)?.artist).orEmpty()}")
                        words.all { it in text }
                    }
                    LazyVerticalGrid(
                        GridCells.Fixed(2),
                        Modifier.fillMaxSize(),
                        state = list,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = barHeight + 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        val empty = contents.folders.isEmpty() && contents.songs.isEmpty()
                        if (inside) {
                            wide("top") { PlaylistTop(nameOf(folder), describe(folder, summary)) }
                        }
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
                        if (inside || !empty) {
                            wide("buttons") {
                                PlayRow(playingHere, playing.shuffle, player::toggleShuffle, ::playHere, Modifier.padding(vertical = 8.dp), canPlay = !empty) {
                                    if (!inside) AddButton(onNewLibrary = viewModel::newLibrary, onCloud = clouds::open)
                                    if (cloud != null) {
                                        IconButton(onClick = { download() }, enabled = !downloading.running) { Icon(painterResource(R.drawable.ic_download_circle), stringResource(R.string.download), Modifier.size(28.dp)) }
                                    } else if (inside && !own && !empty) {
                                        Icon(painterResource(R.drawable.ic_downloaded), stringResource(R.string.on_this_phone), Modifier.padding(end = 4.dp).size(28.dp), tint = MaterialTheme.colorScheme.primary)
                                    }
                                    if (inside) PlaylistMenu(folder, nameOf(folder), describe(folder, summary), viewModel, canSend = cloud == null && !empty) {
                                        FolderCover(look, summary?.covers.orEmpty(), viewModel.looks, Modifier.size(56.dp))
                                    }
                                }
                            }
                        }
                        if (inside) {
                            wide("pills") {
                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (own && folder.id != OwnLibraries.FAVOURITES) Pill(stringResource(R.string.add), R.drawable.ic_add) { viewModel.startAdding(folder) }
                                    if (contents.songs.size > 1) {
                                        Pill(stringResource(R.string.filter), R.drawable.ic_filter, on = find != null) { find = if (find == null) "" else null }
                                        Pill(stringResource(R.string.sort), R.drawable.ic_sort) { viewModel.startReordering(folder, contents.songs) }
                                    }
                                    Pill(stringResource(R.string.edit_short), R.drawable.ic_edit) { viewModel.edit(folder) }
                                }
                            }
                        }
                        find?.let { text ->
                            wide("find") {
                                OutlinedTextField(text, { find = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp), label = { Text(stringResource(R.string.find_in_playlist)) }, singleLine = true)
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
                        }
                        items(contents.folders, key = { it.id }) {
                            FolderTile(it, nameOf(it), looks[it.id], viewModel, onOpen = { viewModel.open(it) }, onEdit = { viewModel.edit(it) })
                        }
                        if (!inside) {
                            item(key = "new") { NewTile(R.string.new_library, R.drawable.ic_add, viewModel::newLibrary) }
                            item(key = "cloud") { NewTile(R.string.cloud_add, R.drawable.ic_cloud, clouds::open) }
                        }
                        items(shownSongs, key = { it.uri.toString() }, span = { GridItemSpan(maxLineSpan) }) { song ->
                            SongRow(
                                song,
                                viewModel.songInfo,
                                highlighted = song.uri.toString() == playing.songId,
                                favourite = song.uri.toString() in favourites,
                                onFavourite = viewModel::toggleFavourite,
                                onPlay = { player.play(contents.songs, contents.songs.indexOf(song)) },
                                onQueue = { onQueue(song) },
                                onTrim = { trimmer.open(song, folder) },
                                onSend = { share(context, listOf(song)) },
                                onAdd = { viewModel.startFiling(song) },
                                onOpenQueue = onOpenQueue.takeIf { playing.songId != null },
                                onArtist = if (MusicLibrary.isArtist(folder.id)) null else ({
                                    viewModel.openArtist(song) { Toast.makeText(context, R.string.artist_not_known, Toast.LENGTH_SHORT).show() }
                                }),
                                onDownload = if (downloading.running) null else ({ download(song) }),
                                onRemove = if (inside && !MusicLibrary.isArtist(folder.id)) ({ viewModel.takeOut(folder, song) }) else null,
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
            BrightnessButton()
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
    if (folder.id == MusicLibrary.ARTISTS && summary != null) pluralStringResource(R.plurals.artists, summary.folders, summary.folders)
    else listOfNotNull(sizeOf(summary).ifEmpty { null }, Clouds.cloudOf(folder)?.label).joinToString(" · ")

@Composable
private fun FolderTile(folder: Folder, name: String, look: FolderLook?, viewModel: LibraryViewModel, onOpen: () -> Unit, onEdit: () -> Unit) {
    val summary = rememberSummary(folder, viewModel)
    Column(Modifier.clip(coverShape).clickable(onClick = onOpen).padding(bottom = 16.dp)) {
        FolderCover(look ?: FolderLook.first(folder.id), summary?.covers.orEmpty(), viewModel.looks, Modifier.fillMaxWidth(), shape = if (MusicLibrary.isArtist(folder.id)) CircleShape else coverShape)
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

/** The name and a play button appear once the big ones have scrolled away. */
@Composable
private fun PlaylistBar(name: String, scrolled: Boolean, playing: Boolean, onBack: () -> Unit, onPlay: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), CircleShape)) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
        if (scrolled) {
            Text(name, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            PlayButton(playing, onPlay, size = 40.dp)
        }
    }
}

/** Everything else you can do with an open playlist. */
@Composable
private fun PlaylistMenu(folder: Folder, name: String, details: String, viewModel: LibraryViewModel, canSend: Boolean, cover: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more)) }
    if (open) MenuSheet(
        name,
        details,
        listOfNotNull(
            if (canSend) Choice(R.drawable.ic_share, R.string.share) {
                viewModel.collect { all -> all.filter { Clouds.cloudOf(it.uri) == null }.takeIf { it.isNotEmpty() }?.let { share(context, it) } }
            } else null,
            Choice(R.drawable.ic_edit, R.string.edit_look) { viewModel.edit(folder) },
            MusicLibrary.placeOf(folder)?.let { place ->
                Choice(R.drawable.ic_folder, R.string.show_in_files) { if (!openInFiles(context, place)) Toast.makeText(context, R.string.show_in_files_failed, Toast.LENGTH_LONG).show() }
            },
            viewModel.deleteKind(folder)?.let { kind -> Choice(R.drawable.ic_delete, deleteLabel(kind), danger = true) { viewModel.askToDelete(folder) } },
        ),
        onClose = { open = false },
        picture = cover,
    )
}

/** Opens Android's share sheet. */
private fun share(context: Context, songs: List<Song>) {
    val problem = when {
        songs.size > SendSongs.MOST -> context.getString(R.string.send_too_many, SendSongs.MOST)
        !SendSongs.send(context, songs) -> context.getString(R.string.send_failed)
        else -> return
    }
    Toast.makeText(context, problem, Toast.LENGTH_LONG).show()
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
    onAdd: () -> Unit,
    onOpenQueue: (() -> Unit)?,
    onArtist: (() -> Unit)?,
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
            SongCover(info?.cover, Modifier.size(56.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.title,
                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(if (cloud == null) R.drawable.ic_downloaded else R.drawable.ic_cloud),
                        stringResource(if (cloud == null) R.string.on_this_phone else R.string.in_the_cloud),
                        Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        listOfNotNull(info?.artist, cloud?.label).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FavouriteButton(song, favourite, onFavourite)
            IconButton(onClick = { menuOpen = true }) {
                Icon(painterResource(R.drawable.ic_more), "${stringResource(R.string.more)}: ${song.title}")
            }
        }
    }
    if (menuOpen) {
        // A cloud song has to be on the phone before it can be changed, shared or sorted by artist.
        val onPhone = cloud == null
        MenuSheet(
            song.title,
            info?.artist ?: cloud?.label,
            listOfNotNull(
                if (onPhone) Choice(R.drawable.ic_share, R.string.share, action = onSend) else null,
                if (onPhone) Choice(R.drawable.ic_cut, R.string.trim, action = onTrim) else null,
                if (onPhone) null else onDownload?.let { Choice(R.drawable.ic_download_circle, R.string.download, action = it) },
                Choice(R.drawable.ic_add_circle, R.string.add_to_playlist, action = onAdd),
                onRemove?.let { Choice(R.drawable.ic_remove_circle, R.string.remove_from_playlist, action = it) },
                Choice(R.drawable.ic_queue_add, R.string.queue_add, yellow = true, action = onQueue),
                onOpenQueue?.let { Choice(R.drawable.ic_queue, R.string.queue_open, action = it) },
                onArtist?.takeIf { onPhone }?.let { Choice(R.drawable.ic_artist, R.string.artist_open, action = it) },
                onDelete?.let { Choice(R.drawable.ic_delete, R.string.delete_from_phone, danger = true, action = it) },
            ),
            onClose = { menuOpen = false },
        ) { SongCover(info?.cover, Modifier.size(56.dp)) }
    }
}

@Composable
private fun Message(text: Int, action: Int? = null, onAction: () -> Unit = {}) {
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
        if (action != null) Button(onClick = onAction) { Text(stringResource(action)) }
    }
}
