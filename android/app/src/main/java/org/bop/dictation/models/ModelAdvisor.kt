package org.bop.dictation.models

import org.bop.dictation.profiler.DeviceProfile
import org.bop.dictation.profiler.DeviceTier

enum class RecommendationLevel {
    RECOMMENDED,     // Top choice for this device
    SUPPORTED,       // Compatible, good performance
    NOT_RECOMMENDED  // High memory/CPU overhead, risk of OOM
}

data class ModelRecommendation(
    val model: ModelMetadata,
    val level: RecommendationLevel,
    val score: Int, // 0 - 100
    val reason: String
)

class ModelAdvisor {

    fun bestFit(
        recommendations: List<ModelRecommendation>,
        preferredLanguages: Set<String>
    ): ModelRecommendation? {
        val deviceCompatible = recommendations.filter { it.level != RecommendationLevel.NOT_RECOMMENDED }
        if (deviceCompatible.isEmpty()) return null
        if (preferredLanguages.isEmpty()) return deviceCompatible.maxByOrNull { it.score }

        return deviceCompatible.maxWithOrNull(
            compareBy<ModelRecommendation> { languageCoverage(it.model, preferredLanguages) }
                .thenBy { it.score }
        )
    }

    fun languageCoverage(model: ModelMetadata, preferredLanguages: Set<String>): Int {
        if (preferredLanguages.isEmpty()) return 0
        return preferredLanguages.count { preferred ->
            if (preferred == "Other languages") {
                model.languages.any { it.contains("99+") }
            } else {
                model.languages.any { it.equals(preferred, ignoreCase = true) || it.contains("99+") }
            }
        }
    }

    fun supportsAllLanguages(model: ModelMetadata, preferredLanguages: Set<String>): Boolean =
        preferredLanguages.isEmpty() || languageCoverage(model, preferredLanguages) == preferredLanguages.size

