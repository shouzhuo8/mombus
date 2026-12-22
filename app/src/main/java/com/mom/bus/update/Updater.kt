package com.mom.bus.update

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.mom.bus.core.Release
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Downloads a newer version of the app and hands it to the system's installer. */
class Updater(private val activity: Activity) {

    fun currentVersionCode(): Long {
        val info = activity.packageManager.getPackageInfo(activity.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    /** Whether the phone lets this app install packages; on Android 8+ that is granted per app. */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()

    /** Opens the setting where that is granted. */
    fun askToAllowInstalls() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        activity.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")),
        )
    }

    /** Blocking. Downloads the release into the cache and checks that it is the published file. */
    @Throws(IOException::class)
    fun download(release: Release): File {
        val target = File(activity.cacheDir, "update-${release.versionCode}.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = URL(release.url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode} from ${release.url}")
            }
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                    }
                }
            }
        } catch (error: IOException) {
            target.delete()
            throw error
        } finally {
            connection.disconnect()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256.isNotBlank() && !actual.equals(release.sha256, ignoreCase = true)) {
            target.delete()
            throw IOException("the downloaded file is not the published one")
        }
        return target
    }

    /**
     * Hands the file to the system installer, which then asks the user to confirm.
     * The result arrives at [InstallResult].
     */
    @Throws(IOException::class)
    fun install(file: File) {
        val installer = activity.packageManager.packageInstaller
        val session = installer.openSession(installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)))
        try {
            session.openWrite("app.apk", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output) }
            }
            val answer = PendingIntent.getBroadcast(
                activity,
                REQUEST_INSTALL,
                Intent(activity, InstallResult::class.java).setAction(InstallResult.ACTION),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(answer.intentSender)
        } catch (error: Exception) {
            session.abandon()
            throw if (error is IOException) error else IOException(error)
        }
    }

    private companion object {
        const val REQUEST_INSTALL = 2
    }
}

/** Receives what became of the installation: either the system's confirmation dialog, or silence. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) != PackageInstaller.STATUS_PENDING_USER_ACTION) return
        val confirm: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    companion object {
        const val ACTION = "com.mom.bus.INSTALL_RESULT"
    }
}
