package org.bop.dictation.storage

import android.content.Context

/**
 * Manages user-saved quick phrases and AI agent steering shortcuts,
 * as well as user preferences for voice activity detection auto-commit.
 */
class QuickPhrasesPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bop_quick_phrases", Context.MODE_PRIVATE)

    companion object {
        val DEFAULT_PHRASES = listOf(
            "Yes",
            "Let's do it",
            "Proceed",
            "Looks good",
            "Continue",
            "Commit and push",
            "Run the tests",
            "Explain this"
        )
    }

    var phrases: List<String>
        get() {
            val raw = prefs.getString("saved_phrases", null)
            return if (raw.isNullOrBlank()) {
                DEFAULT_PHRASES
            } else {
                raw.split("\u0000").filter { it.isNotBlank() }
            }
        }
        set(value) {
            val joined = value.filter { it.isNotBlank() }.distinct().joinToString("\u0000")
            prefs.edit().putString("saved_phrases", joined).apply()
        }

    fun addPhrase(phrase: String) {
        val cleaned = phrase.trim()
        if (cleaned.isBlank()) return
        val current = phrases.toMutableList()
        current.remove(cleaned)
        current.add(0, cleaned)
        phrases = current
    }

    fun removePhrase(phrase: String) {
        val current = phrases.toMutableList()
        current.remove(phrase)
        phrases = current
    }

    /**
     * When false (the default), recording continues until the user taps stop or pause.
     * When true, silence endpointing will commit after silenceThresholdMs.
     */
    var autoCommitEnabled: Boolean
        get() = prefs.getBoolean("auto_commit_enabled", false)
        set(value) { prefs.edit().putBoolean("auto_commit_enabled", value).apply() }

    /** Trailing silence threshold in milliseconds before hands-free commit fires. Defaults to a relaxed 2500ms. */
    var silenceThresholdMs: Long
        get() = prefs.getLong("silence_threshold_ms", 2500L)
        set(value) { prefs.edit().putLong("silence_threshold_ms", value).apply() }
}
