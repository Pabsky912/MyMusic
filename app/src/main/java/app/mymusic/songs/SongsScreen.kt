package app.mymusic.songs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mymusic.R
import app.mymusic.cloud.Cloud
import app.mymusic.cloud.CloudProblem
import app.mymusic.cloud.CloudProblemText
import app.mymusic.cloud.CloudViewModel
import app.mymusic.library.FavouriteButton
import app.mymusic.library.LibraryViewModel
import app.mymusic.library.PlayRow
import app.mymusic.player.PlayerState
import app.mymusic.player.PlayerViewModel
import app.mymusic.library.Song
import app.mymusic.library.SongCover
import app.mymusic.library.SwipeToQueue

/** Every song on the phone and in your cloud drives, once each, with where it is. */
@Composable
fun SongsScreen(
    viewModel: SongsViewModel,
    library: LibraryViewModel,
    clouds: CloudViewModel,
    playing: PlayerState,
    player: PlayerViewModel,
    onQueue: (Song) -> Unit,
    /** Something in the Library tab needs you, such as signing in. */
    onOpenLibrary: () -> Unit,
    /** How much of the bottom is behind the bar. */
    barHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.index.state.collectAsStateWithLifecycle()
    val shown by viewModel.shown.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val favourites by library.favourites.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.index.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(viewModel) { viewModel.followDownloads() }

    val list = shown
    val songs = list?.songs.orEmpty()
    val addToQueue = stringResource(R.string.queue_add)
    fun files() = songs.map { it.best.song }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = barHeight + 8.dp)) {
        item(key = "top") {
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.all_songs), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                    TextButton(onClick = { viewModel.index.refresh() }, enabled = !state.busy) { Text(stringResource(R.string.refresh)) }
                }
                Box(Modifier.fillMaxWidth().height(4.dp)) { if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.found.forEach { (cloud, count) ->
                    Text(stringResource(R.string.songs_looking, cloud.label, count), Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.bodySmall)
                }
                state.problems.forEach { (cloud, problem) ->
                    Column(Modifier.padding(16.dp, 8.dp)) {
                        CloudProblemText(problem, cloud)
                        if (problem == CloudProblem.SIGN_IN) TextButton(onClick = {
                            clouds.openToSignIn(cloud)
                            onOpenLibrary()
                        }) { Text(stringResource(R.string.cloud_sign_in)) }
                    }
                }
                OutlinedTextField(
                    search,
                    viewModel::search,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    label = { Text(stringResource(R.string.search_songs)) },
                    singleLine = true,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SongFilter.entries.filter { it.isUseful(state) }.forEach {
                        FilterChip(
                            selected = filter == it,
                            onClick = { viewModel.show(it) },
                            label = { Text(stringResource(it.label(), list?.counts?.get(it) ?: 0)) },
                        )
                    }
                }
                if (state.signedIn.size < Cloud.entries.size) {
                    TextButton(onClick = {
                        clouds.open()
                        onOpenLibrary()
                    }, Modifier.padding(horizontal = 4.dp)) {
                        Text(stringResource(R.string.songs_add_cloud, (Cloud.entries - state.signedIn).joinToString(" / ") { it.label }))
                    }
                }
                if (filter == SongFilter.REPEATED) {
                    Text(stringResource(if (songs.isEmpty()) R.string.songs_no_repeats else R.string.songs_repeats_hint), Modifier.padding(16.dp, 4.dp), style = MaterialTheme.typography.bodyMedium)
                } else if (songs.isNotEmpty()) {
                    PlayRow(playing = false, playing.shuffle, player::toggleShuffle, onPlay = { player.playAll(files()) }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { }
                } else if (list != null) {
                    Text(stringResource(R.string.no_songs_found), Modifier.padding(16.dp))
                }
            }
        }
        itemsIndexed(songs, key = { _, song -> song.best.song.uri.toString() }) { index, song ->
            SwipeToQueue({ onQueue(song.best.song) }) {
                Row(
                    Modifier.fillMaxWidth().clickable { player.play(files(), index) }
                        .semantics {
                            customActions = listOf(CustomAccessibilityAction(addToQueue) {
                                onQueue(song.best.song)
                                true
                            })
                        }
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val file = song.best.song
                    if (song.best.cloud == null) {
                        val info by produceState(library.songInfo.remembered(file), file) { value = library.songInfo.read(file) }
                        SongCover(info?.cover, Modifier.size(48.dp))
                    } else {
                        // Fetching a cover for every song in a drive would use a lot of data.
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_cloud), null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        val isPlaying = song.copies.any { it.song.uri.toString() == playing.songId }
                        Text(
                            file.title,
                            color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        song.artist?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
                        Text(
                            placesOf(song),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FavouriteButton(file, file.uri.toString() in favourites, library::toggleFavourite)
                }
            }
        }
    }
}

/** "Phone (Fiesta), OneDrive (Rock)". */
@Composable
private fun placesOf(song: TrackedSong): String {
    val phone = stringResource(R.string.on_phone)
    return song.copies.map { copy -> (copy.cloud?.label ?: phone) + if (copy.folder.isEmpty()) "" else " (${copy.folder})" }
        .groupingBy { it }.eachCount().map { (place, times) -> if (times > 1) "$place ×$times" else place }.joinToString(", ")
}

private fun SongFilter.isUseful(state: TrackerState) = when (this) {
    SongFilter.ONEDRIVE -> Cloud.ONEDRIVE in state.signedIn
    SongFilter.GOOGLE_DRIVE -> Cloud.GOOGLE_DRIVE in state.signedIn
    else -> true
}

private fun SongFilter.label() = when (this) {
    SongFilter.ALL -> R.string.songs_all
    SongFilter.PHONE -> R.string.songs_phone
    SongFilter.ONEDRIVE -> R.string.songs_onedrive
    SongFilter.GOOGLE_DRIVE -> R.string.songs_google
    SongFilter.REPEATED -> R.string.songs_repeated
}
