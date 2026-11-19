package org.bop.dictation.engine

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test

class DecisionEngineTest {

    private lateinit var engine: LocalDecisionEngine

    @Before
    fun setUp() {
        engine = LocalDecisionEngine()
    }

    @Test
    fun testStandaloneCancelUtteranceHighConfidence() = runTest {
        val options = listOf("CANCEL_UTTERANCE", "UNDO", "CLEAR_ALL", "SUBMIT", "DICTATED_TEXT")
        val result = engine.choice("scratch that", options)

        assertThat(result.selected).isEqualTo("CANCEL_UTTERANCE")
        assertThat(result.confidence).isAtLeast(DecisionEngine.DESTRUCTIVE_COMMAND_THRESHOLD)
    }

    @Test
    fun testNegatedCancelUtteranceDefaultsToDictatedText() = runTest {
        val options = listOf("CANCEL_UTTERANCE", "UNDO", "CLEAR_ALL", "SUBMIT", "DICTATED_TEXT")
        val result = engine.choice("Please do not cancel that order", options)

        assertThat(result.selected).isEqualTo("DICTATED_TEXT")
        val cancelProb = result.distribution.find { it.label == "CANCEL_UTTERANCE" }?.probability ?: 0f
        assertThat(cancelProb).isLessThan(0.10f)
    }

    @Test
    fun testStandaloneUndoHighConfidence() = runTest {
        val options = listOf("CANCEL_UTTERANCE", "UNDO", "CLEAR_ALL", "SUBMIT", "DICTATED_TEXT")
        val result = engine.choice("undo that", options)

        assertThat(result.selected).isEqualTo("UNDO")
        assertThat(result.confidence).isAtLeast(DecisionEngine.DESTRUCTIVE_COMMAND_THRESHOLD)
    }

    @Test
    fun testStandaloneSubmitCommand() = runTest {
        val options = listOf("CANCEL_UTTERANCE", "UNDO", "CLEAR_ALL", "SUBMIT", "DICTATED_TEXT")
        val result = engine.choice("send", options)

        assertThat(result.selected).isEqualTo("SUBMIT")
        assertThat(result.confidence).isAtLeast(0.80f)
    }

    @Test
    fun testNoulFillerWordDetection() = runTest {
        val fillerResult = engine.noul("um", "Is this word a filler disfluency?")
        assertThat(fillerResult.isTrue).isTrue()
        assertThat(fillerResult.probability).isAtLeast(0.90f)

        val nonFillerResult = engine.noul("important", "Is this word a filler disfluency?")
        assertThat(nonFillerResult.isTrue).isFalse()
        assertThat(nonFillerResult.probability).isLessThan(0.20f)
    }

    @Test
    fun testScoreEvaluation() = runTest {
        val result = engine.score("Excellent progress on the report", "relevance")
        assertThat(result.score).isAtLeast(4.0f)
        assertThat(result.confidence).isAtLeast(0.80f)
    }

    @Test
    fun testIncompleteModelIsRejectedAndFallbackRemainsActive() {
        assertThat(engine.isModelLoaded).isFalse()
        assertThat(engine.operationalMode).isEqualTo(DecisionOperationalMode.CALIBRATED_HEURISTIC_FALLBACK)

        val tempDir = java.nio.file.Files.createTempDirectory("decision_model_test").toFile()
        try {
            val modelFile = java.io.File(tempDir, "model_int4.onnx")
            modelFile.writeBytes(ByteArray(1024) { 1 })

            assertThat(engine.loadModel(tempDir)).isFalse()
            assertThat(engine.isModelLoaded).isFalse()
            assertThat(engine.operationalMode).isEqualTo(DecisionOperationalMode.CALIBRATED_HEURISTIC_FALLBACK)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testDynamicReloadKeepsFallbackWhenModelIsMissingOrIncomplete() {
        var dir: java.io.File? = null
        val dynamicEngine = LocalDecisionEngine(modelDirProvider = { dir })

        assertThat(dynamicEngine.isModelLoaded).isFalse()
        assertThat(dynamicEngine.operationalMode).isEqualTo(DecisionOperationalMode.CALIBRATED_HEURISTIC_FALLBACK)

        val tempDir = java.nio.file.Files.createTempDirectory("decision_reload_test").toFile()
        try {
            val modelFile = java.io.File(tempDir, "model_int4.onnx")
            modelFile.writeBytes(ByteArray(512) { 2 })

            dir = tempDir
            dynamicEngine.reload()
            assertThat(dynamicEngine.isModelLoaded).isFalse()
            assertThat(dynamicEngine.operationalMode).isEqualTo(DecisionOperationalMode.CALIBRATED_HEURISTIC_FALLBACK)

            dir = null
            dynamicEngine.reload()
            assertThat(dynamicEngine.isModelLoaded).isFalse()
            assertThat(dynamicEngine.operationalMode).isEqualTo(DecisionOperationalMode.CALIBRATED_HEURISTIC_FALLBACK)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
