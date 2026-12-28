package app.mymusic.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mymusic.R
import app.mymusic.cloud.Clouds

/** Ticks songs to put in one of your own libraries. */
@Composable
fun AddSongsScreen(adding: Adding, onAdd: (List<Song>) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var search by remember { mutableStateOf("") }
    var ticked by remember { mutableStateOf(emptySet<Song>()) }
    BackHandler(onBack = onClose)
    Column(modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(stringResource(R.string.add_songs), Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge)
            Button(
                onClick = { onAdd(adding.songs.orEmpty().filter { it in ticked }) },
                enabled = ticked.isNotEmpty(),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(stringResource(R.string.add_count, ticked.size)) }
        }
        OutlinedTextField(
            search,
            { search = it },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            label = { Text(stringResource(R.string.search_songs)) },
            singleLine = true,
        )
        val songs = adding.songs
        if (songs == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            return@Column
        }
        val shown = remember(songs, search) { songs.filter { it.title.contains(search.trim(), ignoreCase = true) } }
        if (shown.isEmpty()) {
            Text(stringResource(if (adding.failed) R.string.error_folder else R.string.no_songs_found), Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.uri.toString() }) { song ->
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(song in ticked, role = Role.Checkbox) { ticked = if (it) ticked + song else ticked - song }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(song in ticked, onCheckedChange = null)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // The same song may be both on the phone and in the cloud.
                        Clouds.cloudOf(song.uri)?.let { Text(it.label, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}
