package app.mymusic.library

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/** An app that needs songs handed over in its own way. */
enum class SendTarget(val label: String, val packageName: String, val asFiles: Boolean) {
    // WhatsApp renames songs it plays in the chat, so there's a choice.
    WHATSAPP("WhatsApp", "com.whatsapp", asFiles = true),
    WHATSAPP_AUDIO("WhatsApp", "com.whatsapp", asFiles = false),
    WHATSAPP_BUSINESS("WhatsApp Business", "com.whatsapp.w4b", asFiles = true),
    WHATSAPP_BUSINESS_AUDIO("WhatsApp Business", "com.whatsapp.w4b", asFiles = false),
    ONEDRIVE("OneDrive", "com.microsoft.skydrive", asFiles = false),
    GOOGLE_DRIVE("Google Drive", "com.google.android.apps.docs", asFiles = false),
}

object SendSongs {
    /** Android can't pass much more than this between apps in one go. */
    const val MOST = 500

    /** The apps on this phone that say they accept these songs. */
    fun targets(context: Context, songs: List<Song>): List<SendTarget> =
        SendTarget.entries.filter { intentFor(context, songs, it) != null }

    /** Returns false if the app couldn't be opened. */
    fun send(context: Context, songs: List<Song>, target: SendTarget?): Boolean = try {
        val intent = if (target == null) Intent.createChooser(intent(songs, "audio/*", asFiles = false), null) else intentFor(context, songs, target)
        intent?.let(context::startActivity) != null
    } catch (_: ActivityNotFoundException) {
        false
    }

    private fun intentFor(context: Context, songs: List<Song>, target: SendTarget): Intent? {
        // Apps differ in which description they accept, so try the most exact first.
        val exact = if (target.asFiles) songs.map { SongFileProvider.typeOf(it.fileName) }.distinct().singleOrNull() else "audio/*"
        val types = listOfNotNull(exact, "*/*")
        return types.map { intent(songs, it, target.asFiles).setPackage(target.packageName) }
            .firstOrNull { it.resolveActivity(context.packageManager) != null }
    }

    private fun intent(songs: List<Song>, type: String, asFiles: Boolean): Intent {
        val uris = ArrayList<Uri>(songs.map { if (asFiles) SongFileProvider.uriFor(it) else it.uri })
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
