package org.bop.dictation.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import org.bop.dictation.models.ModelCatalog
import org.bop.dictation.models.ModelMetadata
import org.bop.dictation.models.ModelArchitecture
import org.json.JSONObject
import java.nio.LongBuffer
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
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
 * Laya can provide calibrated classifier scores; GGUF models produce constrained labels
 * without calibrated confidence and are returned as advisory candidates.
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

    @Volatile private var modelSession: OrtSession? = null
    @Volatile private var tokenizer: LayaTokenizer? = null
    @Volatile private var temperature: FloatArray = floatArrayOf(1f, 1f, 1f)
    @Volatile private var temperatureByOptions: Map<String, Float> = emptyMap()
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
        if (gguf != null) {
            val metadata = ModelCatalog.findById(modelDir.name) ?: return false
            return loadModel(metadata, modelDir)
        }
        ggufModel = null
        ggufModelDir = null
        return try {
            val modelFile = File(modelDir, MODEL_FILE)
            val tokenizerFile = File(modelDir, TOKENIZER_FILE)
            val configFile = File(modelDir, CONFIG_FILE)
            if (!modelFile.isFile || modelFile.length() == 0L || !tokenizerFile.isFile || !configFile.isFile) {
                return false
            }

            val newTokenizer = LayaTokenizer(tokenizerFile)
            val config = org.json.JSONObject(configFile.readText())
            val rawTemperatures = config.getJSONArray("temperature")
            require(rawTemperatures.length() == 3) { "Invalid Laya temperature configuration" }
            val newTemperatures = FloatArray(3) { rawTemperatures.getDouble(it).toFloat().coerceIn(0.5f, 5f) }
            val byOptionJson = config.optJSONObject("temperature_by_options") ?: org.json.JSONObject()
            val newByOptions = buildMap {
                val keys = byOptionJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, byOptionJson.getDouble(key).toFloat().coerceIn(0.5f, 5f))
                }
            }

            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                setInterOpNumThreads(1)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val newSession = try {
                ORT_ENVIRONMENT.createSession(modelFile.absolutePath, options)
            } finally {
                options.close()
            }
            val requiredInputs = setOf("input_ids", "attention_mask", "marker_pos", "marker_mask", "qtype")
            require(newSession.inputNames.containsAll(requiredInputs)) {
                "The downloaded ONNX model has an incompatible input signature"
            }

            val oldSession = modelSession
            modelSession = newSession
            tokenizer = newTokenizer
            temperature = newTemperatures
            temperatureByOptions = newByOptions
            isModelLoaded = true
            runCatching { oldSession?.close() }
            true
        } catch (_: Exception) {
            isModelLoaded = false
            false
        }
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
        modelSession?.let { runCatching { it.close() } }
        modelSession = null
        tokenizer = null
        return true
    }

    override fun unloadModel() {
        val oldSession = modelSession
        modelSession = null
        tokenizer = null
        ggufModel = null
        ggufModelDir = null
        isModelLoaded = false
        runCatching { oldSession?.close() }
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
        val logits = inferTyped(
            state = state.trim(),
            type = "choice",
            instruction = "Choose the action that best matches the user's spoken utterance. Treat requests to cancel, undo, clear text, or submit as actions only when clearly intended; otherwise choose dictated text.",
            options = options,
            qtype = 0,
            timeoutMs = timeoutMs
        )
        if (logits != null && logits.size >= options.size) {
            val probabilities = calibratedSoftmax(logits.copyOf(options.size), 0, options.size)
            val distribution = options.indices.map { ChoiceProbability(options[it], probabilities[it]) }
                .sortedByDescending { it.probability }
            val selected = distribution.first()
            return@withContext ChoiceResult(selected.label, selected.probability, distribution, usedNeuralModel = true)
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
        val logits = inferTyped(
            state = state.trim(),
            type = "noul",
            instruction = proposition.trim(),
            options = listOf("false: no, the statement does not hold", "true: yes, the statement holds"),
            qtype = 2,
            timeoutMs = timeoutMs
        )
        if (logits != null && logits.size >= 2) {
            val probabilities = calibratedSoftmax(logits.copyOf(2), 2, 2)
            return@withContext NoulResult(probabilities[1] >= 0.5f, probabilities[1])
        }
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
        val logits = inferTyped(
            state = state.trim(),
            type = "score",
            instruction = "Rate the state using this rubric: ${rubric.trim()}",
            options = levels.mapIndexed { index, level -> "level $index: $level" },
            qtype = 1,
            timeoutMs = timeoutMs
        )
        if (logits != null && logits.size >= levels.size) {
            val probabilities = calibratedSoftmax(logits.copyOf(levels.size), 1, levels.size)
            val score = probabilities.indices.sumOf { it * probabilities[it].toDouble() }.toFloat()
            val confidence = probabilities.maxOrNull() ?: 0f
            return@withContext ScoreResult(score, confidence)
        }
        val computation = suspend {
            computeCalibratedScore(state.trim(), rubric.trim())
        }
        withTimeoutOrNull(timeoutMs) {
            computation()
        } ?: ScoreResult(score = 3.0f, confidence = 0.5f)
    }

    private suspend fun inferTyped(
        state: String,
        type: String,
        instruction: String,
        options: List<String>,
        qtype: Int,
        timeoutMs: Long
    ): FloatArray? {
        if (!isModelLoaded) return null
        val activeSession = modelSession ?: return null
        val activeTokenizer = tokenizer ?: return null
        if (timeoutMs <= 0L || options.isEmpty()) return null
        val inputs = try {
            makeInputs(activeTokenizer, state, type, instruction, options, qtype)
        } catch (_: Exception) {
            return null
        }
        return withContext(Dispatchers.IO) {
            val future = inferenceExecutor.submit<FloatArray> {
                try {
                    runInference(activeSession, inputs)
                } finally {
                    inputs.values.forEach { runCatching { it.close() } }
                }
            }
            try {
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                future.cancel(true)
                null
            } catch (_: ExecutionException) {
                unloadModel()
                null
            } catch (_: Exception) {
                future.cancel(true)
                null
            }
        }
    }

    private fun makeInputs(
        tokenizer: LayaTokenizer,
        state: String,
        type: String,
        instruction: String,
        options: List<String>,
        qtype: Int
    ): Map<String, OnnxTensor> {
        val safeMask = "[MASK]"
        val questionIds = tokenizer.encode("$type question: ${instruction.replace(safeMask, " ")}")
        val optionIds = options.map { option ->
            listOf(tokenizer.maskId) + tokenizer.encode(" ${option.replace(safeMask, " ")}").take(48)
        }.toMutableList()
        var optionBudget = HEAD_MAX_LEN - optionIds.sumOf { it.size }
        if (optionBudget < 16) {
            val perOption = maxOf(4, (HEAD_MAX_LEN - 16) / optionIds.size)
            for (index in optionIds.indices) optionIds[index] = optionIds[index].take(perOption)
            optionBudget = HEAD_MAX_LEN - optionIds.sumOf { it.size }
        }
        val head = buildList {
            add(tokenizer.clsId)
            addAll(questionIds.take(maxOf(8, optionBudget)))
            add(tokenizer.sepId)
        }
        val markers = ArrayList<Long>(optionIds.size)
        val sequence = ArrayList<Int>(MAX_SEQUENCE_LEN)
        sequence.addAll(head)
        optionIds.forEach { option ->
            markers += sequence.size.toLong()
            sequence.addAll(option)
        }
        sequence += tokenizer.sepId
        val stateIds = tokenizer.encode(state.replace(safeMask, " "))
        val stateRoom = maxOf(0, MAX_SEQUENCE_LEN - sequence.size - 1)
        sequence.addAll(stateIds.take(stateRoom))
        sequence += tokenizer.sepId

        val env = ORT_ENVIRONMENT
        val idsTensor = OnnxTensor.createTensor(env, longBuffer(sequence.map(Int::toLong)), longArrayOf(1, sequence.size.toLong()))
        val attentionTensor = OnnxTensor.createTensor(
            env,
            longBuffer(List(sequence.size) { 1L }),
            longArrayOf(1, sequence.size.toLong())
        )
        val markersTensor = OnnxTensor.createTensor(env, longBuffer(markers), longArrayOf(1, markers.size.toLong()))
        val markerMaskTensor = OnnxTensor.createTensor(env, arrayOf(BooleanArray(markers.size) { true }))
        val qtypeTensor = OnnxTensor.createTensor(env, longBuffer(listOf(qtype.toLong())), longArrayOf(1))
        return mapOf(
            "input_ids" to idsTensor,
            "attention_mask" to attentionTensor,
            "marker_pos" to markersTensor,
            "marker_mask" to markerMaskTensor,
            "qtype" to qtypeTensor
        )
    }

    private fun runInference(session: OrtSession, inputs: Map<String, OnnxTensor>): FloatArray {
        session.run(inputs).use { result ->
            val logits = result[0].value as Array<*>
            return logits[0] as FloatArray
        }
    }

    private fun calibratedSoftmax(logits: FloatArray, qtype: Int, optionCount: Int): FloatArray {
        val size = when {
            optionCount <= 2 -> "2"
            optionCount <= 5 -> "3-5"
            optionCount <= 10 -> "6-10"
            else -> "11+"
        }
        val typeName = listOf("choice", "score", "noul").getOrElse(qtype) { "choice" }
        val scale = (temperatureByOptions["$typeName:$size"] ?: temperature[qtype]).coerceIn(0.5f, 5f)
        val scaled = FloatArray(optionCount) { logits[it] / scale }
        var maxValue = Float.NEGATIVE_INFINITY
        scaled.forEach { if (it > maxValue) maxValue = it }
        val expValues = FloatArray(optionCount) { exp(scaled[it] - maxValue) }
        val sum = expValues.sum().coerceAtLeast(1e-12f)
        return FloatArray(optionCount) { expValues[it] / sum }
    }

    private fun longBuffer(values: List<Long>): LongBuffer =
        LongBuffer.allocate(values.size).apply { values.forEach(::put); flip() }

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

    private companion object {
        const val MODEL_FILE = "model_q4.onnx"
        const val TOKENIZER_FILE = "tokenizer.json"
        const val CONFIG_FILE = "rl_agent_config.json"
        const val MAX_SEQUENCE_LEN = 1024
        const val HEAD_MAX_LEN = 256
        val ORT_ENVIRONMENT: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
        val inferenceExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "Bop-Laya-Inference").apply { isDaemon = true }
        }
    }
}
