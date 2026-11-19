package org.bop.dictation.storage

import android.content.Context

/** Optional transliteration from Malayalam script to Roman (Manglish) for transcripts. */
class ManglishPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bop_manglish", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) { prefs.edit().putBoolean("enabled", value).apply() }
}
