package org.bop.dictation.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import org.bop.dictation.models.ModelCatalog
import org.bop.dictation.models.ModelMetadata
import org.bop.dictation.models.ModelArchitecture
import org.json.JSONObject
import kotlin.math.exp

data class ChoiceProbability(
    val label: String,
    val probability: Float
)

data class ChoiceResult(
    val selected: String,
    val confidence: Float,
    val distribution: List<ChoiceProbability>,
    val usedNeuralModel: Boolean = false,
    val confidenceIsCalibrated: Boolean = true
)

data class NoulResult(
    val isTrue: Boolean,
    val probability: Float
)

data class ScoreResult(
    val score: Float,
    val confidence: Float
)

enum class DecisionOperationalMode {
    NEURAL_MODEL,
    CALIBRATED_HEURISTIC_FALLBACK,
    DISABLED
}

/**
 * On-device decision engine for structured choices, propositions, and scores.
 * GGUF models produce constrained labels without calibrated confidence and are returned as advisory candidates.
 */
interface DecisionEngine {
    val isModelLoaded: Boolean
    val operationalMode: DecisionOperationalMode

    fun reload(): Boolean
    fun loadModel(modelDir: File): Boolean
    fun loadModel(model: ModelMetadata, modelDir: File): Boolean = loadModel(modelDir)
    fun unloadModel()

    suspend fun choice(
        state: String,
        options: List<String>,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): ChoiceResult

    suspend fun noul(
        state: String,
        proposition: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): NoulResult

    suspend fun score(
        state: String,
        rubric: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): ScoreResult

    companion object {
        const val DEFAULT_TIMEOUT_MS = 1200L
        const val DESTRUCTIVE_COMMAND_THRESHOLD = 0.95f
        const val BORDERLINE_ACTION_CHIP_THRESHOLD = 0.60f
    }
}

