package app.mymusic.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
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

/** Only switches shuffle on or off; it never starts the music. */
@Composable
fun ShuffleToggle(on: Boolean, onClick: () -> Unit) {
    IconButton(onClick) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_shuffle),
                stringResource(if (on) R.string.shuffle_on else R.string.shuffle_off),
                Modifier.size(28.dp),
                tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Not only the colour says it's on.
            if (on) Box(Modifier.offset(y = 19.dp).size(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        }
    }
}

@Composable
fun PlayButton(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    FilledIconButton(onClick, modifier.size(size)) {
        Icon(painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play), stringResource(if (playing) R.string.pause else R.string.play), Modifier.size(size * 0.55f))
    }
}

/** Opens the question; it doesn't delete anything itself. */
@Composable
fun DeleteButton(kind: Deleting.Kind, onClick: () -> Unit) {
    TextButton(onClick) { Text(stringResource(deleteLabel(kind)), color = MaterialTheme.colorScheme.error) }
}

internal fun deleteLabel(kind: Deleting.Kind) = when (kind) {
    Deleting.Kind.LIBRARY -> R.string.delete_library
    Deleting.Kind.CLOUD_ALBUM -> R.string.cloud_remove
    else -> R.string.delete_from_phone
}
