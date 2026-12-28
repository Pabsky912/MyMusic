package app.mymusic.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mymusic.R

/** Says where saved songs are on the phone, and opens that folder. [path] is a folder in Music/Harmony, or empty for the top. */
@Composable
fun ShowInFiles(path: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val place = listOf("Music", SavedSongs.FOLDER) + path.split('/').filter { it.isNotEmpty() }
    Column(modifier) {
        Text(
            stringResource(R.string.where_songs_are, place.joinToString(" › ")),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (failed) Text(stringResource(R.string.show_in_files_failed), style = MaterialTheme.typography.bodySmall)
        else TextButton(onClick = { failed = !openInFiles(context, place.joinToString("/")) }, contentPadding = PaddingValues()) {
            Text(stringResource(R.string.show_in_files))
        }
    }
}

private fun openInFiles(context: Context, place: String): Boolean = try {
    val folder = DocumentsContract.buildDocumentUri(MusicLibrary.PHONE_STORAGE, "primary:$place")
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
