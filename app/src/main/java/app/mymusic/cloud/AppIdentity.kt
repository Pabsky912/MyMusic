package app.mymusic.cloud

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import java.security.MessageDigest

/** How Microsoft and Google recognise the owner's copy of Harmony: its package name and a fingerprint of its signing key. */
class AppIdentity(context: Context) {
    val packageName: String = context.packageName
    private val sha1: ByteArray = MessageDigest.getInstance("SHA-1").digest(certificate(context))

    /** As Google writes it. */
    val fingerprint: String = sha1.joinToString(":") { "%02X".format(it) }

    /** As Microsoft writes it. */
    val signatureHash: String = Base64.encodeToString(sha1, Base64.NO_WRAP)

    /** Where Microsoft's page sends you back to. Made the same way as on Microsoft's own site. */
    val returnAddress: String = "$SCHEME://$packageName/${encoded(signatureHash)}"

    private fun certificate(context: Context): ByteArray {
        val manager = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            manager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            manager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        }
        return checkNotNull(signatures).first().toByteArray()
    }

    companion object {
        const val SCHEME = "msauth"
    }
}
