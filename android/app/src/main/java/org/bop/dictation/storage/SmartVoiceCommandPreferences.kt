package org.bop.dictation.storage

import android.content.Context

/** User preference for enabling on-device Calibrated Decision Models for voice command intent classification. */
class SmartVoiceCommandPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bop_smart_voice_commands", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(value) { prefs.edit().putBoolean("enabled", value).apply() }
}
