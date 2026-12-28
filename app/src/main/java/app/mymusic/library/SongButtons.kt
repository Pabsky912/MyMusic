package app.mymusic.library

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mymusic.R

/** Adds a song to your favourites, or takes it out. */
@Composable
fun FavouriteButton(song: Song, isFavourite: Boolean, onToggle: (Song) -> Unit) {
    IconButton(onClick = { onToggle(song) }) {
        Icon(
            painterResource(if (isFavourite) R.drawable.ic_heart else R.drawable.ic_heart_outline),
            "${stringResource(if (isFavourite) R.string.favourite_remove else R.string.favourite_add)}: ${song.title}",
            tint = if (isFavourite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun ShuffleButton(onClick: () -> Unit) {
    OutlinedButton(onClick) {
        Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.shuffle))
    }
}

/** Opens the question; it doesn't delete anything itself. */
@Composable
fun DeleteButton(kind: Deleting.Kind, onClick: () -> Unit) {
    val label = when (kind) {
        Deleting.Kind.LIBRARY -> R.string.delete_library
        Deleting.Kind.CLOUD_ALBUM -> R.string.cloud_remove
        else -> R.string.delete_from_phone
    }
    TextButton(onClick) { Text(stringResource(label), color = MaterialTheme.colorScheme.error) }
}