    fun evaluate(profile: DeviceProfile, model: ModelMetadata): ModelRecommendation {
        val totalRam = profile.totalRamMb
        val availableRam = profile.availableRamMb

        // Hard checks: if available RAM is less than required, not recommended
        if (availableRam < model.ramUsageMb + 200 || totalRam < model.minRamMb) {
            return ModelRecommendation(
                model = model,
                level = RecommendationLevel.NOT_RECOMMENDED,
                score = 15,
                reason = "Insufficient RAM (${totalRam}MB total / ${availableRam}MB free). Model requires at least ${model.minRamMb}MB."
            )
        }

        return when (profile.deviceTier) {
            DeviceTier.LOW_END -> {
                when (model.id) {
                    ModelCatalog.MOONSHINE_TINY.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.RECOMMENDED,
                        score = 95,
                        reason = "Best match for entry devices: tiny ${model.ramUsageMb}MB footprint and instant inference."
                    )
                    ModelCatalog.SENSE_VOICE_SMALL.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 80,
                        reason = "Supported multilingual option. Requires ~${model.ramUsageMb}MB RAM."
                    )
                    ModelCatalog.WHISPER_TINY.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 72,
                        reason = "Smaller multilingual Whisper option; device latency has not been benchmarked."
                    )
                    ModelCatalog.LAYA_INT4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.NOT_RECOMMENDED,
                        score = 20,
                        reason = "This experimental 452MB decision model requires at least 6GB RAM and has not been benchmarked on low-memory phones."
                    )
                    ModelCatalog.CDM_QWEN05B_Q4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.NOT_RECOMMENDED,
                        score = 25,
                        reason = "The GGUF decision model needs roughly 640 MB of working memory in addition to speech recognition. Prefer the deterministic command fallback on low-memory phones."
                    )
                    ModelCatalog.CLEANUP_GEMMA270M_Q4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.NOT_RECOMMENDED,
                        score = 15,
                        reason = "The cleanup model needs roughly 320 MB of working memory in addition to speech recognition. Keep the deterministic cleanup path on low-memory phones."
                    )
                    else -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.NOT_RECOMMENDED,
                        score = 25,
                        reason = "Too heavy for devices under 4GB RAM. May cause app stutter or system kill."
                    )
                }
            }
            DeviceTier.MID_RANGE -> {
                when (model.id) {
                    ModelCatalog.SENSE_VOICE_SMALL.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.RECOMMENDED,
                        score = 98,
                        reason = "Top recommendation: blazing fast (~40ms), high accuracy, supports 5 languages seamlessly."
                    )
                    ModelCatalog.MOONSHINE_BASE.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.RECOMMENDED,
                        score = 92,
                        reason = "Excellent high-accuracy English dictation within comfortable RAM limits."
                    )
                    ModelCatalog.LAYA_INT4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 65,
                        reason = "Experimental English decision model. Device latency and voice-command accuracy are not yet measured."
                    )
                    ModelCatalog.WHISPER_BASE.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 75,
                        reason = "Good multilingual Whisper coverage. Slower than SenseVoice on mid-tier SoCs."
                    )
                    ModelCatalog.WHISPER_TINY.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 80,
                        reason = "Smaller multilingual Whisper option; runtime compatibility is available but latency and quality have not been benchmarked."
                    )
                    ModelCatalog.WHISPER_SMALL_EN.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 68,
                        reason = "English-only Whisper Small option. Its larger memory footprint may compete with other on-device models."
                    )
                    ModelCatalog.MOONSHINE_TINY.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 85,
                        reason = "Ultra-fast, lowest battery consumption."
                    )
                    ModelCatalog.CDM_QWEN05B_Q4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 72,
                        reason = "On-device command model. Uses more memory than Laya's decision model; latency and classification quality still need device validation."
                    )
                    ModelCatalog.CLEANUP_GEMMA270M_Q4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 70,
                        reason = "Optional post-insertion cleanup and vocabulary suggestion model. Model quality and latency still need device validation."
                    )
                    else -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.NOT_RECOMMENDED,
                        score = 30,
                        reason = "Demands 8GB+ RAM to avoid system memory pressure."
                    )
                }
            }
            DeviceTier.FLAGSHIP -> {
                when (model.id) {
                    ModelCatalog.SENSE_VOICE_SMALL.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.RECOMMENDED,
                        score = 96,
                        reason = "Ultra-low latency dictation with zero thermal buildup."
                    )
                    ModelCatalog.WHISPER_TURBO.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.RECOMMENDED,
                        score = 95,
                        reason = "Ultimate accuracy model: your flagship hardware has ample RAM (${totalRam}MB) for Whisper Large Turbo."
                    )
                    ModelCatalog.WHISPER_TINY.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 74,
                        reason = "Smaller multilingual Whisper option for devices where the larger models are not needed."
                    )
                    ModelCatalog.WHISPER_SMALL_EN.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 86,
                        reason = "Higher-capacity English-only Whisper option; benchmark speed and quality on the target phone before choosing it as default."
                    )
                    ModelCatalog.LAYA_INT4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 70,
                        reason = "Experimental English decision model. Device latency and voice-command accuracy are not yet measured."
                    )
                    ModelCatalog.MOONSHINE_BASE.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 90,
                        reason = "Pristine English transcription with near-instantaneous completion."
                    )
                    ModelCatalog.CDM_QWEN05B_Q4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 80,
                        reason = "On-device command model. A GGUF runtime is connected; latency and classification quality still need device validation."
                    )
                    ModelCatalog.CLEANUP_GEMMA270M_Q4.id -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.RECOMMENDED,
                        score = 88,
                        reason = "Optional post-insertion cleanup suggestions. The original transcript is inserted immediately and the model only offers a reviewable replacement."
                    )
                    else -> ModelRecommendation(
                        model = model,
                        level = RecommendationLevel.SUPPORTED,
                        score = 85,
                        reason = "Fully supported by flagship hardware."
                    )
                }
            }
        }
    }

    fun isDecisionModelSupported(profile: DeviceProfile, model: ModelMetadata = ModelCatalog.LAYA_INT4): Boolean =
        evaluate(profile, model).level != RecommendationLevel.NOT_RECOMMENDED

    fun recommendAll(profile: DeviceProfile): List<ModelRecommendation> {
        return ModelCatalog.ALL_MODELS
            .map { evaluate(profile, it) }
            .sortedByDescending { it.score }
    }

    fun recommendDecisionModels(profile: DeviceProfile): List<ModelRecommendation> {
        return ModelCatalog.ALL_DECISION_MODELS
            .map { evaluate(profile, it) }
            .sortedByDescending { it.score }
    }

    /**
     * Returns ranked cleanup SLM candidates for [profile].
     * Callers should check [ModelRecommendation.level]; if all entries are
     * NOT_RECOMMENDED the cleanup path must be disabled for that device tier.
     */
    fun recommendCleanupModels(profile: DeviceProfile): List<ModelRecommendation> {
        return ModelCatalog.ALL_CLEANUP_MODELS
            .map { evaluate(profile, it) }
            .sortedByDescending { it.score }
    }
}
