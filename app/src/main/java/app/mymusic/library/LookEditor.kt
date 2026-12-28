package app.mymusic.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mymusic.R

private val colors = listOf(
    0xFF1F3A5F, 0xFF2E7D6B, 0xFF6A4FA3, 0xFFB23A6F, 0xFFE07A5F, 0xFFF2B950, 0xFF8AB17D, 0xFF5BA4CF, 0xFF3A3A3C, 0xFFF3EDE2,
).map { it.toInt() }

private val emojis = (
    "🎵 🎶 🎧 🎤 🎸 🎹 🎻 🎺 🎷 🥁 💿 📻 💃 🕺 ❤️ 💜 💔 🔥 ⭐ ✨ ⚡ 🌙 ☀️ 🌈 🌊 🌴 🌸 🌹 🍀 🦋 🐱 🐶 " +
        "😍 😎 🥳 😢 😴 👑 💎 🎉 🎄 🚗 ✈️ 🏖️ 💪 📚 ☕ 🍕"
    ).split(" ")

private val stickerSizes = 0.12f..0.9f
private const val MOST_STICKERS = 20

/** Changes a folder's name, background and stickers. */
@Composable
fun LookEditor(editing: Editing, viewModel: LibraryViewModel, modifier: Modifier = Modifier) {
    val look = editing.look
    var chosen by remember(editing.folder.id) { mutableStateOf<Int?>(null) }
    // Null once its sticker is gone.
    val selected = chosen?.takeIf { it in look.stickers.indices }
    var askDelete by remember { mutableStateOf(false) }
    val summary by produceState(viewModel.rememberedSummary(editing.folder), editing.folder.id) { value = viewModel.summary(editing.folder) }
    val own = OwnLibraries.isOwn(editing.folder.id)
    val cloud = viewModel.isCloudAlbum(editing.folder)
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(viewModel::usePhoto) }
    BackHandler(onBack = viewModel::cancelEdit)

    fun change(index: Int, change: (Sticker) -> Sticker) = viewModel.changeLook { old ->
        old.copy(stickers = old.stickers.mapIndexed { i, sticker -> if (i == index) change(sticker) else sticker })
    }

    Column(modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel::cancelEdit) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.cancel)) }
            Text(
                stringResource(if (editing.isNew) R.string.new_library else R.string.edit_look),
                Modifier.weight(1f).padding(horizontal = 8.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            Button(onClick = viewModel::saveEdit, enabled = !editing.isNew || !look.name.isNullOrBlank(), modifier = Modifier.padding(end = 8.dp)) {
                Text(stringResource(R.string.save))
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = look.name ?: editing.folder.name,
                onValueChange = { name -> viewModel.changeLook { it.copy(name = name.take(80)) } },
                label = { Text(stringResource(R.string.name)) },
                supportingText = if (own || cloud) null else ({ Text(stringResource(R.string.name_hint)) }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val stickers by rememberUpdatedState(look.stickers)
            val current by rememberUpdatedState(selected)
            FolderCover(
                look,
                summary?.covers.orEmpty(),
                viewModel.looks,
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 280.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val touch = awaitFirstDown(requireUnconsumed = false).position
                            chosen = stickerAt(stickers, touch / size.width.toFloat())
                        }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, turn ->
                            current?.let { index ->
                                change(index) {
                                    it.copy(
                                        x = (it.x + pan.x / size.width).coerceIn(0f, 1f),
                                        y = (it.y + pan.y / size.height).coerceIn(0f, 1f),
                                        size = (it.size * zoom).coerceIn(stickerSizes),
                                        rotation = (it.rotation + turn) % 360,
                                    )
                                }
                            }
                        }
                    },
                selected,
            )
            if (selected != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.sticker_size))
                    Slider(
                        value = look.stickers[selected].size,
                        onValueChange = { size -> change(selected) { it.copy(size = size) } },
                        valueRange = stickerSizes,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        viewModel.changeLook { it.copy(stickers = it.stickers.filterIndexed { index, _ -> index != selected }) }
                        chosen = null
                    }) { Text(stringResource(R.string.sticker_remove)) }
                }
            }

            Text(stringResource(R.string.stickers), style = MaterialTheme.typography.titleMedium)
            LazyRow(Modifier.fillMaxWidth()) {
                items(emojis) { emoji ->
                    Box(
                        Modifier.size(52.dp).clickable(enabled = look.stickers.size < MOST_STICKERS) {
                            chosen = look.stickers.size
                            viewModel.changeLook { it.copy(stickers = it.stickers + Sticker(emoji)) }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 28.sp) }
                }
            }
            Text(stringResource(R.string.stickers_hint), style = MaterialTheme.typography.bodySmall)

            Text(stringResource(R.string.cover_background), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = look.background == Background.Songs,
                    onClick = { viewModel.changeLook { it.copy(background = Background.Songs) } },
                    label = { Text(stringResource(R.string.cover_songs)) },
                )
                FilterChip(
                    selected = look.background is Background.Photo,
                    onClick = { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    label = { Text(stringResource(R.string.cover_photo)) },
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(colors) { index, color ->
                    ColorDot(color, stringResource(R.string.cover_color, index + 1), look.background == Background.Color(color)) {
                        viewModel.changeLook { it.copy(background = Background.Color(color)) }
                    }
                }
            }
            if (editing.photoFailed) Text(stringResource(R.string.cover_photo_failed), color = MaterialTheme.colorScheme.error)

            if (!editing.isNew && (own || cloud)) {
                TextButton(onClick = { askDelete = true }) {
                    Text(stringResource(if (cloud) R.string.cloud_remove else R.string.delete_library), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            text = { Text(stringResource(if (cloud) R.string.cloud_remove_question else R.string.delete_library_question)) },
            confirmButton = {
                TextButton(onClick = { viewModel.takeOut(editing.folder) }) { Text(stringResource(if (cloud) R.string.cloud_remove else R.string.delete_library)) }
            },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The topmost sticker under a finger. Small stickers get a little extra room. */
internal fun stickerAt(stickers: List<Sticker>, touch: Offset): Int? =
    stickers.indices.lastOrNull { (Offset(stickers[it].x, stickers[it].y) - touch).getDistance() <= maxOf(stickers[it].size / 2, 0.08f) }

@Composable
private fun ColorDot(color: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        Box(Modifier.size(38.dp).background(Color(color), CircleShape).border(if (selected) 4.dp else 1.dp, ring, CircleShape))
    }
}
