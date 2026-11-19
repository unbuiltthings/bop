package org.bop.dictation.ime

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.bop.dictation.BopApplication
import org.bop.dictation.engine.AudioRecorder
import org.bop.dictation.storage.EncryptedRecordingStore

class VoiceImeRecordingService : Service() {
    companion object {
        const val ACTION_START = "org.bop.dictation.ime.recording.START"
        const val ACTION_PAUSE = "org.bop.dictation.ime.recording.PAUSE"
        const val ACTION_RESUME = "org.bop.dictation.ime.recording.RESUME"
        const val ACTION_FINISH = "org.bop.dictation.ime.recording.FINISH"
        const val ACTION_CANCEL = "org.bop.dictation.ime.recording.CANCEL"
        const val ACTION_COMPLETE = "org.bop.dictation.ime.recording.COMPLETE"
        const val ACTION_RECOVER = "org.bop.dictation.ime.recording.RECOVER"

        private const val CHANNEL_ID = "voice_ime_recording"
        private const val NOTIFICATION_ID = 2401

        fun start(context: Context) = send(context, ACTION_START)
        fun pause(context: Context) = send(context, ACTION_PAUSE)
        fun resume(context: Context) = send(context, ACTION_RESUME)
        fun finish(context: Context) = send(context, ACTION_FINISH)
        fun cancel(context: Context) = send(context, ACTION_CANCEL)
        fun complete(context: Context) = send(context, ACTION_COMPLETE)
        fun recover(context: Context) = send(context, ACTION_RECOVER)

        private fun send(context: Context, action: String) {
            val intent = Intent(context, VoiceImeRecordingService::class.java).setAction(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val app get() = BopApplication.instance
    private val recorder get() = app.audioRecorder
    private val store get() = app.recordingStore
    private val expiryHandler = Handler(Looper.getMainLooper())
    private val expiryRunnable = Runnable { expirePausedSession() }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        startForegroundCompat(
            buildNotification(action == ACTION_PAUSE || action == ACTION_FINISH || action == ACTION_RECOVER || action == ACTION_CANCEL || action == ACTION_COMPLETE)
        )

        when (action) {
            ACTION_START -> startCapture()
            ACTION_PAUSE -> pauseCapture()
            ACTION_RESUME -> resumeCapture()
            ACTION_FINISH -> finishCapture()
            ACTION_CANCEL -> cancelCapture()
            ACTION_COMPLETE -> completeCapture()
            ACTION_RECOVER -> recoverCapture()
        }
        return START_NOT_STICKY
    }

    private fun startCapture() {
        if (recorder.isRecording) return
        try {
            if (recorder.isPaused) {
                store.resume()
                recorder.resumeRecording()
            } else {
                if (!store.begin()) {
                    val recovered = store.readRecoverablePcm()
                    if (recovered != null) {
                        recorder.restoreRecording(recovered, store::append)
                        recovered.fill(0)
                        store.resume()
                        recorder.resumeRecording()
                    } else {
                        throw IllegalStateException("A previous recording needs recovery")
                    }
                } else {
                    recorder.startRecording(store::append)
                }
            }
            refreshNotification(paused = false)
        } catch (_: Exception) {
            store.pause()
            refreshNotification(paused = true)
        }
    }

    private fun recoverCapture() {
        if (recorder.captureState.value == AudioRecorder.CaptureState.IDLE) {
            val recovered = store.readRecoverablePcm()
            if (recovered != null) {
                recorder.restoreRecording(recovered, store::append)
                recovered.fill(0)
                store.pause()
            }
        }
        refreshNotification(paused = true)
        BopVoiceImeService.instance?.onCapturePausedByNotification()
    }

    private fun pauseCapture() {
        recorder.pauseRecording()
        store.pause()
        refreshNotification(paused = true)
        scheduleExpiry()
        BopVoiceImeService.instance?.onCapturePausedByNotification()
    }

    private fun resumeCapture() {
        try {
            if (!recorder.isPaused && store.hasRecoverableRecording()) {
                val recovered = store.readRecoverablePcm() ?: ByteArray(0)
                recorder.restoreRecording(recovered, store::append)
                recovered.fill(0)
            }
            store.resume()
            recorder.resumeRecording()
            expiryHandler.removeCallbacks(expiryRunnable)
            refreshNotification(paused = false)
            BopVoiceImeService.instance?.onCaptureResumedByNotification()
        } catch (_: Exception) {
            store.pause()
            refreshNotification(paused = true)
        }
    }

    private fun finishCapture() {
        expiryHandler.removeCallbacks(expiryRunnable)
        recorder.pauseRecording()
        store.pause()
        refreshNotification(paused = true)
        val ime = BopVoiceImeService.instance
        if (ime != null) {
            ime.finishCaptureFromNotification()
        } else {
            app.pendingVoiceFinish = true
        }
    }

    private fun cancelCapture() {
        expiryHandler.removeCallbacks(expiryRunnable)
        recorder.cancelRecording()
        store.delete()
        BopVoiceImeService.instance?.onCaptureCanceledByNotification()
        stopForegroundCompat()
        stopSelf()
    }

    private fun completeCapture() {
        expiryHandler.removeCallbacks(expiryRunnable)
        store.delete()
        stopForegroundCompat()
        stopSelf()
    }

    private fun refreshNotification(paused: Boolean) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(paused))
    }

    private fun scheduleExpiry() {
        expiryHandler.removeCallbacks(expiryRunnable)
        expiryHandler.postDelayed(expiryRunnable, EncryptedRecordingStore.RECOVERY_WINDOW_MS)
    }

    private fun expirePausedSession() {
        if (recorder.isPaused) {
            store.expireIfNeeded()
            if (!store.hasRecoverableRecording()) {
                recorder.cancelRecording()
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    private fun buildNotification(paused: Boolean): Notification {
        val title = if (paused) "Dictation paused" else "Bop is listening"
        val body = if (paused) "Your recording is saved temporarily" else "Recording on this device"
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

        if (paused) {
            builder.addAction(0, "Resume", actionPendingIntent(ACTION_RESUME, 1))
            builder.addAction(0, "Finish", actionPendingIntent(ACTION_FINISH, 2))
        } else {
            builder.addAction(0, "Pause", actionPendingIntent(ACTION_PAUSE, 3))
            builder.addAction(0, "Stop", actionPendingIntent(ACTION_FINISH, 2))
        }
        builder.addAction(0, "Cancel", actionPendingIntent(ACTION_CANCEL, 4))
        return builder.build()
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, VoiceImeRecordingService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Voice dictation", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Controls for an active voice keyboard recording"
                    setShowBadge(false)
                }
            )
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
    }

    override fun onDestroy() {
        expiryHandler.removeCallbacks(expiryRunnable)
        if (recorder.isRecording) {
            recorder.pauseRecording()
            store.pause()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