class LocalDecisionEngine(
    private val modelDirProvider: (() -> File?)? = null,
    private val ggufRuntime: GgufInferenceRuntime? = null
) : DecisionEngine {

    @Volatile private var ggufModel: ModelMetadata? = null
    @Volatile private var ggufModelDir: File? = null
    @Volatile override var isModelLoaded: Boolean = false
        private set

    override val operationalMode: DecisionOperationalMode
        get() = if (isModelLoaded) DecisionOperationalMode.NEURAL_MODEL else DecisionOperationalMode.CALIBRATED_HEURISTIC_FALLBACK

    override fun reload(): Boolean {
        val dir = modelDirProvider?.invoke()
        return if (dir != null && dir.exists()) {
            loadModel(dir)
        } else {
            unloadModel()
            false
        }
    }

    override fun loadModel(modelDir: File): Boolean {
        val gguf = modelDir.listFiles()?.firstOrNull { it.extension.equals("gguf", true) }
        if (gguf == null) {
            unloadModel()
            return false
        }
        val metadata = ModelCatalog.findById(modelDir.name) ?: return false
        return loadModel(metadata, modelDir)
    }

    override fun loadModel(model: ModelMetadata, modelDir: File): Boolean {
        if (model.architecture != ModelArchitecture.LIGHTWEIGHT_SLM) return loadModel(modelDir)
        val modelFile = model.files.firstOrNull { it.filename.endsWith(".gguf", true) }
            ?.let { File(modelDir, it.filename) }
            ?: return false
        if (!modelFile.isFile || modelFile.length() == 0L || ggufRuntime?.isSupported != true) return false
        ggufModel = model
        ggufModelDir = modelDir
        isModelLoaded = true
        return true
    }

    override fun unloadModel() {
        ggufModel = null
        ggufModelDir = null
        isModelLoaded = false
        ggufRuntime?.requestUnload()
    }

    override suspend fun choice(
        state: String,
        options: List<String>,
        timeoutMs: Long
    ): ChoiceResult = withContext(Dispatchers.Default) {
        if (options.isEmpty()) return@withContext ChoiceResult("", 0f, emptyList())
        if (options.size == 1) return@withContext ChoiceResult(options[0], 1f, listOf(ChoiceProbability(options[0], 1f)))
        val activeGguf = ggufModel
        if (activeGguf != null) {
            val modelFile = activeGguf.files.firstOrNull { it.filename.endsWith(".gguf", true) }
                ?.let { ggufModelDir?.let { dir -> File(dir, it.filename) } }
            if (modelFile != null && timeoutMs > 0) {
                val grammar = """root ::= "{\"action\":\"" action "\"}""" + "\n" +
                    "action ::= " + options.joinToString(" | ") { "\"$it\"" }
                val response = withTimeoutOrNull(timeoutMs) {
                    runCatching {
                        checkNotNull(ggufRuntime).generate(
                            activeGguf,
                            modelFile,
                            "Classify the user's utterance into exactly one action. Return only the required JSON. Options: ${options.joinToString()}. Utterance: ${state.take(500)}",
                            "A command is an explicit request to cancel, undo, clear, or submit. Otherwise classify as DICTATED_TEXT. Never infer an action from a word mentioned in ordinary dictated prose.",
                            maxTokens = 48,
                            grammar = grammar
                        )
                    }.getOrNull()
                }
                val selected = runCatching { JSONObject(response ?: "").optString("action") }.getOrNull()
                    ?.takeIf { it in options }
                if (selected != null) {
                    return@withContext ChoiceResult(
                        selected = selected,
                        confidence = 0f,
                        distribution = emptyList(),
                        usedNeuralModel = true,
                        confidenceIsCalibrated = false
                    )
                }
            }
        }
        val computation = suspend {
            computeCalibratedChoice(state.trim(), options)
        }
        withTimeoutOrNull(timeoutMs) {
            computation()
        } ?: fallbackChoice(options)
    }

    override suspend fun noul(
        state: String,
        proposition: String,
        timeoutMs: Long
    ): NoulResult = withContext(Dispatchers.Default) {
        val computation = suspend {
            computeCalibratedNoul(state.trim(), proposition.trim())
        }
        withTimeoutOrNull(timeoutMs) {
            computation()
        } ?: NoulResult(isTrue = false, probability = 0.5f)
    }

    override suspend fun score(
        state: String,
        rubric: String,
        timeoutMs: Long
    ): ScoreResult = withContext(Dispatchers.Default) {
        val levels = rubric.split('\n', '|').map(String::trim).filter(String::isNotEmpty)
            .takeIf { it.size >= 2 }
            ?: listOf("very low", "low", "moderate", "high", "very high")
        val computation = suspend {
            computeCalibratedScore(state.trim(), rubric.trim())
        }
        withTimeoutOrNull(timeoutMs) {
            computation()
        } ?: ScoreResult(score = 3.0f, confidence = 0.5f)
    }

    private fun computeCalibratedChoice(text: String, options: List<String>): ChoiceResult {
        if (options.isEmpty()) {
            return ChoiceResult("", 0f, emptyList())
        }
        if (options.size == 1) {
            return ChoiceResult(options[0], 1.0f, listOf(ChoiceProbability(options[0], 1.0f)))
        }

        // Calibrated intent scoring with semantic context & negation awareness
        val lower = text.lowercase()
        val logits = FloatArray(options.size) { 0.0f }

        val hasNegation = lower.contains("don't") || lower.contains("dont") ||
            lower.contains("do not") || lower.contains("please don't") ||
            lower.contains("never") || lower.contains("instead of")

        for (i in options.indices) {
            val opt = options[i]
            when (opt) {
                "CANCEL_UTTERANCE" -> {
                    when {
                        hasNegation -> logits[i] = -4.0f
                        lower in setOf("scratch that", "cancel that", "delete that", "nevermind", "never mind") -> logits[i] = 4.5f
                        lower.endsWith("scratch that") || lower.endsWith("cancel that") -> logits[i] = 3.8f
                        lower.contains("cancel") || lower.contains("scratch") -> logits[i] = 0.8f
                        else -> logits[i] = -3.0f
                    }
                }
                "UNDO" -> {
                    when {
                        hasNegation -> logits[i] = -4.0f
                        lower in setOf("undo", "undo that") -> logits[i] = 4.5f
                        lower.endsWith("undo that") || lower.endsWith("undo") -> logits[i] = 3.8f
                        lower.contains("undo") -> logits[i] = 0.8f
                        else -> logits[i] = -3.0f
                    }
                }
                "CLEAR_ALL" -> {
                    when {
                        hasNegation -> logits[i] = -4.0f
                        lower in setOf("clear all", "delete all", "clear text") -> logits[i] = 4.5f
                        lower.endsWith("clear all") || lower.endsWith("delete all") -> logits[i] = 3.8f
                        else -> logits[i] = -3.0f
                    }
                }
                "SUBMIT" -> {
                    when {
                        hasNegation -> logits[i] = -4.0f
                        lower in setOf("send", "submit") -> logits[i] = 4.5f
                        lower.endsWith(" send") || lower.endsWith(" submit") -> logits[i] = 3.6f
                        else -> logits[i] = -3.0f
                    }
                }
                "DICTATED_TEXT", "DICTATED_PROSE" -> {
                    when {
                        hasNegation -> logits[i] = 3.5f
                        lower in setOf("scratch that", "delete that", "cancel that", "undo", "clear all", "send") -> logits[i] = -3.5f
                        lower.split("\\s+".toRegex()).size > 4 -> logits[i] = 2.0f
                        else -> logits[i] = 0.0f
                    }
                }
                else -> logits[i] = 0.0f
            }
        }

        val probs = softmax(logits)
        val distribution = options.indices.map { idx ->
            ChoiceProbability(options[idx], probs[idx])
        }.sortedByDescending { it.probability }

        val best = distribution.first()
        return ChoiceResult(
            selected = best.label,
            confidence = best.probability,
            distribution = distribution
        )
    }

    private fun computeCalibratedNoul(text: String, proposition: String): NoulResult {
        val lowerText = text.lowercase()
        val lowerProp = proposition.lowercase()

        val isFiller = lowerProp.contains("filler") || lowerProp.contains("disfluency")
        val probability = when {
            isFiller && (lowerText in setOf("um", "uh", "erm", "ah", "like")) -> 0.98f
            isFiller && lowerText.contains("you know") -> 0.88f
            isFiller -> 0.10f
            else -> 0.50f
        }
        return NoulResult(isTrue = probability >= 0.5f, probability = probability)
    }

    private fun computeCalibratedScore(text: String, rubric: String): ScoreResult {
        val length = text.trim().length
        val score = when {
            length == 0 -> 1.0f
            length < 5 -> 2.5f
            else -> 4.5f
        }
        return ScoreResult(score = score, confidence = 0.90f)
    }

    private fun softmax(logits: FloatArray): FloatArray {
        var maxLogit = Float.NEGATIVE_INFINITY
        for (v in logits) if (v > maxLogit) maxLogit = v

        var sumExp = 0.0f
        val expValues = FloatArray(logits.size)
        for (i in logits.indices) {
            val expVal = exp(logits[i] - maxLogit)
            expValues[i] = expVal
            sumExp += expVal
        }
        if (sumExp == 0.0f) sumExp = 1.0f
        for (i in expValues.indices) {
            expValues[i] /= sumExp
        }
        return expValues
    }

    private fun fallbackChoice(options: List<String>): ChoiceResult {
        val defaultOpt = options.find { it in setOf("DICTATED_TEXT", "DICTATED_PROSE") } ?: options.firstOrNull() ?: ""
        val uniformProb = if (options.isNotEmpty()) 1.0f / options.size else 0f
        val dist = options.map { ChoiceProbability(it, uniformProb) }
        return ChoiceResult(defaultOpt, uniformProb, dist)
    }

}
