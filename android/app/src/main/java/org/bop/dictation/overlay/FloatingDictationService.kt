package org.bop.dictation.overlay

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import org.bop.dictation.BopApplication
import org.bop.dictation.accessibility.DictationAccessibilityService
import org.bop.dictation.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

class FloatingDictationService : Service() {

    private var windowManager: WindowManager? = null
    private var containerView: View? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())

    private var dictationState by mutableStateOf(DictationState.IDLE)
    private var amplitude by mutableFloatStateOf(0f)

    companion object {
        const val ACTION_STOP = "org.bop.dictation.overlay.ACTION_STOP"
        private const val NOTIFICATION_CHANNEL_ID = "bop_overlay_channel"
        private const val NOTIFICATION_ID = 1001
        private const val PREFS_NAME = "bop_overlay_prefs"
        private const val KEY_X = "overlay_x"
        private const val KEY_Y = "overlay_y"

        /** Compose-observable so the dashboard switch reflects the real service state. */
        var isRunning by mutableStateOf(false)
            private set

        fun start(context: Context) {
            try {
                if (!Settings.canDrawOverlays(context)) {
                    Toast.makeText(context, "Grant 'Appear on top' permission first", Toast.LENGTH_LONG).show()
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    context.startActivity(intent)
                    return
                }

                val intent = Intent(context, FloatingDictationService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (t: Throwable) {
                android.util.Log.e("Bop", "Failed to start FloatingDictationService: ${t.message}", t)
            }
        }

        fun stop(context: Context) {
            try {
                isRunning = false
                val intent = Intent(context, FloatingDictationService::class.java)
                context.stopService(intent)
            } catch (t: Throwable) {
                android.util.Log.e("Bop", "Failed to stop FloatingDictationService: ${t.message}", t)
            }
        }

        private fun openApp(context: Context) {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        startForegroundServiceNotification()
        setupOverlayWindow()
        observeAudioAmplitudes()
    }

    private fun startForegroundServiceNotification() {
        val channelId = NOTIFICATION_CHANNEL_ID
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Bop Floating Dictation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the floating dictation pill active"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingDictationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Bop Dictation")
            .setContentText("Tap the floating pill to dictate into any app")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hide pill", stopIntent)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasMicPerm = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED

                val type = if (hasMicPerm) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                startForeground(NOTIFICATION_ID, notification, type)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            android.util.Log.e("Bop", "Error in startForeground: ${t.message}", t)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupOverlayWindow() {
        if (!Settings.canDrawOverlays(this)) {
            android.util.Log.e("Bop", "SYSTEM_ALERT_WINDOW not granted, cannot create overlay")
            stopSelf()
            return
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val savedX = prefs.getInt(KEY_X, -1)
        val savedY = prefs.getInt(KEY_Y, -1)

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        val owner = OverlayLifecycleOwner()
        lifecycleOwner = owner

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)

            setContent {
                FloatingOverlayPill(
                    state = dictationState,
                    amplitude = amplitude,
                    onMicClick = { handleMicAction() },
                    onDismiss = { stopSelf() }
                )
            }
        }

        val container = DraggableOverlayLayout(
            context = this,
            windowManager = windowManager!!,
            layoutParams = layoutParams,
            onClick = { handleMicAction() },
            onPositionChanged = { x, y ->
                prefs.edit().putInt(KEY_X, x).putInt(KEY_Y, y).apply()
            }
        ).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            addView(composeView)
        }

        containerView = container
        try {
            windowManager?.addView(container, layoutParams)
        } catch (t: Throwable) {
            android.util.Log.e("Bop", "Failed to add overlay window to WindowManager: ${t.message}", t)
            stopSelf()
        }
    }

    private fun observeAudioAmplitudes() {
        serviceScope.launch {
            BopApplication.instance.audioRecorder.amplitudeFlow.collectLatest { amp ->
                amplitude = amp
            }
        }
        serviceScope.launch {
            BopApplication.instance.audioRecorder.autoCommitFlow.collectLatest {
                if (dictationState == DictationState.RECORDING) {
                    stopAndTranscribe()
                }
            }
        }
    }

    private fun handleMicAction() {
        when (dictationState) {
            DictationState.IDLE -> startDictation()
            DictationState.RECORDING -> stopAndTranscribe()
            DictationState.TRANSCRIBING -> {
                // Currently processing
            }
            DictationState.SUCCESS -> {
                dictationState = DictationState.IDLE
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun startDictation() {
        val app = BopApplication.instance
        if (!app.speechEngine.isModelLoaded) {
            toast("No model active. Opening Bop…")
            openApp(this)
            return
        }

        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            toast("Microphone permission missing. Opening Bop…")
            openApp(this)
            return
        }

        try {
            app.audioRecorder.startRecording()
            dictationState = DictationState.RECORDING
        } catch (t: Throwable) {
            dictationState = DictationState.IDLE
            toast("Mic unavailable: ${t.message}")
        }
    }

    private fun stopAndTranscribe() {
        dictationState = DictationState.TRANSCRIBING

        serviceScope.launch {
            val app = BopApplication.instance
            val samples = app.audioRecorder.stopRecording()

            if (samples.isEmpty()) {
                dictationState = DictationState.IDLE
                toast("No audio recorded")
                return@launch
            }

            try {
                val result = app.speechEngine.transcribe(samples)
                val text = result.text.trim()

                val parsed = org.bop.dictation.engine.VoiceCommandParser.parse(text)
                if (parsed.action == org.bop.dictation.engine.VoiceAction.CANCEL_UTTERANCE) {
                    dictationState = DictationState.IDLE
                    toast("Discarded")
                    return@launch
                }
                val cleaned = org.bop.dictation.engine.TranscriptCleanupEngine.cleanup(parsed.processedText)
                val targetPkg = DictationAccessibilityService.instance?.rootInActiveWindow?.packageName?.toString()
                val profile = org.bop.dictation.engine.FormattingProfileManager.resolveDefaultProfile(targetPkg)
                val toInject = org.bop.dictation.engine.FormattingProfileManager.applyProfile(cleaned, profile)

                if (toInject.isNotBlank()) {
                    val injected = DictationAccessibilityService.instance?.injectText(toInject) ?: false
                    if (!injected) {
                        copyToClipboard(toInject)
                    }
                    dictationState = DictationState.SUCCESS
                    toast(
                        if (injected) {
                            "Inserted (${result.inferenceTimeMs}ms)"
                        } else {
                            "Copied to clipboard"
                        }
                    )

                    delay(1800)
                    if (dictationState == DictationState.SUCCESS) {
                        dictationState = DictationState.IDLE
                    }
                } else {
                    dictationState = DictationState.IDLE
                    toast("No speech detected")
                }
            } catch (e: Exception) {
                dictationState = DictationState.IDLE
                toast("Dictation failed: ${e.message}")
            }
        }
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Bop Dictation", text))
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        if (dictationState == DictationState.RECORDING) {
            runCatching { BopApplication.instance.audioRecorder.stopRecording() }
        }
        serviceScope.cancel()
        containerView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Exception) {
            }
        }
        lifecycleOwner?.destroy()
    }
}
