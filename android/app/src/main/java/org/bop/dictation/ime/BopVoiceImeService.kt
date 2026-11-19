package org.bop.dictation.ime

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.PopupWindow
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.*
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.text.style.TextOverflow
import org.bop.dictation.models.ModelCatalog
import org.bop.dictation.models.ModelMetadata
import org.bop.dictation.BopApplication
import org.bop.dictation.accessibility.DictationAccessibilityService
import org.bop.dictation.overlay.OverlayLifecycleOwner
import org.bop.dictation.storage.VocabularyMatcher
import org.bop.dictation.storage.VocabularyRepository
import org.bop.dictation.storage.VocabularySuggestion
import org.bop.dictation.ui.design.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import com.google.mlkit.nl.smartreply.SmartReply
import com.google.mlkit.nl.smartreply.SmartReplySuggestionResult
import com.google.mlkit.nl.smartreply.TextMessage

class BopVoiceImeService : InputMethodService() {

    companion object {
        const val UNDO_DURATION_MS = 5_000L
        const val SWIPE_CLEAR_ALL_THRESHOLD_DP = 135f
        const val SWIPE_WORD_STEP_DP = 30f
        const val SWIPE_DEADZONE_DP = 15f

        @Volatile
        var instance: BopVoiceImeService? = null
            private set

        fun calculateCharsForWordDeletion(before: CharSequence, count: Int): Int {
            if (before.isEmpty() || count <= 0) return 0
            var charsToDelete = 0
            var wordsSeen = 0
            for (i in before.indices.reversed()) {
                charsToDelete++
                if (before[i].isWhitespace() && i < before.lastIndex && !before[i + 1].isWhitespace()) {
                    wordsSeen++
                    if (wordsSeen >= count) break
                }
            }
            return charsToDelete
        }

        fun calculateSwipeWordCount(dragDp: Float): Int {
            if (dragDp < SWIPE_DEADZONE_DP || dragDp >= SWIPE_CLEAR_ALL_THRESHOLD_DP) return 0
            return (((dragDp - SWIPE_DEADZONE_DP) / SWIPE_WORD_STEP_DP).toInt() + 1).coerceAtLeast(1)
        }

        fun isClearAllSwipe(dragDp: Float): Boolean {
            return dragDp >= SWIPE_CLEAR_ALL_THRESHOLD_DP
        }
    }

    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private val imeScope = CoroutineScope(Dispatchers.Main + Job())
    private var transcriptionJob: Job? = null

    private var isRecording by mutableStateOf(false)
    private var isPaused by mutableStateOf(false)
    private var isTranscribing by mutableStateOf(false)
    private var isSwitchingModel by mutableStateOf(false)
    private var isModelLoaded by mutableStateOf(false)
    private var interimTranscript by mutableStateOf<String?>(null)
    private var interimTranscriptionJob: Job? = null
    private var activeModelId by mutableStateOf<String?>(null)
    private var quickPhrases by mutableStateOf<List<String>>(emptyList())
    private var lastDictatedTranscript by mutableStateOf<String?>(null)
    private var amplitude by mutableFloatStateOf(0f)
    private var statusMessage by mutableStateOf("Ready to dictate")
    private var setupAction by mutableStateOf<SetupAction?>(null)
    private var isSensitiveField by mutableStateOf(false)
    private var undoAvailable by mutableStateOf(false)
    private var selectionStart = -1
    private var selectionEnd = -1
    private var fieldGeneration = 0
    private var pendingUndo: PendingUndo? = null
    private var undoExpiryJob: Job? = null
    private var recordingEditorKey: String? = null
    private var selectedWordCandidates by mutableStateOf<List<org.bop.dictation.engine.ReplacementCandidate>>(emptyList())
    private var currentSelectedText by mutableStateOf<String?>(null)
    private var isTargetedReplacementRecording by mutableStateOf(false)
    private var selectionCandidatesJob: Job? = null
    private var vocabularySuggestions by mutableStateOf<List<VocabularySuggestion>>(emptyList())
    private var pendingVocabularyText: String? = null
    private var pendingVocabularyStart: Int? = null
    private var pendingVocabularyCursor: Int? = null
    private var pendingVocabularyEditorKey: String? = null
    private var appliedVocabularyTerm by mutableStateOf<Pair<String, String>?>(null)
    private var smartReplySuggestions by mutableStateOf<List<String>>(emptyList())
    private var smartReplyStatus by mutableStateOf<String?>(null)
    private var smartReplyEnabled by mutableStateOf(false)
    private var lastSmartReplyContext: List<String> = emptyList()
    private var smartReplyJob: Job? = null
    private var activeFormattingProfile by mutableStateOf(org.bop.dictation.engine.FormattingProfile.FORMAL)
    private var activeActionChip by mutableStateOf<org.bop.dictation.engine.ActionChipCandidate?>(null)
    private var actionChipExpiryJob: Job? = null
    private var cleanupSuggestion by mutableStateOf<org.bop.dictation.engine.TranscriptCleanupEngine.Suggestion?>(null)
    private data class InsertedTranscriptRange(val text: String, val start: Int, val end: Int, val editorKey: String?)
    private var lastInsertedTranscriptRange: InsertedTranscriptRange? = null
    private val smartReplyClient by lazy { SmartReply.getClient() }

    data class ClipboardEntry(
        val id: String = java.util.UUID.randomUUID().toString(),
        val text: String? = null,
        val uri: android.net.Uri? = null,
        val mimeType: String = if (uri != null) "image/png" else "text/plain",
        val timestamp: Long = System.currentTimeMillis()
    )

    private val clipboardEntries = mutableStateListOf<ClipboardEntry>()
    private var clipChangedListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    private data class PendingUndo(
        val insertedText: String,
        val replacedText: String,
        val fieldGeneration: Int,
        var expectedSelectionStart: Int?,
        var expectedSelectionEnd: Int?,
        var insertedStart: Int?,
        var insertedEnd: Int?,
        var awaitingFirstSelectionUpdate: Boolean
    )

    private enum class SetupAction { MODEL, MICROPHONE, NOTIFICATIONS }

    override fun onCreate() {
        super.onCreate()
        instance = this
        activeModelId = BopApplication.instance.speechEngine.getLoadedModelId()
            ?: getSharedPreferences("speech_model_preferences", MODE_PRIVATE).getString("active_model_id", null)
        isModelLoaded = BopApplication.instance.speechEngine.isModelLoaded
        quickPhrases = BopApplication.instance.quickPhrasesPreferences.phrases
        lifecycleOwner = OverlayLifecycleOwner()
        observeAudioAmplitudes()

        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
            syncClipboard()
        }
        cm?.addPrimaryClipChangedListener(clipChangedListener)
        loadSavedClipboard()
        syncClipboard()

