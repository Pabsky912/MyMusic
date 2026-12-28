package app.mymusic.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.fasterxml.jackson.core.JacksonException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import java.util.UUID

/** An emoji on a cover. Position and size are fractions of the cover's side, so it looks the same at any size. */
data class Sticker(val emoji: String, val x: Float = 0.5f, val y: Float = 0.5f, val size: Float = 0.3f, val rotation: Float = 0f)

sealed interface Background {
    /** Covers of the songs inside. */
    data object Songs : Background

    data class Color(val argb: Int) : Background

    /** A picture copied into the app's own storage. */
    data class Photo(val fileName: String) : Background
}

/** How a folder is shown in Harmony. The real folder on the phone is never changed. */
data class FolderLook(val name: String? = null, val background: Background = Background.Songs, val stickers: List<Sticker> = emptyList()) {
    internal fun toJson(): String = ObjectMapper().run {
        writeValueAsString(
            createObjectNode().also { root ->
                name?.let { root.put("name", it) }
                when (background) {
                    Background.Songs -> Unit
                    is Background.Color -> root.put("color", background.argb)
                    is Background.Photo -> root.put("photo", background.fileName)
                }
                val list = root.putArray("stickers")
                stickers.forEach {
                    list.addObject().put("emoji", it.emoji).put("x", it.x).put("y", it.y).put("size", it.size).put("rotation", it.rotation)
                }
            },
        )
    }

    companion object {
        /** How a folder looks until you change it. */
        fun first(folderId: String) = when (folderId) {
            OwnLibraries.FAVOURITES -> FolderLook(stickers = listOf(Sticker("❤️", x = 0.8f, y = 0.8f, size = 0.32f)))
            MusicLibrary.ARTISTS -> FolderLook(stickers = listOf(Sticker("🎤", x = 0.8f, y = 0.8f, size = 0.32f)))
            else -> FolderLook()
        }

        internal fun parse(json: String): FolderLook? = try {
            val root = ObjectMapper().readTree(json)
            FolderLook(
                name = root.path("name").textValue(),
                background = when {
                    root.has("color") -> Background.Color(root.path("color").asInt())
                    root.has("photo") -> Background.Photo(root.path("photo").asText())
                    else -> Background.Songs
                },
                stickers = root.path("stickers").map {
                    Sticker(it.path("emoji").asText(), it.number("x"), it.number("y"), it.number("size"), it.number("rotation"))
                },
            )
        } catch (_: JacksonException) {
            null
        }

        private fun JsonNode.number(name: String) = path(name).floatValue()
    }
}

/** Keeps folder names, covers and stickers on the phone. */
class FolderLooks(private val context: Context) {
    private val prefs = context.getSharedPreferences("looks", Context.MODE_PRIVATE)
    private val photos = File(context.filesDir, "covers")
    private val _all = MutableStateFlow(
        prefs.all.mapNotNull { (id, json) -> FolderLook.parse(json as? String ?: "")?.let { id to it } }.toMap(),
    )

    /** By folder id. */
    val all = _all.asStateFlow()

    fun save(folderId: String, look: FolderLook) {
        prefs.edit().putString(folderId, look.toJson()).apply()
        _all.update { it + (folderId to look) }
        deleteUnusedPhotos()
    }

    fun remove(folderId: String) {
        prefs.edit().remove(folderId).apply()
        _all.update { it - folderId }
        deleteUnusedPhotos()
    }

    fun photo(background: Background.Photo) = File(photos, background.fileName)

    /** Copies a picture, shrunk to cover size, so it still works if the original is deleted. */
    @Throws(IOException::class)
    fun copyPhoto(picture: Uri): Background.Photo {
        val bitmap = try {
            if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, picture)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val scale = PHOTO_SIDE.toFloat() / minOf(info.size.width, info.size.height)
                    if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(context.contentResolver, picture)
            }
        } catch (e: RuntimeException) {
            throw IOException(e)
        }
        photos.mkdirs()
        val name = "${UUID.randomUUID()}.jpg"
        File(photos, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return Background.Photo(name)
    }

    /** Also clears pictures that were picked in the editor but not saved. */
    fun deleteUnusedPhotos() {
        val used = _all.value.values.mapNotNull { (it.background as? Background.Photo)?.fileName }
        photos.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    private companion object {
        const val PHOTO_SIDE = 800
    }
}
