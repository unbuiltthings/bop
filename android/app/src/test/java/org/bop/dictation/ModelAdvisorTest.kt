package org.bop.dictation

import com.google.common.truth.Truth.assertThat
import org.bop.dictation.models.ModelAdvisor
import org.bop.dictation.models.ModelCatalog
import org.bop.dictation.models.RecommendationLevel
import org.bop.dictation.profiler.DeviceProfile
import org.bop.dictation.profiler.DeviceTier
import org.junit.Before
import org.junit.Test

class ModelAdvisorTest {

    private lateinit var advisor: ModelAdvisor

    // ── Shared device profiles ────────────────────────────────────────────────

    private val lowEndProfile = DeviceProfile(
        totalRamMb = 3000,
        availableRamMb = 1200,
        cpuCores = 4,
        socModel = "Helio G35",
        socManufacturer = "MediaTek",
        primaryAbi = "arm64-v8a",
        supportedAbis = listOf("arm64-v8a"),
        deviceTier = DeviceTier.LOW_END
    )

    private val midRangeProfile = DeviceProfile(
        totalRamMb = 6000,
        availableRamMb = 2800,
        cpuCores = 8,
        socModel = "Snapdragon 778G",
        socManufacturer = "Qualcomm",
        primaryAbi = "arm64-v8a",
        supportedAbis = listOf("arm64-v8a"),
        deviceTier = DeviceTier.MID_RANGE
    )

    private val flagshipProfile = DeviceProfile(
        totalRamMb = 12000,
        availableRamMb = 6500,
        cpuCores = 8,
        socModel = "Snapdragon 8 Gen 3",
        socManufacturer = "Qualcomm",
        primaryAbi = "arm64-v8a",
        supportedAbis = listOf("arm64-v8a"),
        deviceTier = DeviceTier.FLAGSHIP
    )

    @Before
    fun setup() {
        advisor = ModelAdvisor()
    }

    // ── Existing ASR model tests (regression guard) ───────────────────────────

    @Test
    fun testLowEndDeviceRecommendsTinyModel() {
        val recommendations = advisor.recommendAll(lowEndProfile)
        val top = recommendations.first()

        assertThat(top.model.id).isEqualTo(ModelCatalog.MOONSHINE_TINY.id)
        assertThat(top.level).isEqualTo(RecommendationLevel.RECOMMENDED)

        val turboRec = recommendations.find { it.model.id == ModelCatalog.WHISPER_TURBO.id }
        assertThat(turboRec?.level).isEqualTo(RecommendationLevel.NOT_RECOMMENDED)
    }

    @Test
    fun testMidRangeDeviceRecommendsSenseVoice() {
        val recommendations = advisor.recommendAll(midRangeProfile)
        val top = recommendations.first()

        assertThat(top.model.id).isEqualTo(ModelCatalog.SENSE_VOICE_SMALL.id)
        assertThat(top.level).isEqualTo(RecommendationLevel.RECOMMENDED)
    }

    @Test
    fun testFlagshipDeviceRecommendsWhisperTurboAndSenseVoice() {
        val recommendations = advisor.recommendAll(flagshipProfile)
        val recommendedModels = recommendations.filter { it.level == RecommendationLevel.RECOMMENDED }
            .map { it.model.id }

        assertThat(recommendedModels).contains(ModelCatalog.SENSE_VOICE_SMALL.id)
        assertThat(recommendedModels).contains(ModelCatalog.WHISPER_TURBO.id)
    }

    // ── Qwen 0.5B CDM (CDM_QWEN05B_Q4) ──────────────────────────────────────

    @Test
    fun testQwen05bCdmNotRecommendedOnLowEnd() {
        val rec = advisor.evaluate(lowEndProfile, ModelCatalog.CDM_QWEN05B_Q4)
        assertThat(rec.level).isEqualTo(RecommendationLevel.NOT_RECOMMENDED)
    }

    @Test
    fun testQwen05bCdmSupportedOnMidRange() {
        val rec = advisor.evaluate(midRangeProfile, ModelCatalog.CDM_QWEN05B_Q4)
        assertThat(rec.level).isEqualTo(RecommendationLevel.SUPPORTED)
    }

    @Test
    fun testQwen05bCdmSupportedOnFlagship() {
        val rec = advisor.evaluate(flagshipProfile, ModelCatalog.CDM_QWEN05B_Q4)
        assertThat(rec.level).isEqualTo(RecommendationLevel.SUPPORTED)
        assertThat(rec.score).isAtLeast(75)
    }

    @Test
    fun testQwen05bCdmIsRankedAheadOfLayaOnMidRange() {
        val decisions = advisor.recommendDecisionModels(midRangeProfile)
        assertThat(decisions.first().model.id).isEqualTo(ModelCatalog.CDM_QWEN05B_Q4.id)
    }

    // ── Gemma 270M Cleanup SLM (CLEANUP_GEMMA270M_Q4) ────────────────────────

    @Test
    fun testGemmaCleanupNotRecommendedOnLowEnd() {
        val rec = advisor.evaluate(lowEndProfile, ModelCatalog.CLEANUP_GEMMA270M_Q4)
        assertThat(rec.level).isEqualTo(RecommendationLevel.NOT_RECOMMENDED)
    }

    @Test
    fun testGemmaCleanupSupportedOnMidRange() {
        val rec = advisor.evaluate(midRangeProfile, ModelCatalog.CLEANUP_GEMMA270M_Q4)
        assertThat(rec.level).isEqualTo(RecommendationLevel.SUPPORTED)
    }

    @Test
    fun testGemmaCleanupRecommendedOnFlagship() {
        val rec = advisor.evaluate(flagshipProfile, ModelCatalog.CLEANUP_GEMMA270M_Q4)
        assertThat(rec.level).isEqualTo(RecommendationLevel.RECOMMENDED)
        assertThat(rec.score).isAtLeast(85)
    }

    @Test
    fun testRecommendCleanupModelsApiLowEnd() {
        val results = advisor.recommendCleanupModels(lowEndProfile)
        assertThat(results).isNotEmpty()
        // All cleanup models should be NOT_RECOMMENDED on low-end
        assertThat(results.all { it.level == RecommendationLevel.NOT_RECOMMENDED }).isTrue()
    }

    @Test
    fun testRecommendCleanupModelsApiFlagship() {
        val results = advisor.recommendCleanupModels(flagshipProfile)
        assertThat(results).isNotEmpty()
        val top = results.first()
        assertThat(top.model.id).isEqualTo(ModelCatalog.CLEANUP_GEMMA270M_Q4.id)
        assertThat(top.level).isEqualTo(RecommendationLevel.RECOMMENDED)
    }

    // ── RAM gate (hard check) ─────────────────────────────────────────────────

    @Test
    fun testHardRamGateBlocksModelWhenInsufficientFreeRam() {
        // 200 MB free is below the Qwen working-memory estimate plus safety headroom.
        val tightProfile = DeviceProfile(
            totalRamMb = 2000,
            availableRamMb = 200,
            cpuCores = 4,
            socModel = "MT6761",
            socManufacturer = "MediaTek",
            primaryAbi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            deviceTier = DeviceTier.LOW_END
        )
        val qwenRec = advisor.evaluate(tightProfile, ModelCatalog.CDM_QWEN05B_Q4)
        assertThat(qwenRec.level).isEqualTo(RecommendationLevel.NOT_RECOMMENDED)
    }
}
