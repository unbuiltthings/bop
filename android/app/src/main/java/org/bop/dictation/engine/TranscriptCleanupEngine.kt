package org.bop.dictation.engine

import java.util.Locale
import java.io.File
import org.bop.dictation.models.ModelMetadata
import org.bop.dictation.storage.VocabularyTerm

/**
 * On-device transcript cleanup engine for disfluency removal and false-start correction,
 * adhering to ADR 0004 and ADR 0006.
 *
 * Provides high-speed deterministic heuristic cleanup with optional on-device SLM execution.
 */
object TranscriptCleanupEngine {
    data class Suggestion(val original: String, val replacement: String)
    @Volatile private var activeModel: ModelMetadata? = null
    @Volatile private var activeModelDir: File? = null
    @Volatile private var activeRuntime: GgufInferenceRuntime? = null
    val isModelLoaded: Boolean get() = activeModel != null && activeModelDir != null && activeRuntime?.isSupported == true

    fun loadModel(model: ModelMetadata, modelDir: File, runtime: GgufInferenceRuntime): Boolean {
        val gguf = model.files.firstOrNull { it.filename.endsWith(".gguf", true) }
            ?.let { File(modelDir, it.filename) } ?: return false
        if (!gguf.isFile || gguf.length() == 0L || !runtime.isSupported || model.ggufPromptFamily == null) return false
        activeModel = model
        activeModelDir = modelDir
        activeRuntime = runtime
        return true
    }

    fun unloadModel() {
        val runtime = activeRuntime
        activeModel = null
        activeModelDir = null
        activeRuntime = null
        runtime?.requestUnload()
    }

    suspend fun suggest(rawTranscript: String, vocabulary: List<VocabularyTerm>): Suggestion? {
        val model = activeModel
        val dir = activeModelDir
        val runtime = activeRuntime
        if (model == null || dir == null || runtime == null) {
            val deterministic = cleanup(rawTranscript)
            return deterministic.takeIf { it != rawTranscript.trim() }?.let { Suggestion(rawTranscript, it) }
        }
        val file = model.files.firstOrNull { it.filename.endsWith(".gguf", true) }
            ?.let { File(dir, it.filename) } ?: return null
        val vocabularyPairs = vocabulary.flatMap { term ->
            term.variants.map { it to term.canonical }
        }.filter { (variant, canonical) ->
            variant.isNotBlank() && canonical.isNotBlank() && variant != canonical
        }.take(100)
        val vocabularyInstructions = if (vocabularyPairs.isEmpty()) "No saved vocabulary terms are available." else
            "You may correct an exact recognized variant to its canonical form using only these pairs: " +
                vocabularyPairs.joinToString("; ") { (variant, canonical) -> "${variant.take(80)} => ${canonical.take(80)}" }
        val deterministic = cleanup(rawTranscript)
        val output = runCatching {
            runtime.generate(
                model = model,
                modelFile = file,
                systemPrompt = "Clean dictated English for readability. Remove spoken fillers, adjacent stutters, and clearly abandoned false starts while preserving meaning, names, punctuation, and all other wording. $vocabularyInstructions Make only these requested edits. Return only the corrected transcript, with no quotes, explanation, or label.",
                userPrompt = rawTranscript.take(1200),
                maxTokens = (rawTranscript.length / 2 + 48).coerceIn(64, 320)
            )
        }.getOrNull()?.trim()?.removeSurrounding("\"")
        val replacement = output
            ?.takeIf { it.isNotBlank() && it != rawTranscript.trim() && it.length <= rawTranscript.length * 3 + 80 }
            ?: deterministic
        if (replacement.isBlank() || replacement == rawTranscript.trim()) return null
        return Suggestion(rawTranscript, replacement)
    }

    // Common filler words
    private val FILLER_REGEX = Regex("(?i)\\b(um|uh|erm|err|ah)\\b[ ,]*")

    // Repeated word stutter (e.g. "we we", "the the")
    private val REPEATED_WORD_REGEX = Regex("(?i)\\b([a-zA-Z]+)[ \\t]+\\1\\b")

    // False start correction pattern (e.g. "... at two, actually three", "call Sarah, wait no, John", "on Monday, sorry Tuesday")
    private val FALSE_START_REGEX = Regex("(?i)\\b[\\w']+[ \\t]*,?[ \\t]*(?:wait no|no wait|actually|sorry|I mean)[ \\t]*,?[ \\t]*([\\w']+)")

    fun cleanup(rawTranscript: String, removeFillers: Boolean = true, resolveFalseStarts: Boolean = true): String {
        var text = rawTranscript.trim()
        if (text.isEmpty()) return text

        // 1. Resolve false starts (conversational self-corrections)
        if (resolveFalseStarts) {
            text = text.replace(FALSE_START_REGEX, "$1")
        }

        // 2. Remove filler tokens ("um", "uh", "ah")
        if (removeFillers) {
            text = text.replace(FILLER_REGEX, "")
        }

        // 3. Remove stuttered consecutive duplicate words
        var prev = ""
        while (prev != text) {
            prev = text
            text = text.replace(REPEATED_WORD_REGEX, "$1")
        }

        // 4. Normalize spacing and punctuation artifacts
        text = text
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("([.,!?;:])(?=[a-zA-Z0-9])"), "$1 ")
            .replace(Regex("[ \\t]+([.,!?;:])"), "$1")
            .trim()

        // 5. Capitalize first letter
        if (text.isNotEmpty() && text[0].isLowerCase()) {
            text = text[0].titlecase(Locale.getDefault()) + text.substring(1)
        }

        return text
    }
}
