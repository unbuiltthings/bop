package org.bop.dictation.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.bop.dictation.BopApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class DictationAccessibilityService : AccessibilityService() {

    companion object {
        var instance: DictationAccessibilityService? = null
            private set

        val isRunning: Boolean
            get() = instance != null

        @Volatile var isImeVisible = false
        @Volatile var isSensitiveInput = false
        private val _visibleChatText = MutableStateFlow<List<String>>(emptyList())
        val visibleChatText: StateFlow<List<String>> = _visibleChatText
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val refreshVisibleText = Runnable { publishVisibleText() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!shouldReadVisibleText()) return
        if (event?.eventType !in setOf(
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                AccessibilityEvent.TYPE_VIEW_SCROLLED
            )) return
        mainHandler.removeCallbacks(refreshVisibleText)
        mainHandler.postDelayed(refreshVisibleText, 180)
    }

    override fun onInterrupt() {
        // Interrupted by system
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
        if (instance == this) {
            instance = null
        }
    }

    /** Called when the keyboard opens so suggestions can refresh without waiting for a UI event. */
    fun refreshVisibleConversation() {
        if (shouldReadVisibleText()) mainHandler.post(refreshVisibleText)
    }

    fun clearVisibleConversation() {
        mainHandler.removeCallbacks(refreshVisibleText)
        _visibleChatText.value = emptyList()
    }

    private fun shouldReadVisibleText(): Boolean =
        isImeVisible && !isSensitiveInput &&
            (getSystemService(POWER_SERVICE) as? PowerManager)?.isInteractive == true &&
            runCatching { BopApplication.instance.smartReplyPreferences.enabled }.getOrDefault(false)

    private fun publishVisibleText() {
        if (!shouldReadVisibleText()) {
            _visibleChatText.value = emptyList()
            return
        }
        val root = rootInActiveWindow
        if (root == null) {
            _visibleChatText.value = emptyList()
            return
        }
        val found = LinkedHashSet<String>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var visited = 0
        while (stack.isNotEmpty() && visited++ < 500) {
            val node = stack.removeLast()
            if (node.isVisibleToUser && !node.isEditable && !node.isPassword) {
                val value = node.text?.toString()?.trim()
                    ?.takeIf { it.length in 2..300 && it.any(Char::isLetterOrDigit) }
                if (value != null) found += value
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(stack::add)
            }
            node.recycle()
        }
        _visibleChatText.value = found.toList().takeLast(12)
    }

    /**
     * Injects transcribed text into the currently focused input field.
     */
    fun injectText(text: String): Boolean {
        if (text.isBlank()) return false

        val rootNode = rootInActiveWindow ?: return fallbackClipboardPaste(text)
        val focusedNode = rootNode.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

        if (focusedNode != null && (focusedNode.isEditable || focusedNode.className?.contains("EditText") == true)) {
            val existingText = focusedNode.text?.toString() ?: ""
            val newText = if (existingText.isNotBlank() && !existingText.endsWith(" ")) {
                "$existingText $text "
            } else {
                "$existingText$text "
            }

            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
            }

            val success = focusedNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            if (success) {
                return true
            }
        }

        // If direct SET_TEXT fails or node is not found, fallback to clipboard paste
        return fallbackClipboardPaste(text)
    }

    private fun fallbackClipboardPaste(text: String): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Bop Dictation", text)
        clipboard.setPrimaryClip(clip)

        val rootNode = rootInActiveWindow
        val focusedNode = rootNode?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focusedNode != null) {
            return focusedNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        return false
    }
}
