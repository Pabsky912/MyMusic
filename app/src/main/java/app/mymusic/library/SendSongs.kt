package app.mymusic.library

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.LabeledIntent
import android.net.Uri
import app.mymusic.R

/** Shares songs as files through Android's own share sheet. */
object SendSongs {
    /** Android can't pass much more than this between apps in one go. */
    const val MOST = 500

    private val whatsApps = listOf("com.whatsapp", "com.whatsapp.w4b")
    private const val ONEDRIVE = "com.microsoft.skydrive"

    /** Returns false if the share sheet couldn't be opened. */
    fun send(context: Context, songs: List<Song>): Boolean = try {
        context.startActivity(chooser(context, songs))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    internal fun chooser(context: Context, songs: List<Song>): Intent {
        val type = songs.map { SongFileProvider.typeOf(it.fileName) }.distinct().singleOrNull() ?: "audio/*"
        // WhatsApp renames whatever is announced as audio to "AUD-…", so it gets a second entry that announces a file.
        val asFile = songs.map { SongFileProvider.fileTypeOf(it.fileName) }.distinct().singleOrNull() ?: "*/*"
        val named = whatsApps.firstNotNullOfOrNull { entry(context, songs, it, listOf(asFile, "*/*"), context.getString(R.string.share_whatsapp_named)) }
        // OneDrive was missing from the share sheet on the owner's phone.
        val oneDrive = entry(context, songs, ONEDRIVE, listOf(type, "*/*"), "OneDrive")
        // Android shows two of these at most.
        return Intent.createChooser(intent(songs, type), null).putExtra(Intent.EXTRA_INITIAL_INTENTS, listOfNotNull(named, oneDrive).toTypedArray())
    }

    private fun entry(context: Context, songs: List<Song>, app: String, types: List<String>, label: String): Intent? =
        types.map { intent(songs, it).setPackage(app) }.firstNotNullOfOrNull { intent ->
            intent.resolveActivity(context.packageManager)?.let { LabeledIntent(intent.setComponent(it), app, label, 0) }
        }

    private fun intent(songs: List<Song>, type: String): Intent {
        val uris = ArrayList<Uri>(songs.map { SongFileProvider.uriFor(it) })
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
