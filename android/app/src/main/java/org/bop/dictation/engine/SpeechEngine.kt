package org.bop.dictation.engine

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.*
import org.bop.dictation.models.ModelArchitecture
import org.bop.dictation.models.ModelMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class TranscriptionResult(
    val text: String,
    val durationSeconds: Float,
    val inferenceTimeMs: Long
)

class SpeechEngine(private val assetManager: AssetManager? = null) {

    private var recognizer: OfflineRecognizer? = null
    private var currentModelId: String? = null
    private val decodeMutex = Mutex()

    val isModelLoaded: Boolean
        get() = recognizer != null

    fun getLoadedModelId(): String? = currentModelId

    suspend fun loadModel(
        model: ModelMetadata,
        modelDir: File,
        numThreads: Int = 4,
        preferredProvider: String = "auto"
    ): Boolean = withContext(Dispatchers.IO) {
        unloadModel()

        val tokensPath = model.files.firstOrNull { it.filename.contains("tokens", ignoreCase = true) }
            ?.let { File(modelDir, it.filename) }
            ?.takeIf { it.exists() }?.absolutePath
            ?: File(modelDir, "tokens.txt").takeIf { it.exists() }?.absolutePath
            ?: throw IllegalStateException("Tokens file not found for ${model.name} in ${modelDir.absolutePath}.")

        val targetProvider = if (preferredProvider == "auto") {
            val is64Bit = android.os.Build.SUPPORTED_ABIS.firstOrNull()?.contains("64") == true
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P && is64Bit) "nnapi" else "cpu"
        } else {
            preferredProvider
        }

        fun requireFile(filename: String): String {
            val file = File(modelDir, filename)
            if (!file.exists() || file.length() <= 0L) {
                throw IllegalStateException("Missing model file for ${model.name}: $filename")
            }
            return file.absolutePath
        }

        fun buildConfig(provider: String): OfflineRecognizerConfig {
            val modelConfig = OfflineModelConfig()
            modelConfig.tokens = tokensPath
            modelConfig.numThreads = numThreads
            modelConfig.provider = provider
            modelConfig.debug = false

            when (model.architecture) {
                ModelArchitecture.SENSE_VOICE -> {
                    modelConfig.senseVoice.model = requireFile("model.int8.onnx")
                    modelConfig.senseVoice.language = "auto"
                    modelConfig.senseVoice.useInverseTextNormalization = true
                }
                ModelArchitecture.MOONSHINE -> {
                    modelConfig.moonshine.preprocessor = requireFile("preprocess.onnx")
                    modelConfig.moonshine.encoder = requireFile("encode.int8.onnx")
                    modelConfig.moonshine.uncachedDecoder = requireFile("uncached_decode.int8.onnx")
                }
                ModelArchitecture.WHISPER -> {
                    val encoder = model.files.firstOrNull { it.filename.contains("encoder", true) }
                        ?.let { requireFile(it.filename) }
                        ?: throw IllegalStateException("Whisper encoder file metadata missing for ${model.name}.")
                    val decoder = model.files.firstOrNull { it.filename.contains("decoder", true) }
                        ?.let { requireFile(it.filename) }
                        ?: throw IllegalStateException("Whisper decoder file metadata missing for ${model.name}.")

                    modelConfig.whisper.encoder = encoder
                    modelConfig.whisper.decoder = decoder
                    modelConfig.whisper.language = ""
                    modelConfig.whisper.task = "transcribe"
                }
                ModelArchitecture.ZIPFORMER -> {
                    throw IllegalStateException("ZIPFORMER models are not supported by the current speech engine.")
                }
                ModelArchitecture.INDIC_CONFORMER -> {
                    modelConfig.nemo = com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig(
                        model = requireFile("model.int8.onnx")
                    )
                }
                ModelArchitecture.LAYA_DECISION -> {
                    throw IllegalArgumentException("LAYA_DECISION is not a speech model; use DecisionEngine instead.")
                }
                ModelArchitecture.CDM_CLASSIFIER -> {
                    throw IllegalArgumentException("CDM_CLASSIFIER is not a speech model; use DecisionEngine instead.")
                }
                ModelArchitecture.LIGHTWEIGHT_SLM -> {
                    throw IllegalArgumentException("LIGHTWEIGHT_SLM is not a speech model; use DecisionEngine instead.")
                }
                ModelArchitecture.CLEANUP_SLM -> {
                    throw IllegalArgumentException("CLEANUP_SLM is not a speech model; use TranscriptCleanupEngine instead.")
                }
            }

            return OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = modelConfig
            )
        }

        var lastError: Throwable? = null
        val providers = if (targetProvider != "cpu") listOf(targetProvider, "cpu") else listOf("cpu")
        for (provider in providers.distinct()) {
            try {
                recognizer = OfflineRecognizer(null, buildConfig(provider))
                currentModelId = model.id
                return@withContext true
            } catch (t: Throwable) {
                lastError = t
                recognizer = null
                currentModelId = null
            }
        }

        throw IllegalStateException(
            "Could not initialize ${model.name}: ${lastError?.message ?: "unknown error"}",
            lastError
        )
    }

    suspend fun transcribe(samples: FloatArray, sampleRate: Int = 16000): TranscriptionResult =
        withContext(Dispatchers.Default) {
            decodeMutex.withLock {
                val rec = recognizer ?: throw IllegalStateException("SpeechEngine model is not loaded.")
                val durationSec = samples.size.toFloat() / sampleRate

                val startTime = System.currentTimeMillis()
                val stream = rec.createStream()
                try {
                    stream.acceptWaveform(samples, sampleRate)
                    rec.decode(stream)
                    val result = rec.getResult(stream)
                    val elapsed = System.currentTimeMillis() - startTime

                    val rawText = result.text.trim()
                    val text = if (org.bop.dictation.BopApplication.instance.manglishPreferences.enabled) {
                        ManglishTransliterator.transliterate(rawText)
                    } else {
                        rawText
                    }

                    TranscriptionResult(
                        text = text,
                        durationSeconds = durationSec,
                        inferenceTimeMs = elapsed
                    )
                } finally {
                    stream.release()
                }
            }
        }

    fun unloadModel() {
        recognizer?.release()
        recognizer = null
        currentModelId = null
    }
}
