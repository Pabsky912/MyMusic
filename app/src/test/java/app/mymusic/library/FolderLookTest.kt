package app.mymusic.library

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderLookTest {
    @Test
    fun `a look survives being stored`() {
        val sticker = Sticker("❤️", x = 0.25f, y = 0.8f, size = 0.4f, rotation = -30f)
        listOf(
            FolderLook(),
            FolderLook("Éxitos \"50\"", Background.Color(0xFF1F3A5F.toInt()), listOf(sticker, Sticker("🎸"))),
            FolderLook(null, Background.Photo("a.jpg")),
        ).forEach { assertEquals(it, FolderLook.parse(it.toJson())) }
        assertNull(FolderLook.parse("{broken"))
    }

    @Test
    fun `touching picks the top sticker`() {
        val stickers = listOf(Sticker("a", 0.5f, 0.5f), Sticker("b", 0.55f, 0.5f), Sticker("c", 0.1f, 0.1f, size = 0.12f))
        assertEquals(1, stickerAt(stickers, Offset(0.5f, 0.5f)))
        assertEquals(0, stickerAt(stickers, Offset(0.36f, 0.5f)))
        assertEquals(2, stickerAt(stickers, Offset(0.17f, 0.1f)))
        assertNull(stickerAt(stickers, Offset(0.9f, 0.9f)))
    }
}
