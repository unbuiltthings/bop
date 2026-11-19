package org.bop.dictation.engine

import android.icu.text.Transliterator

/** Malayalam-script-to-Roman transliteration using ICU (handles compound forms properly). */
object ManglishTransliterator {
    private val transliterator = Transliterator.getInstance("ml-Latn")

    fun transliterate(text: String): String {
        return transliterator.transliterate(text)
    }
}
