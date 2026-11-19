package org.bop.dictation.storage

import android.content.Context

/** Explicit user consent and opt-in for reading visible chat text for local reply suggestions. */
class SmartReplyPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bop_smart_reply", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) { prefs.edit().putBoolean("enabled", value).apply() }

    var consented: Boolean
        get() = prefs.getBoolean("consented", false)
        set(value) { prefs.edit().putBoolean("consented", value).apply() }
}
