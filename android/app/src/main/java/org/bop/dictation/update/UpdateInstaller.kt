package org.bop.dictation.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

sealed interface InstallStartResult {
    data object Started : InstallStartResult
    data class Failed(val message: String) : InstallStartResult
}

/**
 * Starts an APK install. PackageInstaller is used first because it survives the activity being
 * backgrounded. If an OEM blocks session installs, we fall back to the classic package-archive
 * intent through a FileProvider.
 */
class UpdateInstaller(private val context: Context) {

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun install(apk: File): InstallStartResult {
        if (!apk.isFile) return InstallStartResult.Failed("The downloaded update is no longer available.")

        var sessionId = -1
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply {
                setAppPackageName(context.packageName)
                setSize(apk.length())
            }
            sessionId = installer.createSession(params)

            installer.openSession(sessionId).use { session ->
                session.openWrite("bop-update.apk", 0L, apk.length()).use { output ->
                    apk.inputStream().use { input -> input.copyTo(output) }
                    session.fsync(output)
                }
                val callback = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, UpdateInstallReceiver::class.java)
                        .setAction(UpdateInstallReceiver.ACTION_STATUS),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag()
                )
                session.commit(callback.intentSender)
            }
            return InstallStartResult.Started
        } catch (t: Throwable) {
            if (sessionId != -1) {
                runCatching { context.packageManager.packageInstaller.abandonSession(sessionId) }
            }
            return fallbackInstall(apk)
                ?: InstallStartResult.Failed(
                    t.message ?: "Android could not start the update installer."
                )
        }
    }

    private fun fallbackInstall(apk: File): InstallStartResult? {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.updates",
                apk
            )
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME_TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            InstallStartResult.Started
        } catch (_: Throwable) {
            null
        }
    }

    private fun mutableFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

    companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
