package org.bop.dictation.models

enum class ModelArchitecture {
    SENSE_VOICE,
    MOONSHINE,
    WHISPER,
    ZIPFORMER,
    INDIC_CONFORMER,
    LAYA_DECISION,
    /**
     * Lightweight ONNX INT8 classifier (DistilBERT/MobileBERT family).
     * Fixed output vocabulary — no generative decoding. ~30–70 MB RAM.
     * Used as CDM classifier (command vs prose + calibrated softmax confidence).
     */
    CDM_CLASSIFIER,
    /**
     * Small generative SLM with constrained decoding (GGUF/ONNX Q4).
     * Covers both CDM (structured output) and optional transcript cleanup.
     * Typically 280–360 MB RAM for sub-1B models.
     */
    LIGHTWEIGHT_SLM,
    /**
     * Quantised 270M–500M cleanup SLM for vocabulary-aware transcript refinement
     * (ADR 0016 path). Advisory only — raw transcript is always inserted first.
     */
    CLEANUP_SLM
}

enum class ModelPurpose { SPEECH_RECOGNITION, VOICE_COMMANDS, TRANSCRIPT_CLEANUP }
enum class ModelAvailability { EXPERIMENTAL, RUNNABLE, VALIDATED }
enum class GgufPromptFamily { QWEN2, GEMMA3 }

data class ModelFileInfo(
    val filename: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String? = null
)

data class ModelMetadata(
    val id: String,
    val name: String,
    val architecture: ModelArchitecture,
    val version: String,
    val languages: List<String>,
    val minRamMb: Long,
    val recommendedRamMb: Long,
    val downloadSizeMb: Int,
    val ramUsageMb: Int,
    val relativeSpeed: String,
    val description: String,
    val files: List<ModelFileInfo>,
    val purpose: ModelPurpose = ModelPurpose.SPEECH_RECOGNITION,
    val availability: ModelAvailability = ModelAvailability.RUNNABLE,
    val ggufPromptFamily: GgufPromptFamily? = null,
    val huggingFaceRepo: String? = null,
    val revision: String? = null,
    val license: String? = null
)
