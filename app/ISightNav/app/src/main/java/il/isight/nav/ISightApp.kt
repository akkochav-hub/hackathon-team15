package il.isight.nav

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import il.isight.nav.route.RoutesClient
import il.isight.nav.voice.Speaker
import java.security.MessageDigest

/** Holds what the screen and the navigation service share: the voice and the route client. */
class ISightApp : Application() {

    lateinit var speaker: Speaker
        private set

    /** SHA-1 of the certificate that signed this app, e.g. "AB12..." (no colons). */
    val certSha1: String? by lazy { signingSha1() }

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(this)
    }

    fun routes() = RoutesClient(BuildConfig.MAPS_API_KEY, packageName, certSha1)

    /** The same SHA-1 with colons, the way Google Cloud shows it. */
    fun certSha1ForDisplay(): String = certSha1?.chunked(2)?.joinToString(":") ?: "?"

    @Suppress("DEPRECATION")
    private fun signingSha1(): String? = try {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners
        } else {
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        }
        signatures?.firstOrNull()?.toByteArray()?.let { cert ->
            MessageDigest.getInstance("SHA-1").digest(cert).joinToString("") { "%02X".format(it) }
        }
    } catch (e: Exception) {
        null
    }
}
