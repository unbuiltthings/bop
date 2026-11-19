package org.bop.dictation.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.bop.dictation.R
import org.bop.dictation.ui.MainActivity

/**
 * Local notifications for background update checks. Notifications are best-effort: if the user
 * hasn't granted POST_NOTIFICATIONS, the in-app card still shows the update.
 */
class UpdateNotifications(private val context: Context) {

    init {
        createChannel()
    }

    fun notifyUpdateAvailable(release: UpdateRelease) {
        show(release, readyToInstall = false)
    }

    fun notifyReadyToInstall(release: UpdateRelease) {
        show(release, readyToInstall = true)
    }

    fun cancel() {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    @SuppressLint("MissingPermission") // Guarded by canPostNotifications().
    private fun show(release: UpdateRelease, readyToInstall: Boolean) {
        if (!canPostNotifications()) return

        val changelog = release.changelog.take(4).joinToString("\n") { "• $it" }
        val title = when {
            readyToInstall && release.mandatory -> "Bop ${release.versionName} is required"
            readyToInstall -> "Bop ${release.versionName} is ready to install"
            release.mandatory -> "Required Bop update ${release.versionName}"
            else -> "Bop ${release.versionName} is available"
        }
        val text = when {
            readyToInstall -> "Tap to finish installing the downloaded update."
            release.mandatory -> "This update includes important fixes. Tap to review it."
            else -> "Tap to review the changelog and download it."
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOf(text, changelog).filter { it.isNotBlank() }.joinToString("\n\n")))
            .setContentIntent(openAppPendingIntent())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setPriority(if (release.mandatory) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

        if (release.mandatory) builder.setOngoing(true)
        if (readyToInstall) builder.addAction(0, "Review & install", openAppPendingIntent())

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }
    }

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_SHOW_UPDATES, true)
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun createChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "App updates",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Tells you when a new Bop build is available or ready to install."
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    private companion object {
        const val CHANNEL_ID = "bop_app_updates"
        const val NOTIFICATION_ID = 4201
        const val REQUEST_CODE = 4201
    }
}
