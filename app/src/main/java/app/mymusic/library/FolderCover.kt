package app.mymusic.library

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mymusic.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val coverShape = RoundedCornerShape(12.dp)

/** A square cover: song covers, a colour or a photo, with stickers on top. [selected] is the sticker being edited. */
@Composable
fun FolderCover(look: FolderLook, covers: List<ImageBitmap>, looks: FolderLooks, modifier: Modifier = Modifier, selected: Int? = null, shape: Shape = coverShape) {
    // Decoration only: the folder's name is always written next to it.
    BoxWithConstraints(modifier.aspectRatio(1f).clip(shape).clearAndSetSemantics { }) {
        when (val background = look.background) {
            Background.Songs -> Collage(covers)
            is Background.Color -> Box(Modifier.fillMaxSize().background(Color(background.argb)))
            is Background.Photo -> {
                val photo by produceState<ImageBitmap?>(null, background) {
                    value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(looks.photo(background).path)?.asImageBitmap() }
                }
                photo?.let { Picture(it, Modifier.fillMaxSize()) } ?: Placeholder(Modifier.fillMaxSize())
            }
        }
        look.stickers.forEachIndexed { index, sticker -> StickerView(sticker, maxWidth, index == selected) }
    }
}

@Composable
private fun Collage(covers: List<ImageBitmap>) {
    when {
        covers.isEmpty() -> Placeholder(Modifier.fillMaxSize())
        covers.size < 4 -> Picture(covers.first(), Modifier.fillMaxSize())
        else -> Column(Modifier.fillMaxSize()) {
            covers.take(4).chunked(2).forEach { pair ->
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    pair.forEach { Picture(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
        }
    }
}

@Composable
private fun StickerView(sticker: Sticker, side: Dp, selected: Boolean) {
    val size = side * sticker.size
    Box(
        Modifier
            .offset(side * sticker.x - size / 2, side * sticker.y - size / 2)
            .size(size)
            .rotate(sticker.rotation)
            .then(if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(4.dp)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // Sized from the cover, not the phone's text size.
        val font = with(LocalDensity.current) { (size * 0.75f).toSp() }
        Text(sticker.emoji, Modifier.wrapContentSize(unbounded = true), fontSize = font, lineHeight = font, maxLines = 1)
    }
}

@Composable
fun SongCover(cover: ImageBitmap?, modifier: Modifier) {
    val shape = modifier.clip(RoundedCornerShape(6.dp))
    if (cover != null) Picture(cover, shape) else Placeholder(shape)
}

@Composable
private fun Picture(image: ImageBitmap, modifier: Modifier) =
    Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)

@Composable
private fun Placeholder(modifier: Modifier) =
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_music),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(0.4f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
    }