        imeScope.launch {
            DictationAccessibilityService.visibleChatText.collectLatest { visibleText ->
                if (BopApplication.instance.smartReplyPreferences.enabled &&
                    DictationAccessibilityService.isImeVisible && !isSensitiveField
                ) updateSmartReplies(visibleText)
            }
        }
    }

    // A dedicated voice keyboard must always be available. The platform default
    // hides the input view when a hardware keyboard is connected.
    override fun onEvaluateInputViewShown(): Boolean = true

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        syncClipboard()
        val app = BopApplication.instance
        val loaded = app.speechEngine.getLoadedModelId()
        val prefs = getSharedPreferences("speech_model_preferences", MODE_PRIVATE)
        val preferredId = prefs.getString("active_model_id", null)
        if (loaded != null && app.speechEngine.isModelLoaded) {
            // The engine already has a model in memory. Respect an explicit user
            // selection stored in preferences instead of clobbering it with the
            // currently loaded (possibly stale) model id.
            if (preferredId != null && preferredId != loaded) {
                val installed = getInstalledModels()
                val preferredModel = installed.firstOrNull { it.id == preferredId }
                if (preferredModel != null) {
                    activeModelId = preferredId
                    isModelLoaded = true
                    switchModel(preferredModel)
                } else {
                    prefs.edit().putString("active_model_id", loaded).apply()
                    activeModelId = loaded
                    isModelLoaded = true
                }
            } else {
                activeModelId = loaded
                isModelLoaded = true
                if (preferredId == null) {
                    prefs.edit().putString("active_model_id", loaded).apply()
                }
            }
        } else {
            isModelLoaded = false
            activeModelId = preferredId ?: activeModelId
            val installed = getInstalledModels()
            val modelToLoad = installed.firstOrNull { it.id == activeModelId }
                ?: installed.firstOrNull()
            if (modelToLoad != null) {
                switchModel(modelToLoad)
            } else {
                activeModelId = null
                statusMessage = if (installed.isEmpty()) "No model installed" else "Tap to load model"
            }
        }
        DictationAccessibilityService.isImeVisible = true
        DictationAccessibilityService.isSensitiveInput = isSensitiveField
        smartReplyEnabled = BopApplication.instance.smartReplyPreferences.enabled
        if (smartReplyEnabled) {
            if (DictationAccessibilityService.instance == null) {
                smartReplyStatus = "Turn on Bop in Accessibility settings to use replies"
            } else {
                smartReplyStatus = "Looking for visible messages…"
                lastSmartReplyContext = listOf("\u0000refresh")
                updateSmartReplies(emptyList())
                DictationAccessibilityService.instance?.refreshVisibleConversation()
            }
        }
        app.pendingVoiceTranscript?.let { pending ->
            if (recordingEditorKey != null && recordingEditorKey == editorKey(currentInputEditorInfo)) {
                app.pendingVoiceTranscript = null
                insertTranscript(pending)
            } else {
                copyToClipboard(pending)
                app.pendingVoiceTranscript = null
                statusMessage = "Copied. Paste the transcript into your text field"
            }
            app.pendingVoiceFinish = false
            VoiceImeRecordingService.complete(this)
        }
        if (!isRecording && !isPaused && app.recordingStore.hasRecoverableRecording()) {
            VoiceImeRecordingService.recover(this)
            isPaused = true
            statusMessage = "Recording saved · resume or finish"
        } else if (app.audioRecorder.isRecording) {
            isRecording = true
            isPaused = false
            statusMessage = "Listening"
        } else if (app.audioRecorder.isPaused) {
            isRecording = false
            isPaused = true
            statusMessage = "Recording paused"
        }
        if (app.pendingVoiceFinish && isPaused) {
            app.pendingVoiceFinish = false
            stopAndCommitVoice()
        }
        if (!isRecording && !isTranscribing) {
            if (isPaused) return
            statusMessage = if (isSensitiveField) {
                "Dictation is unavailable in password fields"
            } else {
                "Ready to dictate"
            }
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        fieldGeneration++
        clearUndo()
        clearVocabularySuggestions()
        transcriptionJob?.cancel()
        transcriptionJob = null
        selectionStart = attribute?.initialSelStart ?: -1
        selectionEnd = attribute?.initialSelEnd ?: -1
        isSensitiveField = attribute?.inputType?.let(::isPasswordField) == true
        DictationAccessibilityService.isSensitiveInput = isSensitiveField
        if (isSensitiveField) {
            smartReplyJob?.cancel()
            smartReplySuggestions = emptyList()
            smartReplyStatus = null
        }
        setupAction = null
        if (isRecording || isTranscribing) {
            if (isSensitiveField) {
                cancelVoiceCapture("Recording canceled for a sensitive field")
            } else if (isRecording &&
                (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
            ) {
                VoiceImeRecordingService.pause(this)
                isRecording = false
                isPaused = true
                statusMessage = "Recording paused because the text field changed"
            }
        }
        if (!isPaused && !isTranscribing) recordingEditorKey = editorKey(attribute)
        activeFormattingProfile = org.bop.dictation.engine.FormattingProfileManager.resolveDefaultProfile(attribute?.packageName)
        if (isSensitiveField) {
            statusMessage = "Dictation is unavailable in password fields"
        }
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selectionStart = newSelStart
        selectionEnd = newSelEnd

        val hasSelection = newSelStart >= 0 && newSelEnd >= 0 && newSelStart != newSelEnd
        if (hasSelection) {
            val text = runCatching { currentInputConnection?.getSelectedText(0)?.toString()?.trim() }.getOrNull().orEmpty()
            if (text.isNotEmpty() && text.length <= 50 && !text.contains('\n')) {
                currentSelectedText = text
                selectionCandidatesJob?.cancel()
                selectionCandidatesJob = imeScope.launch(Dispatchers.Default) {
                    delay(100)
                    val terms = BopApplication.instance.vocabularyRepository.allTerms()
                    val candidates = org.bop.dictation.engine.WordReplacementEngine.findCandidates(
                        selectedText = text,
                        terms = terms
                    )
                    withContext(Dispatchers.Main) {
                        selectedWordCandidates = candidates
                    }
                }
            } else {
                selectionCandidatesJob?.cancel()
                selectedWordCandidates = emptyList()
                currentSelectedText = null
            }
        } else {
            selectionCandidatesJob?.cancel()
            if (selectedWordCandidates.isNotEmpty() || currentSelectedText != null) {
                selectedWordCandidates = emptyList()
                currentSelectedText = null
            }
        }

        pendingVocabularyCursor?.let { expected ->
            if ((newSelStart != expected || newSelEnd != expected) && vocabularySuggestions.isNotEmpty()) {
                clearVocabularySuggestions()
            }
        }
        lastInsertedTranscriptRange?.let { inserted ->
            if (newSelStart != inserted.end || newSelEnd != inserted.end) cleanupSuggestion = null
        }

        val undo = pendingUndo ?: return
        if (undo.fieldGeneration != fieldGeneration) {
            clearUndo()
        } else if (undo.expectedSelectionStart == null || undo.expectedSelectionEnd == null) {
            if (undo.awaitingFirstSelectionUpdate) {
                undo.expectedSelectionStart = newSelStart
                undo.expectedSelectionEnd = newSelEnd
                undo.insertedEnd = newSelEnd
                undo.insertedStart = newSelEnd - undo.insertedText.length
                undo.awaitingFirstSelectionUpdate = false
            } else if (newSelStart != oldSelStart || newSelEnd != oldSelEnd) {
                clearUndo()
            }
        } else if (newSelStart != undo.expectedSelectionStart || newSelEnd != undo.expectedSelectionEnd) {
            clearUndo()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        dismissModelMenuPopup()
        selectionCandidatesJob?.cancel()
        selectedWordCandidates = emptyList()
        currentSelectedText = null
        isTargetedReplacementRecording = false
        DictationAccessibilityService.isImeVisible = false
        DictationAccessibilityService.isSensitiveInput = false
        DictationAccessibilityService.instance?.clearVisibleConversation()
        smartReplyJob?.cancel()
        smartReplySuggestions = emptyList()
        smartReplyStatus = null
        lastSmartReplyContext = emptyList()
        // Screen-off is an explicit continuation case; other keyboard dismissal pauses capture.
        if (isRecording && (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive) {
            VoiceImeRecordingService.pause(this)
            isRecording = false
            isPaused = true
            statusMessage = "Recording paused · resume or finish"
        }
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        dismissModelMenuPopup()
    }

    private fun updateSmartReplies(visibleText: List<String>) {
        val context = visibleText.takeLast(8)
        if (context == lastSmartReplyContext && smartReplyStatus != "Looking for visible messages…") return
        lastSmartReplyContext = context
        smartReplyJob?.cancel()
        smartReplySuggestions = emptyList()
        if (context.isEmpty()) {
            smartReplyStatus = "Reply suggestions unavailable in this app"
            return
        }
        smartReplyStatus = "Preparing replies…"
        smartReplyJob = imeScope.launch {
            delay(250)
            val messages = context.mapIndexed { index, text ->
                TextMessage.createForRemoteUser(text, System.currentTimeMillis() + index, "visible-chat")
            }
            smartReplyClient.suggestReplies(messages)
                .addOnSuccessListener { result ->
                    if (!isActive) return@addOnSuccessListener
                    if (result.status == SmartReplySuggestionResult.STATUS_SUCCESS) {
                        smartReplySuggestions = result.suggestions.map { it.text }.distinct().take(3)
                        smartReplyStatus = if (smartReplySuggestions.isEmpty()) "No reply suggestions for this message" else null
                    } else {
                        smartReplySuggestions = emptyList()
                        smartReplyStatus = "Reply suggestions unavailable in this app"
                    }
                }
                .addOnFailureListener {
                    if (isActive) {
                        smartReplySuggestions = emptyList()
                        smartReplyStatus = "Reply suggestions unavailable in this app"
                    }
                }
            awaitCancellation()
        }
    }

    private fun insertSmartReply(reply: String) {
        if (isSensitiveField || reply.isBlank()) return
        currentInputConnection?.commitText(reply, 1)
        smartReplySuggestions = emptyList()
        smartReplyStatus = null
    }

    private fun observeAudioAmplitudes() {
        imeScope.launch {
            BopApplication.instance.audioRecorder.amplitudeFlow.collectLatest { amp ->
                amplitude = amp
            }
        }
        imeScope.launch {
            BopApplication.instance.audioRecorder.captureState.collectLatest { captureState ->
                when (captureState) {
                    org.bop.dictation.engine.AudioRecorder.CaptureState.RECORDING -> {
                        isRecording = true
                        isPaused = false
                        if (!isTranscribing) statusMessage = "Listening"
                    }
                    org.bop.dictation.engine.AudioRecorder.CaptureState.PAUSED -> {
                        isRecording = false
                        isPaused = true
                    }
                    org.bop.dictation.engine.AudioRecorder.CaptureState.IDLE -> {
                        if (!isTranscribing) {
                            isRecording = false
                            isPaused = false
                        }
                    }
                }
            }
        }
        imeScope.launch {
            BopApplication.instance.audioRecorder.recordingInterrupted.collectLatest {
                if (isRecording) {
                    isRecording = false
                    isPaused = true
                    BopApplication.instance.recordingStore.pause()
                    VoiceImeRecordingService.pause(this@BopVoiceImeService)
                    statusMessage = "Microphone interrupted · resume or finish"
                }
            }
        }
        imeScope.launch {
            BopApplication.instance.audioRecorder.autoCommitFlow.collectLatest {
                if (isRecording) {
                    stopAndCommitVoice()
                }
            }
        }
    }

    private var modelMenuPopup: PopupWindow? = null

    private fun showModelMenuPopup() {
        if (modelMenuPopup?.isShowing == true) {
            modelMenuPopup?.dismiss()
            modelMenuPopup = null
            return
        }

        val decorView = window?.window?.decorView ?: return
        if (decorView.windowToken == null) {
            android.util.Log.w("BopVoiceIme", "Cannot show model menu popup: window token is null")
            return
        }

        syncClipboard()

        val owner = lifecycleOwner ?: OverlayLifecycleOwner().also { lifecycleOwner = it }
        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                LiquidGlassTheme {
                    BopPopoverMenu(
                        installedModels = getInstalledModels(),
                        activeModelName = getActiveModelName(),
                        activeModelId = activeModelId ?: BopApplication.instance.speechEngine.getLoadedModelId(),
                        clipboardEntries = clipboardEntries,
                        onSelectModel = { model ->
                            dismissModelMenuPopup()
                            switchModel(model)
                        },
                        onPasteText = { text ->
                            dismissModelMenuPopup()
                            pasteClipboardText(text)
                        },
                        onPasteImage = { uri, mimeType ->
                            dismissModelMenuPopup()
                            pasteClipboardImage(uri, mimeType)
                        },
                        onRemoveClipboardItem = { item ->
                            removeClipboardItem(item)
                        },
                        onClearClipboard = {
                            clearAllClipboard()
                        },
                        onOpenSettings = {
                            dismissModelMenuPopup()
                            openApp()
                        },
                        onOpenCatalog = {
                            dismissModelMenuPopup()
                            openModelCatalog()
                        }
                    )
                }
            }
        }

        val container = FrameLayout(this).apply {
            id = android.R.id.content
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            addView(
                composeView,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val popup = PopupWindow(
            container,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            windowLayoutType = WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL
            isClippingEnabled = false
            setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            isOutsideTouchable = true
            isFocusable = true
            elevation = 24f
            setOnDismissListener {
                modelMenuPopup = null
            }
        }
        modelMenuPopup = popup

        val density = resources.displayMetrics.density
        val yOffset = (78 * density).toInt()
        try {
            popup.showAtLocation(decorView, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, yOffset)
            container.rootView?.let { root ->
                root.setViewTreeLifecycleOwner(owner)
                root.setViewTreeSavedStateRegistryOwner(owner)
                root.setViewTreeViewModelStoreOwner(owner)
            }
        } catch (t: Throwable) {
            android.util.Log.e("BopVoiceIme", "Failed to show model menu popup", t)
            modelMenuPopup = null
        }
    }

    private fun dismissModelMenuPopup() {
        modelMenuPopup?.dismiss()
        modelMenuPopup = null
    }

    override fun onCreateInputView(): View {
        val owner = lifecycleOwner ?: OverlayLifecycleOwner().also { lifecycleOwner = it }

        window?.window?.let { win ->
            win.setBackgroundDrawableResource(android.R.color.transparent)
            win.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            win.decorView.setViewTreeLifecycleOwner(owner)
            win.decorView.setViewTreeSavedStateRegistryOwner(owner)
            win.decorView.setViewTreeViewModelStoreOwner(owner)
        }

        return ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)

            setContent {
                LiquidGlassTheme {
                    VoiceKeyboardUi(
                        isRecording = isRecording,
                        isPaused = isPaused,
                        isTranscribing = isTranscribing,
                        isSensitiveField = isSensitiveField,
                        isSwitchingModel = isSwitchingModel,
                        isModelLoaded = isModelLoaded && BopApplication.instance.speechEngine.isModelLoaded,
                        canUndo = undoAvailable,
                        amplitude = amplitude,
                        statusText = statusMessage,
                        interimTranscript = interimTranscript,
                        activeModelName = getActiveModelName(),
                        allCatalogModels = ModelCatalog.ALL_MODELS,
                        installedModels = getInstalledModels(),
                        setupLabel = setupAction?.let {
                            when (it) {
                                SetupAction.MODEL -> "Open speech models"
                                SetupAction.MICROPHONE -> "Open app permissions"
                                SetupAction.NOTIFICATIONS -> "Enable notifications"
                            }
                        },
                        enterAction = enterActionFor(currentInputEditorInfo),
                        vocabularySuggestions = vocabularySuggestions,
                        activeActionChip = activeActionChip,
                        cleanupSuggestion = cleanupSuggestion,
                        appliedVocabularyTerm = appliedVocabularyTerm,
                        selectedWordCandidates = selectedWordCandidates,
                        onWordReplacement = { applyWordReplacement(it) },
                        onWordReplacementAll = { applyWordReplacementAll(it) },
                        smartReplyEnabled = smartReplyEnabled && !isSensitiveField,
                        smartReplyStatus = smartReplyStatus,
                        smartReplySuggestions = smartReplySuggestions,
                        onMicClick = { handleMicToggle() },
                        onPause = { pauseVoiceCapture() },
                        onResume = { resumeVoiceCapture() },
                        onFinish = { stopAndCommitVoice() },
                        onCancel = { cancelVoiceCapture("Dictation cancelled") },
                        onBackspace = {
                            if (currentInputConnection != null) {
                                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                            }
                        },
                        onDeleteWords = { count -> deleteWords(count) },
                        onCursorMove = { delta -> moveCursor(delta) },
                        onPunctuation = { symbol -> insertPunctuation(symbol) },
                        onEnter = { performEditorAction() },
                        onSwitchKeyboard = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                switchToPreviousInputMethod()
                            } else {
                                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                                imm.showInputMethodPicker()
                            }
                        },
                        quickPhrases = quickPhrases,
                        lastDictatedTranscript = lastDictatedTranscript,
                        onInsertQuickPhrase = { insertQuickPhrase(it) },
                        onSaveQuickPhrase = { saveQuickPhrase(it) },
                        onRemoveQuickPhrase = { removeQuickPhrase(it) },
                        onSelectModel = { model -> switchModel(model) },
                        onOpenModelCatalog = { openModelCatalog() },
                        onOpenMenu = { showModelMenuPopup() },
                        onVocabularySuggestion = { applyVocabularySuggestion(it) },
                        onActionChip = { handleActionChip(it) },
                        onCleanupSuggestion = { applyCleanupSuggestion(it) },
                        onSaveVocabularyTerm = { saveAppliedVocabularyTerm() },
                        onSmartReply = { insertSmartReply(it) },
                        onUndo = { undoLastInsertion() },
                        onSetupClick = { openSetupAction() },
                        onDismiss = { requestHideSelf(0) },
                        onPasteClipboard = { pasteClipboard() },
                        onClearAll = { clearAllText() }
                    )
                }
            }
        }
    }

    private fun handleMicToggle() {
        if (isTranscribing) return
        if (isSwitchingModel) {
            statusMessage = "Loading model, please wait…"
            showTransientStatus()
            return
        }
        val app = BopApplication.instance
        if (!app.speechEngine.isModelLoaded) {
            isModelLoaded = false
            val installed = getInstalledModels()
            if (installed.isNotEmpty()) {
                val modelToLoad = installed.firstOrNull { it.id == activeModelId } ?: installed.first()
                statusMessage = "Loading ${modelToLoad.name}…"
                switchModel(modelToLoad)
            } else {
                statusMessage = "Download a speech model in Bop"
                setupAction = SetupAction.MODEL
                showTransientStatus()
                openModelCatalog()
            }
            return
        }
        when {
            isRecording -> stopAndCommitVoice()
            isPaused -> resumeVoiceCapture()
            else -> startVoiceCapture()
        }
    }

    private fun startVoiceCapture() {
        val app = BopApplication.instance
        setupAction = null
        if (isSensitiveField) {
            statusMessage = "Dictation is unavailable in password fields"
            showTransientStatus()
            return
        }
        if (!app.speechEngine.isModelLoaded) {
            isModelLoaded = false
            val installed = getInstalledModels()
            if (installed.isNotEmpty()) {
                val modelToLoad = installed.firstOrNull { it.id == activeModelId } ?: installed.first()
                statusMessage = "Loading ${modelToLoad.name}…"
                switchModel(modelToLoad)
            } else {
                statusMessage = "Download a speech model in Bop"
                setupAction = SetupAction.MODEL
                showTransientStatus()
                openModelCatalog()
            }
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            statusMessage = "Allow recording notifications to continue with the screen off"
            setupAction = SetupAction.NOTIFICATIONS
            showTransientStatus()
            openSetupAction()
            return
        }
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.RECORD_AUDIO
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            statusMessage = "Allow microphone access to dictate"
            setupAction = SetupAction.MICROPHONE
            showTransientStatus()
            openSetupAction()
            return
        }

        try {
            VoiceImeRecordingService.start(this)
            recordingEditorKey = editorKey(currentInputEditorInfo)
            isRecording = true
            isPaused = false
            interimTranscript = null
            startInterimTranscriptionLoop()
            val targetWord = currentSelectedText
            if (!targetWord.isNullOrEmpty()) {
                isTargetedReplacementRecording = true
                statusMessage = "Replacing: '$targetWord'..."
            } else {
                isTargetedReplacementRecording = false
                statusMessage = "Listening"
            }
        } catch (_: Exception) {
            isRecording = false
            isTargetedReplacementRecording = false
            interimTranscriptionJob?.cancel()
            interimTranscriptionJob = null
            interimTranscript = null
            statusMessage = "Microphone unavailable. Check permission and try again"
            showTransientStatus()
        }
    }

    private fun startInterimTranscriptionLoop() {
        interimTranscriptionJob?.cancel()
        interimTranscriptionJob = imeScope.launch(Dispatchers.Default) {
            val app = BopApplication.instance
            // Brief warmup pause so initial ~450ms of audio buffers
            delay(450)
            while (isActive && isRecording) {
                if (!app.speechEngine.isModelLoaded) break
                val samples = app.audioRecorder.getRecordedSamplesSnapshot()
                if (samples.size >= 16000 * 0.4) {
                    try {
                        val result = app.speechEngine.transcribe(samples)
                        val text = result.text.trim()
                        if (text.isNotBlank() && isActive && isRecording) {
                            withContext(Dispatchers.Main) {
                                interimTranscript = text
                            }
                        }
                    } catch (_: Throwable) {
                        // Ignore interim decode exceptions
                    }
                }
                delay(380)
            }
        }
    }

    private fun cancelVoiceCapture(message: String) {
        if (!isRecording && !isPaused) return
        interimTranscriptionJob?.cancel()
        interimTranscriptionJob = null
        interimTranscript = null
        VoiceImeRecordingService.cancel(this)
        isRecording = false
        isPaused = false
        isTargetedReplacementRecording = false
        statusMessage = message
        showTransientStatus()
    }

    private fun pauseVoiceCapture() {
        if (!isRecording) return
        interimTranscriptionJob?.cancel()
        interimTranscriptionJob = null
        VoiceImeRecordingService.pause(this)
        isRecording = false
        isPaused = true
        statusMessage = "Recording paused"
    }

    private fun resumeVoiceCapture() {
        if (!isPaused) return
        VoiceImeRecordingService.resume(this)
        val recorder = BopApplication.instance.audioRecorder
        isRecording = recorder.isRecording
        isPaused = recorder.isPaused
        if (isRecording) {
            startInterimTranscriptionLoop()
        }
        statusMessage = if (isRecording) "Listening" else "Recording saved · resume or finish"
    }

    internal fun onCapturePausedByNotification() {
        interimTranscriptionJob?.cancel()
        interimTranscriptionJob = null
        isRecording = false
        isPaused = true
        statusMessage = "Recording paused"
    }

    internal fun onCaptureResumedByNotification() {
        isRecording = true
        isPaused = false
        startInterimTranscriptionLoop()
        statusMessage = "Listening"
    }

    internal fun onCaptureCanceledByNotification() {
        interimTranscriptionJob?.cancel()
        interimTranscriptionJob = null
        interimTranscript = null
        isRecording = false
        isPaused = false
        isTranscribing = false
        statusMessage = "Recording canceled"
        showTransientStatus()
    }

    internal fun finishCaptureFromNotification() {
        isRecording = false
        isPaused = true
        stopAndCommitVoice()
    }

    private fun showTransientStatus() {
        val message = statusMessage
        imeScope.launch {
            delay(3500)
            if (!isRecording && !isTranscribing && statusMessage == message) {
                setupAction = null
                statusMessage = if (isSensitiveField) {
                    "Dictation is unavailable in password fields"
                } else {
                    "Ready to dictate"
                }
            }
        }
    }

    private fun stopAndCommitVoice() {
        if (!isRecording && !isPaused) return
        interimTranscriptionJob?.cancel()
        interimTranscriptionJob = null
        isRecording = false
        isPaused = false
        isTranscribing = true
        statusMessage = "Transcribing speech"

        transcriptionJob = imeScope.launch {
            val app = BopApplication.instance
            var samples: FloatArray? = null
            try {
                var recordedSamples = app.audioRecorder.stopRecording()
                if (recordedSamples.isEmpty() && app.recordingStore.hasRecoverableRecording()) {
                    val recoveredPcm = app.recordingStore.readRecoverablePcm()
                    if (recoveredPcm != null) {
                        recordedSamples = app.audioRecorder.convertPcm16ToNormalizedFloat(recoveredPcm)
                        recoveredPcm.fill(0)
                    }
                }
                samples = recordedSamples
                if (recordedSamples.isEmpty()) {
                    statusMessage = "No speech was recorded. Tap the mic to try again"
                    VoiceImeRecordingService.complete(this@BopVoiceImeService)
                } else {
                    val result = app.speechEngine.transcribe(recordedSamples)
                    val transcript = result.text.trim()
                    if (transcript.isBlank()) {
                        statusMessage = "No speech detected. Tap the mic to try again"
                        VoiceImeRecordingService.complete(this@BopVoiceImeService)
                    } else {
                        val decisionEngine = if (app.smartVoiceCommandPreferences.enabled) app.decisionEngine else null
                        val parsed = org.bop.dictation.engine.VoiceCommandParser.parse(transcript, decisionEngine)
                        parsed.actionChip?.let { chip ->
                            activeActionChip = chip
                            actionChipExpiryJob?.cancel()
                            actionChipExpiryJob = imeScope.launch {
                                delay(UNDO_DURATION_MS)
                                if (activeActionChip === chip) activeActionChip = null
                            }
                        }
                        val formatted = org.bop.dictation.engine.FormattingProfileManager.applyProfile(parsed.processedText, activeFormattingProfile)
                        when (parsed.action) {
                            org.bop.dictation.engine.VoiceAction.CANCEL_UTTERANCE -> {
                                statusMessage = "Recording discarded"
                                VoiceImeRecordingService.complete(this@BopVoiceImeService)
                            }
                            org.bop.dictation.engine.VoiceAction.UNDO -> {
                                undoLastInsertion()
                                statusMessage = "Undo applied"
                                VoiceImeRecordingService.complete(this@BopVoiceImeService)
                            }
                            org.bop.dictation.engine.VoiceAction.CLEAR_ALL -> {
                                currentInputConnection?.deleteSurroundingText(10000, 10000)
                                statusMessage = "Cleared text"
                                VoiceImeRecordingService.complete(this@BopVoiceImeService)
                            }
                            org.bop.dictation.engine.VoiceAction.SUBMIT -> {
                                if (parsed.processedText.isNotBlank()) {
                                    insertTranscript(formatted)
                                    requestCleanupSuggestion(formatted, app)
                                }
                                performEditorAction()
                                if (!app.pendingVoiceFinish) {
                                    VoiceImeRecordingService.complete(this@BopVoiceImeService)
                                }
                            }
                            org.bop.dictation.engine.VoiceAction.NONE -> {
                                if (parsed.processedText.isNotBlank()) {
                                    insertTranscript(formatted)
                                    requestCleanupSuggestion(formatted, app)
                                }
                                if (!app.pendingVoiceFinish) {
                                    VoiceImeRecordingService.complete(this@BopVoiceImeService)
                                }
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                statusMessage = "Couldn't transcribe this recording. Tap the mic to try again"
                val recoveredPcm = app.recordingStore.readRecoverablePcm()
                if (recoveredPcm != null) {
                    app.audioRecorder.restoreRecording(recoveredPcm, app.recordingStore::append)
                    recoveredPcm.fill(0)
                    isPaused = true
                }
            } finally {
                samples?.fill(0f)
                interimTranscript = null
                isTranscribing = false
                transcriptionJob = null
                showTransientStatus()
            }
        }
    }

    private fun insertTranscript(text: String) {
        val connection = currentInputConnection
        if (isSensitiveField) {
            statusMessage = "Dictation is unavailable in password fields"
            return
        }
        if (!(getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive) {
            BopApplication.instance.pendingVoiceTranscript = text
            BopApplication.instance.pendingVoiceFinish = true
            BopApplication.instance.recordingStore.pause()
            isPaused = true
            statusMessage = "Transcript ready · unlock to insert"
            return
        }
        if (recordingEditorKey != null && recordingEditorKey != editorKey(currentInputEditorInfo)) {
            copyToClipboard(text)
            statusMessage = "Copied. The original text field is no longer active"
            return
        }
        if (connection == null) {
            copyToClipboard(text)
            statusMessage = "Copied. Paste the transcript into your text field"
            return
        }

        val replacedText = runCatching { connection.getSelectedText(0)?.toString().orEmpty() }
            .getOrDefault("")
        val selectionIsNonEmpty = selectionStart >= 0 && selectionEnd >= 0 && selectionStart != selectionEnd
        if (selectionIsNonEmpty && replacedText.isEmpty()) {
            copyToClipboard(text)
            statusMessage = "Couldn't safely replace the selected text. Copied so you can paste it"
            return
        }
        val beforeCursor = runCatching { connection.getTextBeforeCursor(2, 0)?.toString().orEmpty() }
            .getOrDefault("")
        val afterCursor = runCatching { connection.getTextAfterCursor(2, 0)?.toString().orEmpty() }
            .getOrDefault("")
        val formattedCasing = formatSentenceStart(text.trim(), beforeCursor)
        val insertedText = addNeededSeparators(formattedCasing, beforeCursor.lastOrNull(), afterCursor.firstOrNull())
        val extractedSelection = runCatching {
            connection.getExtractedText(ExtractedTextRequest(), 0)
        }.getOrNull()
        val startSelection = selectionStart.takeIf { it >= 0 } ?: extractedSelection?.selectionStart ?: -1
        val endSelection = selectionEnd.takeIf { it >= 0 } ?: extractedSelection?.selectionEnd ?: -1
        val committed = runCatching { connection.commitText(insertedText, 1) }.getOrDefault(false)
        if (!committed) {
            if (isSensitiveField) {
                statusMessage = "Dictation is unavailable in password fields"
            } else {
                copyToClipboard(text)
                statusMessage = "Copied. Paste the transcript into your text field"
            }
            return
        }

        val isTargeted = isTargetedReplacementRecording
        isTargetedReplacementRecording = false

        val insertionStart = if (startSelection >= 0 && endSelection >= 0) {
            minOf(startSelection, endSelection)
        } else (selectionStart - insertedText.length).takeIf { it >= 0 }
        lastInsertedTranscriptRange = insertionStart?.let { start ->
            InsertedTranscriptRange(insertedText, start, start + insertedText.length, editorKey(currentInputEditorInfo))
        }

        installUndo(insertedText, replacedText, startSelection, endSelection)
        val candidates = VocabularyMatcher.findSuggestions(
            text,
            BopApplication.instance.vocabularyRepository.allTerms()
        )
        if (candidates.isNotEmpty()) {
            val insertionStart = if (startSelection >= 0 && endSelection >= 0) {
                minOf(startSelection, endSelection)
            } else startSelection.takeIf { it >= 0 }
                ?: extractedSelection?.selectionStart?.takeIf { it >= 0 }
                ?: (selectionStart - insertedText.length).takeIf { it >= 0 }
            val textOffset = insertedText.indexOf(text).coerceAtLeast(0)
            pendingVocabularyText = insertedText
            pendingVocabularyStart = insertionStart
            pendingVocabularyCursor = insertionStart?.plus(insertedText.length)
                ?: selectionStart.takeIf { it >= 0 }
            pendingVocabularyEditorKey = editorKey(currentInputEditorInfo)
            vocabularySuggestions = candidates.map { candidate ->
                candidate.copy(start = candidate.start + textOffset, end = candidate.end + textOffset)
            }
        } else {
            clearVocabularySuggestions()
        }
        appliedVocabularyTerm = if (isTargeted && replacedText.isNotBlank()) {
            insertedText.trim() to replacedText.trim()
        } else {
            null
        }
        lastDictatedTranscript = text.trim()
        statusMessage = if (isTargeted && replacedText.isNotBlank()) {
            "Replaced '$replacedText' with '$insertedText'"
        } else {
            "Text added"
        }
    }

    private fun requestCleanupSuggestion(text: String, app: BopApplication) {
        if (text.isBlank()) return
        val inserted = lastInsertedTranscriptRange ?: return
        imeScope.launch {
            val suggestion = org.bop.dictation.engine.TranscriptCleanupEngine.suggest(
                text,
                app.vocabularyRepository.allTerms()
            ) ?: return@launch
            val connection = currentInputConnection ?: return@launch
            if (inserted.editorKey != editorKey(currentInputEditorInfo) ||
                selectionStart != inserted.end || selectionEnd != inserted.end
            ) return@launch
            val current = runCatching { connection.getTextBeforeCursor(inserted.text.length, 0)?.toString().orEmpty() }
                .getOrDefault("")
            if (!current.endsWith(inserted.text)) return@launch
            val leadingSpace = inserted.text.takeWhile(Char::isWhitespace)
            val trailingSpace = inserted.text.takeLastWhile(Char::isWhitespace)
            cleanupSuggestion = suggestion.copy(
                original = inserted.text,
                replacement = leadingSpace + suggestion.replacement.trim() + trailingSpace
            )
        }
    }

    private fun applyCleanupSuggestion(suggestion: org.bop.dictation.engine.TranscriptCleanupEngine.Suggestion) {
        val connection = currentInputConnection ?: return
        val inserted = lastInsertedTranscriptRange ?: return
        if (inserted.editorKey != editorKey(currentInputEditorInfo) ||
            selectionStart != inserted.end || selectionEnd != inserted.end
        ) {
            cleanupSuggestion = null
            return
        }
        val current = runCatching { connection.getTextBeforeCursor(inserted.text.length, 0)?.toString().orEmpty() }
            .getOrDefault("")
        if (!current.endsWith(inserted.text)) {
            cleanupSuggestion = null
            return
        }
        val selected = runCatching { connection.setSelection(inserted.start, inserted.end) }.getOrDefault(false)
        val applied = selected && runCatching { connection.commitText(suggestion.replacement, 1) }.getOrDefault(false)
        cleanupSuggestion = null
        if (applied) {
            installUndo(suggestion.replacement, inserted.text, inserted.start, inserted.end)
            lastInsertedTranscriptRange = inserted.copy(
                text = suggestion.replacement,
                end = inserted.start + suggestion.replacement.length
            )
            statusMessage = "Cleanup applied"
        } else {
            statusMessage = "That cleanup suggestion is no longer available"
        }
        showTransientStatus()
    }

    private fun applyVocabularySuggestion(suggestion: VocabularySuggestion) {
        val connection = currentInputConnection ?: return clearVocabularySuggestions()
        val inserted = pendingVocabularyText ?: return clearVocabularySuggestions()
        val start = pendingVocabularyStart ?: return clearVocabularySuggestions()
        val expectedCursor = pendingVocabularyCursor
        if (pendingVocabularyEditorKey != editorKey(currentInputEditorInfo) ||
            expectedCursor == null || selectionStart != expectedCursor || selectionEnd != expectedCursor
        ) return clearVocabularySuggestions()

        val current = runCatching { connection.getTextBeforeCursor(inserted.length, 0)?.toString().orEmpty() }
            .getOrDefault("")
        if (!current.endsWith(inserted)) return clearVocabularySuggestions()

        val phraseStart = start + suggestion.start
        val phraseEnd = start + suggestion.end
        val selected = runCatching { connection.setSelection(phraseStart, phraseEnd) }.getOrDefault(false)
        val replaced = if (selected) runCatching {
            connection.commitText(suggestion.replacement, 1)
        }.getOrDefault(false) else false
        if (!replaced) {
            clearVocabularySuggestions()
            statusMessage = "That correction is no longer available"
            return
        }
        installUndo(suggestion.replacement, suggestion.matchedText, phraseStart, phraseEnd)
        appliedVocabularyTerm = suggestion.replacement to suggestion.matchedText
        clearVocabularySuggestions(keepApplied = true)
        statusMessage = "Changed to ${suggestion.replacement}"
    }

    private fun saveAppliedVocabularyTerm() {
        val pair = appliedVocabularyTerm ?: return
        BopApplication.instance.vocabularyRepository.addPersonalTerm(pair.first, listOf(pair.second))
        appliedVocabularyTerm = null
        statusMessage = "${pair.first} added to vocabulary"
    }

    private fun applyWordReplacement(candidate: org.bop.dictation.engine.ReplacementCandidate) {
        val connection = currentInputConnection ?: return
        val originalText = currentSelectedText ?: runCatching {
            connection.getSelectedText(0)?.toString()
        }.getOrNull().orEmpty()

        if (originalText.isEmpty()) return

        val replaced = runCatching { connection.commitText(candidate.text, 1) }.getOrDefault(false)
        if (replaced) {
            installUndo(candidate.text, originalText, minOf(selectionStart, selectionEnd), maxOf(selectionStart, selectionEnd))
            appliedVocabularyTerm = candidate.text to originalText
            statusMessage = "Changed to ${candidate.text}"
            selectedWordCandidates = emptyList()
            currentSelectedText = null
        }
    }

    private fun applyWordReplacementAll(candidate: org.bop.dictation.engine.ReplacementCandidate) {
        val connection = currentInputConnection ?: return
        val originalText = currentSelectedText ?: runCatching {
            connection.getSelectedText(0)?.toString()
        }.getOrNull().orEmpty()

        if (originalText.isEmpty()) return

        val req = ExtractedTextRequest()
        val extracted = runCatching { connection.getExtractedText(req, 0) }.getOrNull()
        val fullText = extracted?.text?.toString() ?: ""

        if (fullText.isEmpty()) {
            applyWordReplacement(candidate)
            return
        }

        val (newText, count) = org.bop.dictation.engine.WordReplacementEngine.replaceAllOccurrences(
            fullText = fullText,
            targetWord = originalText,
            replacement = candidate.text
        )

        if (count > 0) {
            runCatching {
                connection.setSelection(0, fullText.length)
                connection.commitText(newText, 1)
            }
            appliedVocabularyTerm = candidate.text to originalText
            statusMessage = "Replaced $count occurrences with ${candidate.text}"
            selectedWordCandidates = emptyList()
            currentSelectedText = null
        } else {
            applyWordReplacement(candidate)
        }
    }

    private fun clearVocabularySuggestions(keepApplied: Boolean = false) {
        vocabularySuggestions = emptyList()
        pendingVocabularyText = null
        pendingVocabularyStart = null
        pendingVocabularyCursor = null
        pendingVocabularyEditorKey = null
        if (!keepApplied) appliedVocabularyTerm = null
    }

    private fun installUndo(
        insertedText: String,
        replacedText: String,
        cursorBeforeStart: Int,
        cursorBeforeEnd: Int
    ) {
        clearUndo()
        val expectedCursor = if (cursorBeforeStart >= 0 && cursorBeforeEnd >= 0) {
            maxOf(cursorBeforeStart, cursorBeforeEnd) + insertedText.length
        } else null
        val insertedStart = if (cursorBeforeStart >= 0 && cursorBeforeEnd >= 0) {
            minOf(cursorBeforeStart, cursorBeforeEnd)
        } else null
        val undo = PendingUndo(
            insertedText = insertedText,
            replacedText = replacedText,
            fieldGeneration = fieldGeneration,
            expectedSelectionStart = expectedCursor,
            expectedSelectionEnd = expectedCursor,
            insertedStart = insertedStart,
            insertedEnd = expectedCursor,
            awaitingFirstSelectionUpdate = expectedCursor == null
        )
        if (expectedCursor != null) {
            selectionStart = expectedCursor
            selectionEnd = expectedCursor
        }
        pendingUndo = undo
        undoAvailable = true
        undoExpiryJob = imeScope.launch {
            delay(UNDO_DURATION_MS)
            if (pendingUndo === undo) clearUndo()
        }
    }

    private fun undoLastInsertion() {
        val undo = pendingUndo ?: return
        val connection = currentInputConnection
        if (connection == null || undo.fieldGeneration != fieldGeneration) {
            clearUndo()
            statusMessage = "Undo is no longer available"
            showTransientStatus()
            return
        }
        val textBeforeCursor = runCatching {
            connection.getTextBeforeCursor(undo.insertedText.length, 0)?.toString().orEmpty()
        }.getOrDefault("")
        if (undo.expectedSelectionStart == null || undo.expectedSelectionEnd == null ||
            selectionStart != undo.expectedSelectionStart || selectionEnd != undo.expectedSelectionEnd ||
            !textBeforeCursor.endsWith(undo.insertedText)
        ) {
            clearUndo()
            statusMessage = "Undo is no longer available"
            showTransientStatus()
            return
        }

        val start = undo.insertedStart
        val end = undo.insertedEnd
        val restored = if (start != null && end != null) {
            val selected = runCatching { connection.setSelection(start, end) }.getOrDefault(false)
            selected && runCatching { connection.commitText(undo.replacedText, 1) }.getOrDefault(false)
        } else false
        clearUndo()
        statusMessage = if (restored) "Dictation undone" else "Undo is no longer available"
        showTransientStatus()
    }

    private fun clearUndo() {
        undoExpiryJob?.cancel()
        undoExpiryJob = null
        pendingUndo = null
        undoAvailable = false
        actionChipExpiryJob?.cancel()
        actionChipExpiryJob = null
        activeActionChip = null
    }

    private fun handleActionChip(chip: org.bop.dictation.engine.ActionChipCandidate) {
        activeActionChip = null
        actionChipExpiryJob?.cancel()
        when (chip.action) {
            org.bop.dictation.engine.VoiceAction.CANCEL_UTTERANCE -> {
                undoLastInsertion()
                statusMessage = "Recording discarded"
            }
            org.bop.dictation.engine.VoiceAction.UNDO -> {
                undoLastInsertion()
                statusMessage = "Undo applied"
            }
            org.bop.dictation.engine.VoiceAction.CLEAR_ALL -> {
                currentInputConnection?.deleteSurroundingText(10000, 10000)
                statusMessage = "Cleared text"
            }
            org.bop.dictation.engine.VoiceAction.SUBMIT -> {
                performEditorAction()
            }
            else -> Unit
        }
        showTransientStatus()
    }

    private fun openApp() {
        val intent = Intent(this, org.bop.dictation.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { startActivity(intent) }
    }

    private fun openSetupAction() {
        when (setupAction) {
            SetupAction.MICROPHONE -> {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.fromParts("package", packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent) }
            }
            SetupAction.MODEL -> {
                val intent = Intent(this, org.bop.dictation.ui.MainActivity::class.java)
                    .putExtra(org.bop.dictation.ui.MainActivity.EXTRA_INITIAL_DASHBOARD_PAGE, 1)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                runCatching { startActivity(intent) }
            }
            SetupAction.NOTIFICATIONS -> {
                val intent = Intent(this, org.bop.dictation.ui.MainActivity::class.java)
                    .putExtra(org.bop.dictation.ui.MainActivity.EXTRA_REQUEST_NOTIFICATION_PERMISSION, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                runCatching { startActivity(intent) }
            }
            null -> openApp()
        }
    }

    private fun performEditorAction() {
        val connection = currentInputConnection ?: return
        val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
            ?: EditorInfo.IME_ACTION_UNSPECIFIED
        val hasEditorAction = action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED
        if (hasEditorAction) {
            runCatching { connection.performEditorAction(action) }
            return
        }
        sendKeyChar('\n')
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = ClipData.newPlainText("Bop transcript", text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)
    }

    private fun isPasswordField(inputType: Int): Boolean {
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputClass) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun editorKey(info: EditorInfo?): String? = info?.let {
        "${it.packageName}:${it.fieldId}:${it.inputType}"
    }

    private fun getActiveModelName(): String {
        val loadedId = activeModelId ?: BopApplication.instance.speechEngine.getLoadedModelId()
        val model = if (loadedId != null) {
            (ModelCatalog.ALL_MODELS + BopApplication.instance.experimentalModelStore.all())
                .firstOrNull { it.id == loadedId }
        } else {
            val installed = getInstalledModels()
            installed.firstOrNull() ?: ModelCatalog.ALL_MODELS.firstOrNull()
        }
        return model?.name ?: "Speech Model"
    }

    private fun getInstalledModels(): List<ModelMetadata> {
        val app = BopApplication.instance
        return (ModelCatalog.ALL_MODELS + app.experimentalModelStore.all()
            .filter { it.purpose == org.bop.dictation.models.ModelPurpose.SPEECH_RECOGNITION })
            .distinctBy { it.id }
            .filter { app.storageManager.isModelInstalled(it) }
    }

    private fun switchModel(model: ModelMetadata) {
        if (isRecording || isTranscribing || isSwitchingModel) return
        val app = BopApplication.instance
        if (!app.storageManager.isModelInstalled(model)) {
            openModelCatalog()
            return
        }

        isSwitchingModel = true
        statusMessage = "Loading ${model.name}…"
        val previousId = activeModelId
        val previousLoaded = app.speechEngine.isModelLoaded
        imeScope.launch {
            try {
                val modelDir = app.storageManager.getModelDir(model.id)
                app.speechEngine.loadModel(model, modelDir)
                activeModelId = model.id
                getSharedPreferences("speech_model_preferences", MODE_PRIVATE)
                    .edit().putString("active_model_id", model.id).apply()
                isModelLoaded = true
                statusMessage = "Ready (${model.name})"
                setupAction = null
            } catch (t: Throwable) {
                // Restore the previously loaded model so selection doesn't silently revert.
                if (previousLoaded && previousId != null && previousId != model.id) {
                    val previousModel = getInstalledModels().firstOrNull { it.id == previousId }
                    if (previousModel != null) {
                        runCatching {
                            val prevDir = app.storageManager.getModelDir(previousModel.id)
                            app.speechEngine.loadModel(previousModel, prevDir)
                            activeModelId = previousModel.id
                            getSharedPreferences("speech_model_preferences", MODE_PRIVATE)
                                .edit().putString("active_model_id", previousModel.id).apply()
                            isModelLoaded = true
                            statusMessage = "Couldn't load ${model.name}: ${t.message ?: "unknown error"}. Restored ${previousModel.name}."
                        }
                    }
                }
                if (!app.speechEngine.isModelLoaded) {
                    isModelLoaded = false
                    activeModelId = app.speechEngine.getLoadedModelId() ?: activeModelId
                    statusMessage = "Couldn't load ${model.name}: ${t.message ?: "unknown error"}"
                }
            } finally {
                isSwitchingModel = false
                showTransientStatus()
            }
        }
    }

    private fun openModelCatalog() {
        val intent = Intent(this, org.bop.dictation.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("navigate_to", "models")
        }
        startActivity(intent)
    }

    private fun formatSentenceStart(text: String, before: String): String {
        if (text.isEmpty()) return text
        val trimmedBefore = before.trimEnd()
        val isSentenceStart = trimmedBefore.isEmpty() || trimmedBefore.last() in ".?!"
        return if (isSentenceStart && text.first().isLowerCase()) {
            text.replaceFirstChar { it.uppercase() }
        } else {
            text
        }
    }

    private fun moveCursor(deltaChars: Int) {
        val conn = currentInputConnection ?: return
        val extracted = conn.getExtractedText(ExtractedTextRequest(), 0) ?: return
        val newPos = (extracted.selectionStart + deltaChars).coerceIn(0, extracted.text.length)
        conn.setSelection(newPos, newPos)
    }

    private fun deleteWords(count: Int) {
        val conn = currentInputConnection ?: return
        val before = conn.getTextBeforeCursor(200, 0)?.toString().orEmpty()
        val charsToDelete = calculateCharsForWordDeletion(before, count)
        if (charsToDelete > 0) {
            conn.deleteSurroundingText(charsToDelete, 0)
        }
    }

    private fun clearAllText() {
        val conn = currentInputConnection ?: return
        conn.finishComposingText()
        val selected = conn.getSelectedText(0)?.toString().orEmpty()
        if (selected.isNotEmpty()) {
            conn.commitText("", 1)
        }
        val before = conn.getTextBeforeCursor(10000, 0)?.length ?: 0
        val after = conn.getTextAfterCursor(10000, 0)?.length ?: 0
        if (before > 0 || after > 0) {
            conn.deleteSurroundingText(before, after)
        }
        statusMessage = "Cleared all text"
        showTransientStatus()
    }

    private fun insertPunctuation(symbol: String) {
        currentInputConnection?.commitText(symbol, 1)
    }

    private fun insertQuickPhrase(phrase: String) {
        val conn = currentInputConnection ?: return
        val before = conn.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val prefix = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        conn.commitText(prefix + phrase + " ", 1)
        BopApplication.instance.quickPhrasesPreferences.addPhrase(phrase)
        quickPhrases = BopApplication.instance.quickPhrasesPreferences.phrases
    }

    private fun saveQuickPhrase(phrase: String) {
        if (phrase.isBlank()) return
        BopApplication.instance.quickPhrasesPreferences.addPhrase(phrase)
        quickPhrases = BopApplication.instance.quickPhrasesPreferences.phrases
        lastDictatedTranscript = null
        statusMessage = "Saved to quick phrases"
        showTransientStatus()
    }

    private fun removeQuickPhrase(phrase: String) {
        BopApplication.instance.quickPhrasesPreferences.removePhrase(phrase)
        quickPhrases = BopApplication.instance.quickPhrasesPreferences.phrases
    }

    private fun syncClipboard() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return
        if (clip.itemCount == 0) return

        val item = clip.getItemAt(0)
        val uri = item.uri
        val text = item.text?.toString()?.trim()

        val isImage = uri != null && (clip.description?.hasMimeType("image/*") == true || uri.toString().contains("image"))

        if (isImage) {
            val mime = (0 until (clip.description?.mimeTypeCount ?: 0))
                .mapNotNull { clip.description?.getMimeType(it) }
                .firstOrNull { it.startsWith("image/") } ?: "image/png"
            val existingIndex = clipboardEntries.indexOfFirst { it.uri == uri }
            if (existingIndex >= 0) {
                val existing = clipboardEntries.removeAt(existingIndex)
                clipboardEntries.add(0, existing)
            } else {
                clipboardEntries.add(0, ClipboardEntry(uri = uri, mimeType = mime))
            }
        } else if (!text.isNullOrBlank()) {
            val existingIndex = clipboardEntries.indexOfFirst { it.text == text }
            if (existingIndex >= 0) {
                val existing = clipboardEntries.removeAt(existingIndex)
                clipboardEntries.add(0, existing)
            } else {
                clipboardEntries.add(0, ClipboardEntry(text = text))
                saveClipboardTexts()
            }
        }
    }

    private fun loadSavedClipboard() {
        val prefs = getSharedPreferences("bop_clipboard_history", MODE_PRIVATE)
        val savedJson = prefs.getString("saved_texts", null)
        if (!savedJson.isNullOrBlank()) {
            try {
                val jsonArray = org.json.JSONArray(savedJson)
                for (i in 0 until jsonArray.length()) {
                    val str = jsonArray.optString(i)
                    if (str.isNotBlank() && clipboardEntries.none { it.text == str }) {
                        clipboardEntries.add(ClipboardEntry(text = str))
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    private fun saveClipboardTexts() {
        val texts = clipboardEntries.mapNotNull { it.text }.take(20)
        val jsonArray = org.json.JSONArray(texts)
        getSharedPreferences("bop_clipboard_history", MODE_PRIVATE)
            .edit()
            .putString("saved_texts", jsonArray.toString())
            .apply()
    }

    private fun pasteClipboard() {
        val mostRecent = clipboardEntries.firstOrNull()
        if (mostRecent != null) {
            if (mostRecent.uri != null) {
                pasteClipboardImage(mostRecent.uri, mostRecent.mimeType)
            } else if (!mostRecent.text.isNullOrEmpty()) {
                pasteClipboardText(mostRecent.text)
            }
        } else {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val item = clipboard.primaryClip?.getItemAt(0) ?: return
            val text = item.text?.toString().orEmpty()
            if (text.isNotEmpty()) {
                currentInputConnection?.commitText(text, 1)
            }
        }
    }

    private fun pasteClipboardText(text: String) {
        if (text.isNotEmpty()) {
            currentInputConnection?.commitText(text, 1)
        }
    }

    private fun pasteClipboardImage(uri: android.net.Uri, mimeType: String): Boolean {
        val connection = currentInputConnection ?: return false
        val info = currentInputEditorInfo ?: return false
        val description = ClipDescription("Clipboard Image", arrayOf(mimeType))
        val contentInfo = InputContentInfoCompat(uri, description, null)

        var flags = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            flags = flags or InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
        }

        val success = runCatching {
            InputConnectionCompat.commitContent(connection, info, contentInfo, flags, null)
        }.getOrDefault(false)

        if (!success) {
            statusMessage = "Target app doesn't accept image input"
            showTransientStatus()
        }
        return success
    }

    private fun removeClipboardItem(item: ClipboardEntry) {
        clipboardEntries.remove(item)
        saveClipboardTexts()
    }

    private fun clearAllClipboard() {
        clipboardEntries.clear()
        saveClipboardTexts()
    }

    private fun enterActionFor(info: EditorInfo?): ImeEnterAction {
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_UNSPECIFIED
        return when (action) {
            EditorInfo.IME_ACTION_GO -> ImeEnterAction(action, "Go", ImeEnterIcon.GO)
            EditorInfo.IME_ACTION_SEARCH -> ImeEnterAction(action, "Search", ImeEnterIcon.SEARCH)
            EditorInfo.IME_ACTION_SEND -> ImeEnterAction(action, "Send", ImeEnterIcon.SEND)
            EditorInfo.IME_ACTION_NEXT -> ImeEnterAction(action, "Next", ImeEnterIcon.NEXT)
            EditorInfo.IME_ACTION_PREVIOUS -> ImeEnterAction(action, "Previous", ImeEnterIcon.PREVIOUS)
            EditorInfo.IME_ACTION_DONE -> ImeEnterAction(action, "Done", ImeEnterIcon.DONE)
            else -> ImeEnterAction(null, "Insert line break", ImeEnterIcon.RETURN)
        }
    }

    private fun addNeededSeparators(text: String, before: Char?, after: Char?): String {
        if (text.isEmpty()) return text
        val prefix = if (needsWordSeparator(before, text.first())) " " else ""
        val suffix = when {
            after == null -> if (text.last().isWhitespace()) "" else " "
            needsWordSeparator(text.last(), after) -> " "
            else -> ""
        }
        return prefix + text + suffix
    }

    private fun needsWordSeparator(left: Char?, right: Char): Boolean {
        if (left == null || left.isWhitespace() || right.isWhitespace()) return false
        val rightOpensQuotedText = right in "([{\"'`"
        if (left.isLetterOrDigit() && (right.isLetterOrDigit() || rightOpensQuotedText)) return true
        return left in ".,!?:;)]}\"'`" && right.isLetterOrDigit()
    }

    override fun onDestroy() {
        super.onDestroy()
        dismissModelMenuPopup()
        clipChangedListener?.let {
            val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.removePrimaryClipChangedListener(it)
        }
        if (isRecording && (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive) {
            runCatching { VoiceImeRecordingService.pause(this) }
        }
        if (instance == this) instance = null
        transcriptionJob?.cancel()
        clearUndo()
        imeScope.cancel()
        lifecycleOwner?.destroy()
    }

}

private data class ImeEnterAction(
    val action: Int?,
    val label: String,
    val icon: ImeEnterIcon
)

private enum class ImeEnterIcon { GO, SEARCH, SEND, NEXT, PREVIOUS, DONE, RETURN }

@Composable
private fun FluidAudioWave(
    amplitude: Float,
    modifier: Modifier = Modifier,
    color: Color? = null
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wavePhase")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * Math.PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phaseAnim"
    )
    val secondaryPhase by infiniteTransition.animateFloat(
        initialValue = 2f * Math.PI.toFloat(),
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "secPhaseAnim"
    )

    val animatedAmp by animateFloatAsState(
        targetValue = amplitude.coerceIn(0.14f, 1f),
        animationSpec = tween(90, easing = FastOutSlowInEasing),
        label = "ampAnim"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        val width = size.width
        val height = size.height
        val midY = height / 2f
        val maxWaveHeight = (height * 0.45f) * animatedAmp

        val primaryPath = Path()
        val secondaryPath = Path()
        val step = 3f
        var x = 0f
        primaryPath.moveTo(0f, midY)
        secondaryPath.moveTo(0f, midY)

        while (x <= width) {
            val progress = (x / width).coerceIn(0f, 1f)
            val window = (0.5f * (1f - kotlin.math.cos(2.0 * Math.PI * progress))).toFloat()

            val wave1 = kotlin.math.sin((progress * 3.6 * Math.PI) + phase).toFloat()
            val y1 = midY + (wave1 * maxWaveHeight * window)
            primaryPath.lineTo(x, y1)

            val wave2 = kotlin.math.sin((progress * 2.4 * Math.PI) + secondaryPhase).toFloat()
            val y2 = midY + (wave2 * maxWaveHeight * 0.62f * window)
            secondaryPath.lineTo(x, y2)

            x += step
        }

        val ribbonBrush = if (color != null) {
            Brush.horizontalGradient(listOf(color.copy(alpha = 0.8f), color))
        } else {
            Brush.horizontalGradient(
                listOf(
                    Color(0xFF38BDF8), // Cyan
                    Color(0xFF818CF8), // Indigo
                    Color(0xFFC084FC), // Violet
                    Color(0xFFF472B6)  // Pink
                )
            )
        }

        // Secondary harmonic soft trace
        drawPath(
            path = secondaryPath,
            brush = ribbonBrush,
            alpha = 0.28f,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )
        // Ambient outer glow
        drawPath(
            path = primaryPath,
            brush = ribbonBrush,
            alpha = 0.35f,
            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
        )
        // Center crisp wave ribbon
        drawPath(
            path = primaryPath,
            brush = ribbonBrush,
            alpha = 0.95f,
            style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VoiceKeyboardUi(
    isRecording: Boolean,
    isPaused: Boolean,
    isTranscribing: Boolean,
    isSensitiveField: Boolean,
    isSwitchingModel: Boolean,
    isModelLoaded: Boolean = true,
    canUndo: Boolean,
    amplitude: Float,
    statusText: String,
    interimTranscript: String? = null,
    activeModelName: String,
    allCatalogModels: List<ModelMetadata>,
    installedModels: List<ModelMetadata>,
    setupLabel: String?,
    enterAction: ImeEnterAction,
    quickPhrases: List<String>,
    lastDictatedTranscript: String?,
    onInsertQuickPhrase: (String) -> Unit,
    onSaveQuickPhrase: (String) -> Unit,
    onRemoveQuickPhrase: (String) -> Unit,
    vocabularySuggestions: List<VocabularySuggestion>,
    activeActionChip: org.bop.dictation.engine.ActionChipCandidate? = null,
    cleanupSuggestion: org.bop.dictation.engine.TranscriptCleanupEngine.Suggestion? = null,
    appliedVocabularyTerm: Pair<String, String>?,
    selectedWordCandidates: List<org.bop.dictation.engine.ReplacementCandidate> = emptyList(),
    onWordReplacement: (org.bop.dictation.engine.ReplacementCandidate) -> Unit = {},
    onWordReplacementAll: (org.bop.dictation.engine.ReplacementCandidate) -> Unit = {},
    smartReplyEnabled: Boolean,
    smartReplyStatus: String?,
    smartReplySuggestions: List<String>,
    onMicClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onBackspace: () -> Unit,
    onDeleteWords: (Int) -> Unit,
    onCursorMove: (Int) -> Unit,
    onPunctuation: (String) -> Unit,
    onEnter: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    onSelectModel: (ModelMetadata) -> Unit,
    onOpenModelCatalog: () -> Unit,
    onOpenMenu: () -> Unit,
    onVocabularySuggestion: (VocabularySuggestion) -> Unit,
    onActionChip: (org.bop.dictation.engine.ActionChipCandidate) -> Unit = {},
    onCleanupSuggestion: (org.bop.dictation.engine.TranscriptCleanupEngine.Suggestion) -> Unit = {},
    onSaveVocabularyTerm: () -> Unit,
    onSmartReply: (String) -> Unit,
    onUndo: () -> Unit,
    onSetupClick: () -> Unit,
    onDismiss: () -> Unit,
    onPasteClipboard: () -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {

    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    var isSwipingBackspace by remember { mutableStateOf(false) }
    var isClearAllThresholdMet by remember { mutableStateOf(false) }
    var wordsToDeleteCount by remember { mutableIntStateOf(0) }

    val infiniteTransition = rememberInfiniteTransition(label = "voiceCaptureAura")
    val micAuraScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.34f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "micAuraScale"
    )
    val micAuraAlpha by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "micAuraAlpha"
    )

    val hasSuggestions = !isRecording && (
        selectedWordCandidates.isNotEmpty() ||
        activeActionChip != null ||
        cleanupSuggestion != null ||
        canUndo ||
        appliedVocabularyTerm != null ||
        vocabularySuggestions.isNotEmpty() ||
        smartReplySuggestions.isNotEmpty() ||
        quickPhrases.isNotEmpty() ||
        (lastDictatedTranscript != null && !quickPhrases.contains(lastDictatedTranscript))
    )

    Surface(
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                shape = if (hasSuggestions) RoundedCornerShape(26.dp) else RoundedCornerShape(27.dp),
                color = Color(0xDC1A1D24),
                border = BorderStroke(
                    0.85.dp,
                    Brush.verticalGradient(
                        listOf(
                            Color(0x60FFFFFF),
                            Color(0x18FFFFFF),
                            Color(0x06FFFFFF)
                        )
                    )
                ),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 8.dp,
                        shape = if (hasSuggestions) RoundedCornerShape(26.dp) else RoundedCornerShape(27.dp),
                        ambientColor = Color(0x40000000),
                        spotColor = Color(0x40000000)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = if (hasSuggestions) 6.dp else 0.dp)
                ) {
                    if (hasSuggestions) {
                        // 1. Intelligence & Action Strip (Undo, Smart Replies, Vocabulary, Quick-Phrases)
                        when {
                            activeActionChip != null -> {
                                val chip = activeActionChip
                                Surface(
                                    shape = LiquidGlassShapes.Pill,
                                    color = LiquidGlassColors.AccentWarning.copy(alpha = 0.18f),
                                    border = BorderStroke(0.6.dp, LiquidGlassColors.AccentWarning.copy(alpha = 0.55f)),
                                    modifier = Modifier.padding(horizontal = 14.dp).clip(LiquidGlassShapes.Pill)
                                        .clickable { onActionChip(chip) }
                                ) {
                                    Text(
                                        chip.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFF0F2F6),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            cleanupSuggestion != null -> {
                                val suggestion = cleanupSuggestion
                                Surface(
                                    shape = LiquidGlassShapes.Pill,
                                    color = LiquidGlassColors.AccentPrimary.copy(alpha = 0.16f),
                                    border = BorderStroke(0.6.dp, LiquidGlassColors.AccentPrimary.copy(alpha = 0.5f)),
                                    modifier = Modifier.padding(horizontal = 14.dp).clip(LiquidGlassShapes.Pill)
                                        .clickable { onCleanupSuggestion(suggestion) }
                                ) {
                                    Text(
                                        "Use cleanup: ${suggestion.replacement}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFFF0F2F6),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            selectedWordCandidates.isNotEmpty() -> {
                                val scrollState = rememberScrollState()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .horizontalFadingEdges(scrollState, fadeLength = 24.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(scrollState)
                                            .padding(horizontal = 14.dp)
                                    ) {
                                        Surface(
                                            shape = LiquidGlassShapes.Pill,
                                            color = LiquidGlassColors.AccentPrimary.copy(alpha = 0.18f),
                                            border = BorderStroke(0.6.dp, LiquidGlassColors.AccentPrimary.copy(alpha = 0.45f)),
                                            modifier = Modifier.padding(end = 2.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Bolt,
                                                    contentDescription = null,
                                                    tint = LiquidGlassColors.AccentPrimary,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                                Text(
                                                    "Replace:",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = LiquidGlassColors.AccentPrimary
                                                )
                                            }
                                        }
                                        selectedWordCandidates.forEach { candidate ->
                                            Surface(
                                                shape = LiquidGlassShapes.Pill,
                                                color = Color(0x1CFFFFFF),
                                                border = BorderStroke(0.6.dp, Color(0x2AFFFFFF)),
                                                modifier = Modifier
                                                    .clip(LiquidGlassShapes.Pill)
                                                    .glassPressable()
                                                    .combinedClickable(
                                                        onClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onWordReplacement(candidate)
                                                        },
                                                        onLongClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            onWordReplacementAll(candidate)
                                                        }
                                                    )
                                            ) {
                                                Text(
                                                    candidate.text,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color(0xFFF0F2F6),
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            appliedVocabularyTerm != null -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .padding(horizontal = 14.dp)
                                ) {
                                    Surface(
                                        shape = LiquidGlassShapes.Pill,
                                        color = Color(0x2210B981),
                                        border = BorderStroke(0.6.dp, Color(0x7010B981)),
                                        modifier = Modifier
                                            .clip(LiquidGlassShapes.Pill)
                                            .glassPressable()
                                            .clickable {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSaveVocabularyTerm()
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = Color(0xFF34D399)
                                            )
                                            Text(
                                                "Save '${appliedVocabularyTerm.first}' to vocab",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFFE6FFFA)
                                            )
                                        }
                                    }
                                    Text(
                                        "Auto-corrects future dictation",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF9CA3AF)
                                    )
                                }
                            }
                            canUndo -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .padding(horizontal = 14.dp)
                                ) {
                                    Surface(
                                        shape = LiquidGlassShapes.Pill,
                                        color = LiquidGlassColors.AccentPrimary.copy(alpha = 0.22f),
                                        border = BorderStroke(0.6.dp, LiquidGlassColors.AccentPrimary.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .clip(LiquidGlassShapes.Pill)
                                            .glassPressable()
                                            .clickable {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onUndo()
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.ArrowBack,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = LiquidGlassColors.AccentPrimary
                                            )
                                            Text(
                                                "Undo insertion",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFFF0F4F8)
                                            )
                                        }
                                    }
                                    Text(
                                        "Tap to revert",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF9CA3AF)
                                    )
                                }
                            }
                            vocabularySuggestions.isNotEmpty() -> {
                                val scrollState = rememberScrollState()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .horizontalFadingEdges(scrollState, fadeLength = 24.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(scrollState)
                                            .padding(horizontal = 14.dp)
                                    ) {
                                        vocabularySuggestions.forEach { suggestion ->
                                            Surface(
                                                shape = LiquidGlassShapes.Pill,
                                                color = Color(0x1CFFFFFF),
                                                border = BorderStroke(0.6.dp, Color(0x2AFFFFFF)),
                                                modifier = Modifier
                                                    .clip(LiquidGlassShapes.Pill)
                                                    .glassPressable()
                                                    .combinedClickable(
                                                        onClick = { onVocabularySuggestion(suggestion) },
                                                        onLongClick = onSaveVocabularyTerm
                                                    )
                                            ) {
                                                Text(
                                                    "${suggestion.matchedText} → ${suggestion.replacement}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color(0xFFF0F2F6),
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            else -> {
                                val scrollState = rememberScrollState()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .horizontalFadingEdges(scrollState, fadeLength = 24.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(scrollState)
                                            .padding(horizontal = 14.dp)
                                    ) {
                                        // Smart Reply suggestions
                                        smartReplySuggestions.forEach { reply ->
                                            Surface(
                                                shape = LiquidGlassShapes.Pill,
                                                color = Color(0x22FFFFFF),
                                                border = BorderStroke(0.6.dp, Color(0x30FFFFFF)),
                                                modifier = Modifier
                                                    .clip(LiquidGlassShapes.Pill)
                                                    .glassPressable()
                                                    .clickable {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onSmartReply(reply)
                                                    }
                                            ) {
                                                Text(
                                                    reply,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color(0xFFF3F4F6),
                                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                                )
                                            }
                                        }

                                        if (lastDictatedTranscript != null && !quickPhrases.contains(lastDictatedTranscript)) {
                                            Surface(
                                                shape = LiquidGlassShapes.Pill,
                                                color = Color(0x22F59E0B),
                                                border = BorderStroke(0.6.dp, Color(0x70F59E0B)),
                                                modifier = Modifier
                                                    .clip(LiquidGlassShapes.Pill)
                                                    .glassPressable()
                                                    .clickable {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onSaveQuickPhrase(lastDictatedTranscript)
                                                    }
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Star,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(13.dp),
                                                        tint = Color(0xFFFFD60A)
                                                    )
                                                    Text(
                                                        "Save: " + lastDictatedTranscript.take(20),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Medium,
                                                        color = Color(0xFFFFFBEB)
                                                    )
                                                }
                                            }
                                        }

                                        quickPhrases.forEach { phrase ->
                                            Surface(
                                                shape = LiquidGlassShapes.Pill,
                                                color = Color(0x1CFFFFFF),
                                                border = BorderStroke(0.6.dp, Color(0x2AFFFFFF)),
                                                modifier = Modifier
                                                    .clip(LiquidGlassShapes.Pill)
                                                    .glassPressable()
                                                    .combinedClickable(
                                                        onClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onInsertQuickPhrase(phrase)
                                                        },
                                                        onLongClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            onRemoveQuickPhrase(phrase)
                                                        }
                                                    )
                                            ) {
                                                Text(
                                                    phrase,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color(0xFFF3F4F6),
                                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    // 2. Primary Voice Controls Row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .padding(horizontal = 8.dp)
                    ) {
                    if (isRecording) {
                        // Dedicated clean Cancel button in recording state
                        Surface(
                            shape = CircleShape,
                            color = Color(0x18FFFFFF),
                            border = BorderStroke(0.6.dp, Color(0x28FFFFFF)),
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .glassPressable()
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onCancel()
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Cancel dictation",
                                    tint = Color(0xFFCBD5E1),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        // Left 1: Language / Menu Toggle (Universal Globe Icon Button)
                        Surface(
                            shape = CircleShape,
                            color = Color(0x18FFFFFF),
                            border = BorderStroke(
                                0.6.dp,
                                Color(0x24FFFFFF)
                            ),
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .glassPressable()
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenMenu()
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Language,
                                    contentDescription = "Switch speech model and clipboard",
                                    tint = Color(0xFFF3F4F6),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        // Left 2: Keyboard Switcher
                        Surface(
                            shape = CircleShape,
                            color = Color(0x12FFFFFF),
                            border = BorderStroke(0.5.dp, Color(0x1EFFFFFF)),
                            modifier = Modifier
                                .padding(start = 5.dp)
                                .size(36.dp)
                                .clip(CircleShape)
                                .glassPressable()
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSwitchKeyboard()
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Keyboard,
                                    contentDescription = "Switch keyboard",
                                    tint = Color(0xFFC7CAD4),
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    // Center: "Speak now" / "Listening…" / "Paused" / "Transcribing…" OR Live Delete/Clear Feedback
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                var totalDrag = 0f
                                detectDragGestures(
                                    onDragStart = { totalDrag = 0f },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        totalDrag += dragAmount.x
                                        if (kotlin.math.abs(totalDrag) >= 20f) {
                                            val step = if (totalDrag > 0) 1 else -1
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onCursorMove(step)
                                            totalDrag = 0f
                                        }
                                    }
                                )
                            }
                    ) {
                        when {
                            isSwipingBackspace && isClearAllThresholdMet -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteSweep,
                                        contentDescription = null,
                                        tint = LiquidGlassColors.AccentError,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        "Release to clear all",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = LiquidGlassColors.AccentError
                                    )
                                }
                            }
                            isSwipingBackspace && wordsToDeleteCount > 0 -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = null,
                                        tint = Color(0xFF818CF8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        "Delete $wordsToDeleteCount ${if (wordsToDeleteCount == 1) "word" else "words"}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                            }
                            isTranscribing -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = Color(0xFF38BDF8),
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    val transcribingText = if (!interimTranscript.isNullOrBlank()) {
                                        val trimmed = interimTranscript.trim()
                                        if (trimmed.length > 36) "…" + trimmed.takeLast(34) else trimmed
                                    } else {
                                        "Transcribing…"
                                    }
                                    Text(
                                        transcribingText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            isRecording -> {
                                val recordingTransition = rememberInfiniteTransition(label = "recordingPulse")
                                val dotAlpha by recordingTransition.animateFloat(
                                    initialValue = 0.45f,
                                    targetValue = 1f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(600, easing = FastOutSlowInEasing),
                                        repeatMode = RepeatMode.Reverse
                                    ),
                                    label = "dotAlpha"
                                )
                                val dotScale by recordingTransition.animateFloat(
                                    initialValue = 0.85f,
                                    targetValue = 1.15f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(600, easing = FastOutSlowInEasing),
                                        repeatMode = RepeatMode.Reverse
                                    ),
                                    label = "dotScale"
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .graphicsLayer {
                                                scaleX = dotScale
                                                scaleY = dotScale
                                                alpha = dotAlpha
                                            }
                                            .background(Color(0xFFFF3B30), CircleShape)
                                    )
                                    val listeningText = if (!interimTranscript.isNullOrBlank()) {
                                        val trimmed = interimTranscript.trim()
                                        if (trimmed.length > 55) "…" + trimmed.takeLast(52) else trimmed
                                    } else {
                                        "Listening…"
                                    }
                                    Text(
                                        listeningText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (!interimTranscript.isNullOrBlank()) FontWeight.Normal else FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            isPaused -> {
                                val pausedText = if (!interimTranscript.isNullOrBlank()) {
                                    val trimmed = interimTranscript.trim()
                                    if (trimmed.length > 36) "…" + trimmed.takeLast(34) else trimmed
                                } else {
                                    "Paused"
                                }
                                Text(
                                    pausedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFFA6ABB8),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                            isSwitchingModel -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = LiquidGlassColors.AccentPrimary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        "Loading $activeModelName…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            !isModelLoaded -> {
                                val hasInstalled = installedModels.isNotEmpty()
                                Surface(
                                    shape = LiquidGlassShapes.Pill,
                                    color = Color(0x18FFFFFF),
                                    border = BorderStroke(0.6.dp, Color(0x28FFFFFF)),
                                    modifier = Modifier
                                        .clip(LiquidGlassShapes.Pill)
                                        .glassPressable()
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (hasInstalled) {
                                                onSelectModel(installedModels.first())
                                            } else {
                                                onOpenModelCatalog()
                                            }
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (hasInstalled) Icons.Default.Bolt else Icons.Default.Download,
                                            contentDescription = null,
                                            tint = LiquidGlassColors.AccentSecondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = if (hasInstalled) "Tap to load model" else "Download model",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFF3F4F6),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            statusText.isNotBlank() && statusText != "Ready to dictate" && statusText != "Listening" -> {
                                Text(
                                    statusText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = if (statusText.contains("Failed", ignoreCase = true) || statusText.contains("Error", ignoreCase = true) || statusText.contains("unavailable", ignoreCase = true)) {
                                        LiquidGlassColors.AccentError
                                    } else {
                                        LiquidGlassColors.AccentWarning
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                            else -> {
                                Text(
                                    "Speak now",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFFD2D6E0)
                                )
                            }
                        }
                    }

                    // Right 1: Advanced Gesture Backspace Key (Hold: word-by-word, Swipe: words scrub, Full swipe: clear all)
                    val backspaceBgColor by animateColorAsState(
                        targetValue = when {
                            isSwipingBackspace && isClearAllThresholdMet -> LiquidGlassColors.AccentError.copy(alpha = 0.25f)
                            isSwipingBackspace -> Color(0x30818CF8)
                            else -> Color(0x14FFFFFF)
                        },
                        label = "backspaceBg"
                    )

                    val backspaceBorderColor by animateColorAsState(
                        targetValue = when {
                            isSwipingBackspace && isClearAllThresholdMet -> LiquidGlassColors.AccentError.copy(alpha = 0.6f)
                            isSwipingBackspace -> Color(0x70818CF8)
                            else -> Color(0x1EFFFFFF)
                        },
                        label = "backspaceBorder"
                    )

                    val backspaceIconColor by animateColorAsState(
                        targetValue = when {
                            isSwipingBackspace && isClearAllThresholdMet -> LiquidGlassColors.AccentError
                            isSwipingBackspace -> Color(0xFF818CF8)
                            else -> Color(0xFFC7CAD4)
                        },
                        label = "backspaceIcon"
                    )

                    Surface(
                        shape = CircleShape,
                        color = backspaceBgColor,
                        border = BorderStroke(0.6.dp, backspaceBorderColor),
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .glassPressable()
                            .pointerInput(isRecording) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val downX = down.position.x
                                    var isDrag = false
                                    var holdTriggered = false

                                    // Continuous word-by-word deletion when holding down lightly
                                    val holdJob = coroutineScope.launch {
                                        delay(380)
                                        if (!isDrag) {
                                            holdTriggered = true
                                            while (isActive) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                if (isRecording) {
                                                    onCancel()
                                                    break
                                                } else {
                                                    onDeleteWords(1)
                                                }
                                                delay(200)
                                            }
                                        }
                                    }

                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull() ?: break
                                            if (!change.pressed) {
                                                holdJob.cancel()
                                                if (holdTriggered) {
                                                    // Word-by-word was already performed during hold loop
                                                } else if (isDrag) {
                                                    if (isClearAllThresholdMet) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        if (isRecording) onCancel() else onClearAll()
                                                    } else if (wordsToDeleteCount > 0) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        if (isRecording) onCancel() else onDeleteWords(wordsToDeleteCount)
                                                    }
                                                } else {
                                                    // Light tap: single character deletion (or cancel if recording)
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    if (isRecording) onCancel() else onBackspace()
                                                }
                                                break
                                            }

                                            val dx = change.position.x - downX
                                            if (dx < -16f) {
                                                isDrag = true
                                                holdJob.cancel()
                                                isSwipingBackspace = true
                                                val dragDp = kotlin.math.abs(dx) / density

                                                val clearAllMet = BopVoiceImeService.isClearAllSwipe(dragDp)
                                                if (clearAllMet != isClearAllThresholdMet) {
                                                    isClearAllThresholdMet = clearAllMet
                                                    haptics.performHapticFeedback(
                                                        if (clearAllMet) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
                                                    )
                                                }

                                                val words = BopVoiceImeService.calculateSwipeWordCount(dragDp)
                                                if (words != wordsToDeleteCount && !clearAllMet) {
                                                    wordsToDeleteCount = words
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            } else if (dx >= -8f && isDrag) {
                                                // User dragged back to origin
                                                isDrag = false
                                                isSwipingBackspace = false
                                                isClearAllThresholdMet = false
                                                wordsToDeleteCount = 0
                                            }
                                        }
                                    } finally {
                                        holdJob.cancel()
                                        isSwipingBackspace = false
                                        isClearAllThresholdMet = false
                                        wordsToDeleteCount = 0
                                    }
                                }
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isSwipingBackspace && isClearAllThresholdMet)
                                    Icons.Default.DeleteSweep
                                else
                                    Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = "Delete",
                                tint = backspaceIconColor,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(5.dp))

                    // Right 2: Circular Mic Action Button with Luminous Breathing Halo
                    val micBgColor by animateColorAsState(
                        targetValue = when {
                            isRecording -> LiquidGlassColors.AccentPrimary
                            isPaused -> Color(0xFF454850)
                            isSwitchingModel -> Color(0x22FFFFFF)
                            !isModelLoaded -> Color(0x18FFFFFF)
                            else -> LiquidGlassColors.AccentPrimary.copy(alpha = 0.22f)
                        },
                        label = "micBg"
                    )

                    val micIconColor = when {
                        isRecording -> Color.White
                        isPaused -> LiquidGlassColors.OnGlassSecondary
                        isSwitchingModel -> LiquidGlassColors.OnGlassSecondary
                        !isModelLoaded -> LiquidGlassColors.OnGlassSecondary
                        else -> LiquidGlassColors.AccentPrimary
                    }

                    Box(contentAlignment = Alignment.Center) {
                        if (isRecording) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .graphicsLayer {
                                        scaleX = micAuraScale
                                        scaleY = micAuraScale
                                        alpha = micAuraAlpha
                                    }
                                    .background(Color(0xFFFF3B30), CircleShape)
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = micBgColor,
                            border = BorderStroke(
                                0.85.dp,
                                Brush.verticalGradient(
                                    if (isRecording) {
                                        listOf(Color(0x80FFFFFF), Color(0x30FFFFFF))
                                    } else if (isModelLoaded && !isPaused && !isSwitchingModel) {
                                        listOf(
                                            LiquidGlassColors.AccentPrimary.copy(alpha = 0.72f),
                                            LiquidGlassColors.AccentPrimary.copy(alpha = 0.38f)
                                        )
                                    } else {
                                        listOf(Color(0x55FFFFFF), Color(0x15FFFFFF))
                                    }
                                )
                            ),
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .glassPressable()
                                .combinedClickable(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onMicClick()
                                    },
                                    onLongClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (isRecording) onCancel() else onMicClick()
                                    }
                                )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = when {
                                        isPaused -> Icons.Default.PlayArrow
                                        isSwitchingModel -> Icons.Default.Bolt
                                        !isModelLoaded && installedModels.isEmpty() -> Icons.Default.Download
                                        !isModelLoaded -> Icons.Default.Bolt
                                        else -> Icons.Default.Mic
                                    },
                                    contentDescription = when {
                                        isRecording -> "Stop listening"
                                        isPaused -> "Resume listening"
                                        isSwitchingModel -> "Loading speech model"
                                        !isModelLoaded && installedModels.isEmpty() -> "Download speech model"
                                        !isModelLoaded -> "Load speech model"
                                        else -> "Start listening"
                                    },
                                    tint = micIconColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
}

private data class DisplayModelInfo(
    val title: String,
    val subtitle: String,
    val badge: String,
    val speedBadge: String
)

private fun getDisplayModelInfo(model: ModelMetadata): DisplayModelInfo {
    return when {
        model.id.contains("sense-voice", ignoreCase = true) -> DisplayModelInfo(
            title = "Multilingual",
            subtitle = "5 langs · Auto-detect",
            badge = "AUTO",
            speedBadge = "~40ms"
        )
        model.id.contains("moonshine-tiny", ignoreCase = true) -> DisplayModelInfo(
            title = "English (Speed)",
            subtitle = "Instant dictation",
            badge = "EN",
            speedBadge = "~30ms"
        )
        model.id.contains("moonshine-base", ignoreCase = true) -> DisplayModelInfo(
            title = "English (Pro)",
            subtitle = "High accuracy",
            badge = "EN",
            speedBadge = "~70ms"
        )
        model.id.contains("indicconformer-ml", ignoreCase = true) || model.name.contains("Malayalam", ignoreCase = true) -> DisplayModelInfo(
            title = "Malayalam",
            subtitle = "Native CTC",
            badge = "MA",
            speedBadge = "~90ms"
        )
        model.id.contains("whisper-turbo", ignoreCase = true) -> DisplayModelInfo(
            title = "Whisper Turbo",
            subtitle = "Flagship accuracy",
            badge = "PRO",
            speedBadge = "~400ms"
        )
        model.id.contains("whisper-base", ignoreCase = true) -> DisplayModelInfo(
            title = "Whisper Base",
            subtitle = "Multilingual global",
            badge = "GLOBAL",
            speedBadge = "~180ms"
        )
        else -> {
            val clean = model.name.replace(Regex("\\s*\\(Int8\\)", RegexOption.IGNORE_CASE), "").trim()
            val code = model.languages.firstOrNull()?.take(2)?.uppercase() ?: "EN"
            DisplayModelInfo(
                title = clean,
                subtitle = if (model.languages.size > 1) "${model.languages.size} langs" else (model.languages.firstOrNull() ?: "On-device"),
                badge = if (model.languages.size > 1) "AUTO" else code,
                speedBadge = model.relativeSpeed.ifBlank { "Real-time" }
            )
        }
    }
}

private enum class PopoverTab {
    MODELS,
    CLIPBOARD
}

@Composable
private fun ClipboardImageThumbnail(uri: android.net.Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmapState = produceState<ImageBitmap?>(initialValue = null, uri) {
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val options = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeStream(stream, null, options)?.asImageBitmap()
                }
            }.onSuccess { value = it }
        }
    }

    val bitmap = bitmapState.value
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Clipboard image",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.background(Color(0x20FFFFFF))
        ) {
            Icon(
                Icons.Default.Image,
                contentDescription = null,
                tint = Color(0xFFCBD5E1),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun BopPopoverMenu(
    installedModels: List<ModelMetadata>,
    activeModelName: String,
    activeModelId: String?,
    clipboardEntries: List<BopVoiceImeService.ClipboardEntry>,
    onSelectModel: (ModelMetadata) -> Unit,
    onPasteText: (String) -> Unit,
    onPasteImage: (android.net.Uri, String) -> Unit,
    onRemoveClipboardItem: (BopVoiceImeService.ClipboardEntry) -> Unit,
    onClearClipboard: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCatalog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var currentTab by remember { mutableStateOf(PopoverTab.MODELS) }
    val accent = LiquidGlassColors.AccentPrimary

    val activeModel = remember(activeModelName, activeModelId, installedModels) {
        installedModels.firstOrNull { it.id == activeModelId }
            ?: installedModels.firstOrNull { it.name == activeModelName || it.id == activeModelName }
            ?: installedModels.firstOrNull()
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = Color(0xEA1A1D24),
        border = BorderStroke(
            0.85.dp,
            Brush.verticalGradient(
                listOf(
                    Color(0x60FFFFFF),
                    Color(0x18FFFFFF),
                    Color(0x06FFFFFF)
                )
            )
        ),
        shadowElevation = 14.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .shadow(
                elevation = 14.dp,
                shape = RoundedCornerShape(26.dp),
                ambientColor = Color(0x60000000),
                spotColor = Color(0x60000000)
            )
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            // Header Row: Segmented Tab Selector & Quick Action Icons
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                // Segmented Tabs: [ Models (count) ] [ Clipboard (count) ]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Models Tab
                    Surface(
                        shape = LiquidGlassShapes.Pill,
                        color = if (currentTab == PopoverTab.MODELS) accent.copy(alpha = 0.22f) else Color(0x14FFFFFF),
                        border = BorderStroke(
                            0.6.dp,
                            if (currentTab == PopoverTab.MODELS) accent.copy(alpha = 0.75f) else Color(0x20FFFFFF)
                        ),
                        modifier = Modifier
                            .clip(LiquidGlassShapes.Pill)
                            .glassPressable()
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentTab = PopoverTab.MODELS
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                Icons.Default.Language,
                                contentDescription = null,
                                tint = if (currentTab == PopoverTab.MODELS) accent else Color(0xFFCBD5E1),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                "Models",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (currentTab == PopoverTab.MODELS) FontWeight.Bold else FontWeight.Medium,
                                color = if (currentTab == PopoverTab.MODELS) accent else Color(0xFFCBD5E1)
                            )
                            Surface(
                                shape = CircleShape,
                                color = if (currentTab == PopoverTab.MODELS) accent.copy(alpha = 0.35f) else Color(0x18FFFFFF),
                                modifier = Modifier.size(18.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "${installedModels.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = if (currentTab == PopoverTab.MODELS) accent else Color(0xFFCBD5E1)
                                    )
                                }
                            }
                        }
                    }

                    // Clipboard Tab
                    Surface(
                        shape = LiquidGlassShapes.Pill,
                        color = if (currentTab == PopoverTab.CLIPBOARD) accent.copy(alpha = 0.22f) else Color(0x14FFFFFF),
                        border = BorderStroke(
                            0.6.dp,
                            if (currentTab == PopoverTab.CLIPBOARD) accent.copy(alpha = 0.75f) else Color(0x20FFFFFF)
                        ),
                        modifier = Modifier
                            .clip(LiquidGlassShapes.Pill)
                            .glassPressable()
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentTab = PopoverTab.CLIPBOARD
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                Icons.Default.ContentPaste,
                                contentDescription = null,
                                tint = if (currentTab == PopoverTab.CLIPBOARD) accent else Color(0xFFCBD5E1),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                "Clipboard",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (currentTab == PopoverTab.CLIPBOARD) FontWeight.Bold else FontWeight.Medium,
                                color = if (currentTab == PopoverTab.CLIPBOARD) accent else Color(0xFFCBD5E1)
                            )
                            if (clipboardEntries.isNotEmpty()) {
                                Surface(
                                    shape = CircleShape,
                                    color = if (currentTab == PopoverTab.CLIPBOARD) accent.copy(alpha = 0.35f) else Color(0x18FFFFFF),
                                    modifier = Modifier.size(18.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            "${clipboardEntries.size}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = if (currentTab == PopoverTab.CLIPBOARD) accent else Color(0xFFCBD5E1)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Right action icons
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (currentTab == PopoverTab.MODELS) {
                        var autoCommitEnabled by remember {
                            mutableStateOf(BopApplication.instance.quickPhrasesPreferences.autoCommitEnabled)
                        }

                        // Auto-commit compact chip
                        Surface(
                            shape = LiquidGlassShapes.Pill,
                            color = if (autoCommitEnabled) accent.copy(alpha = 0.22f) else Color(0x14FFFFFF),
                            border = BorderStroke(
                                0.6.dp,
                                if (autoCommitEnabled) accent.copy(alpha = 0.7f) else Color(0x22FFFFFF)
                            ),
                            modifier = Modifier
                                .clip(LiquidGlassShapes.Pill)
                                .glassPressable()
                                .clickable {
                                    val next = !autoCommitEnabled
                                    autoCommitEnabled = next
                                    BopApplication.instance.quickPhrasesPreferences.autoCommitEnabled = next
                                    BopApplication.instance.audioRecorder.vad.isEnabled = next
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    Icons.Default.Timer,
                                    contentDescription = "Auto-commit mode",
                                    tint = if (autoCommitEnabled) accent else Color(0xFF94A3B8),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    if (autoCommitEnabled) "Hands-free" else "Manual",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (autoCommitEnabled) accent else Color(0xFFCBD5E1)
                                )
                            }
                        }
                    } else {
                        // Clear all button for clipboard
                        if (clipboardEntries.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0x12FFFFFF),
                                border = BorderStroke(0.5.dp, Color(0x1EFFFFFF)),
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .glassPressable()
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onClearClipboard()
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.DeleteSweep,
                                        contentDescription = "Clear clipboard",
                                        tint = Color(0xFFCBD5E1),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Settings icon button (Launches Bop Application)
                    Surface(
                        shape = CircleShape,
                        color = Color(0x12FFFFFF),
                        border = BorderStroke(0.5.dp, Color(0x1EFFFFFF)),
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .glassPressable()
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenSettings()
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = "Settings",
                                tint = Color(0xFFCBD5E1),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                color = Color(0x18FFFFFF),
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
            )

            // Content Deck: MODELS vs CLIPBOARD
            Crossfade(targetState = currentTab, label = "popoverTabContent") { tab ->
                when (tab) {
                    PopoverTab.MODELS -> {
                        Column {
                            // Segmented 2-Column Tactile Pill Deck
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (installedModels.isEmpty()) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 16.dp)
                                    ) {
                                        Text(
                                            "No speech models downloaded yet",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF94A3B8)
                                        )
                                    }
                                } else {
                                    installedModels.chunked(2).forEach { rowModels ->
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            rowModels.forEach { model ->
                                                val isSelected = activeModel != null && (model.id == activeModel.id || model.name == activeModel.name)
                                                val info = remember(model.id) { getDisplayModelInfo(model) }

                                                Surface(
                                                    shape = RoundedCornerShape(16.dp),
                                                    color = if (isSelected) accent.copy(alpha = 0.22f) else Color(0x12FFFFFF),
                                                    border = BorderStroke(
                                                        if (isSelected) 1.dp else 0.6.dp,
                                                        if (isSelected) accent.copy(alpha = 0.8f) else Color(0x1EFFFFFF)
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(16.dp))
                                                        .glassPressable()
                                                        .clickable {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onSelectModel(model)
                                                        }
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                                    ) {
                                                        // Card Header: Badge + Active Check / Speed Indicator
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Surface(
                                                                shape = RoundedCornerShape(6.dp),
                                                                color = if (isSelected) accent.copy(alpha = 0.35f) else Color(0x18FFFFFF),
                                                                border = BorderStroke(
                                                                    0.5.dp,
                                                                    if (isSelected) accent.copy(alpha = 0.65f) else Color(0x22FFFFFF)
                                                                )
                                                            ) {
                                                                Text(
                                                                    info.badge,
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                                    fontWeight = FontWeight.Bold,
                                                                    letterSpacing = 0.5.sp,
                                                                    color = if (isSelected) accent else Color(0xFFCBD5E1),
                                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                                )
                                                            }

                                                            if (isSelected) {
                                                                Surface(
                                                                    shape = CircleShape,
                                                                    color = accent,
                                                                    modifier = Modifier.size(18.dp)
                                                                ) {
                                                                    Box(contentAlignment = Alignment.Center) {
                                                                        Icon(
                                                                            Icons.Default.Check,
                                                                            contentDescription = "Active",
                                                                            tint = Color(0xFF0F172A),
                                                                            modifier = Modifier.size(12.dp)
                                                                        )
                                                                    }
                                                                }
                                                            } else {
                                                                Text(
                                                                    info.speedBadge,
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                                    fontWeight = FontWeight.Medium,
                                                                    color = Color(0xFF94A3B8)
                                                                )
                                                            }
                                                        }

                                                        Spacer(Modifier.height(8.dp))

                                                        Text(
                                                            info.title,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.Bold,
                                                            color = Color.White,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )

                                                        Text(
                                                            info.subtitle,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (isSelected) accent.copy(alpha = 0.9f) else Color(0xFF94A3B8),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                            if (rowModels.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = Color(0x18FFFFFF),
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            )

                            // Footer Action: Browse model catalog pill
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = accent.copy(alpha = 0.12f),
                                border = BorderStroke(0.7.dp, accent.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .glassPressable()
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenCatalog()
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Language,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Browse & download models…",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = accent
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    PopoverTab.CLIPBOARD -> {
                        // Rich Clipboard Deck: Text & Image Cards
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (clipboardEntries.isEmpty()) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 28.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.ContentPaste,
                                            contentDescription = null,
                                            tint = Color(0xFF64748B),
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Text(
                                            "Clipboard is empty",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFFCBD5E1)
                                        )
                                        Text(
                                            "Copied text and images appear here as tap-to-paste cards.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF94A3B8),
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 24.dp)
                                        )
                                    }
                                }
                            } else {
                                clipboardEntries.forEach { entry ->
                                    if (entry.uri != null) {
                                        // Image Clipboard Card
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = Color(0x14FFFFFF),
                                            border = BorderStroke(0.6.dp, Color(0x22FFFFFF)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .glassPressable()
                                                .clickable {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onPasteImage(entry.uri, entry.mimeType)
                                                }
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(8.dp)
                                            ) {
                                                ClipboardImageThumbnail(
                                                    uri = entry.uri,
                                                    modifier = Modifier
                                                        .size(54.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Surface(
                                                            shape = RoundedCornerShape(4.dp),
                                                            color = accent.copy(alpha = 0.25f),
                                                            border = BorderStroke(0.5.dp, accent.copy(alpha = 0.5f))
                                                        ) {
                                                            Text(
                                                                entry.mimeType.substringAfter('/').uppercase(),
                                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                                fontWeight = FontWeight.Bold,
                                                                color = accent,
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                        Text(
                                                            "Image clip",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = Color(0xFF94A3B8)
                                                        )
                                                    }
                                                    Spacer(Modifier.height(3.dp))
                                                    Text(
                                                        "Tap to paste into app",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        color = Color.White
                                                    )
                                                }
                                                // Delete button
                                                IconButton(
                                                    onClick = {
                                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onRemoveClipboardItem(entry)
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Close,
                                                        contentDescription = "Remove clip",
                                                        tint = Color(0xFF94A3B8),
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                        }
                                    } else if (!entry.text.isNullOrBlank()) {
                                        // Text Clipboard Card
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = Color(0x14FFFFFF),
                                            border = BorderStroke(0.6.dp, Color(0x22FFFFFF)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .glassPressable()
                                                .clickable {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onPasteText(entry.text)
                                                }
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        Surface(
                                                            shape = RoundedCornerShape(4.dp),
                                                            color = Color(0x1FFFFFFF),
                                                            border = BorderStroke(0.5.dp, Color(0x28FFFFFF))
                                                        ) {
                                                            Text(
                                                                "TEXT",
                                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFFCBD5E1),
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                        Text(
                                                            "${entry.text.length} chars",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            color = Color(0xFF94A3B8)
                                                        )
                                                    }

                                                    IconButton(
                                                        onClick = {
                                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            onRemoveClipboardItem(entry)
                                                        },
                                                        modifier = Modifier.size(24.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Close,
                                                            contentDescription = "Remove clip",
                                                            tint = Color(0xFF94A3B8),
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                }

                                                Spacer(Modifier.height(4.dp))

                                                Text(
                                                    entry.text,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = Color.White,
                                                    maxLines = 3,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionIcon(icon: ImeEnterIcon, label: String, tint: Color) {
    when (icon) {
        ImeEnterIcon.SEND -> Icon(Icons.AutoMirrored.Filled.Send, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        ImeEnterIcon.SEARCH -> Icon(Icons.Default.Search, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        ImeEnterIcon.DONE -> Icon(Icons.Default.Done, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        ImeEnterIcon.GO, ImeEnterIcon.NEXT -> Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        ImeEnterIcon.PREVIOUS -> Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        ImeEnterIcon.RETURN -> Icon(Icons.AutoMirrored.Filled.KeyboardReturn, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun RichModelPickerSheet(
    activeModelName: String,
    allCatalogModels: List<ModelMetadata>,
    installedModels: List<ModelMetadata>,
    onSelectModel: (ModelMetadata) -> Unit,
    onOpenCatalog: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = LiquidGlassColors.SurfaceElevated,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        border = BorderStroke(1.dp, LiquidGlassColors.GlassBorder),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Column {
                    Text(
                        "Speech Models",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = LiquidGlassColors.OnGlassPrimary
                    )
                    Text(
                        "On-device acoustic recognition models",
                        style = MaterialTheme.typography.labelSmall,
                        color = LiquidGlassColors.OnGlassTertiary
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = LiquidGlassColors.OnGlassSecondary, modifier = Modifier.size(18.dp))
                }
            }

            // Scrollable Rich Cards
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                allCatalogModels.forEach { model ->
                    val isInstalled = installedModels.any { it.id == model.id }
                    val isSelected = model.name == activeModelName

                    Surface(
                        shape = LiquidGlassShapes.Lg,
                        color = if (isSelected) LiquidGlassColors.AccentPrimary.copy(alpha = 0.12f) else LiquidGlassColors.SurfaceGlass,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) LiquidGlassColors.AccentPrimary else LiquidGlassColors.GlassBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(LiquidGlassShapes.Lg)
                            .clickable(enabled = isInstalled) { onSelectModel(model) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    model.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = LiquidGlassColors.OnGlassPrimary
                                )
                                if (isSelected) {
                                    Surface(
                                        shape = LiquidGlassShapes.Pill,
                                        color = LiquidGlassColors.AccentPrimary,
                                        modifier = Modifier.padding(start = 6.dp)
                                    ) {
                                        Text(
                                            "ACTIVE",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = LiquidGlassColors.AccentPrimaryOn,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                } else if (!isInstalled) {
                                    Text(
                                        "Not Installed",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LiquidGlassColors.OnGlassTertiary
                                    )
                                }
                            }

                            Spacer(Modifier.height(4.dp))
                            Text(
                                model.languages.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = LiquidGlassColors.OnGlassSecondary
                            )

                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                GlassChip(label = model.architecture.name, variant = GlassChipVariant.Default)
                                GlassChip(label = model.relativeSpeed, variant = GlassChipVariant.Success)
                                Text(
                                    "${model.downloadSizeMb} MB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LiquidGlassColors.OnGlassTertiary,
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Footer Link
            TextButton(
                onClick = onOpenCatalog,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
            ) {
                Text(
                    "+ Manage downloads & catalog in Bop",
                    style = MaterialTheme.typography.labelSmall,
                    color = LiquidGlassColors.AccentPrimary
                )
            }
        }
    }
}
