package org.bop.dictation.engine

import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test

class VoiceActivityDetectorTest {

    private lateinit var vad: VoiceActivityDetector

    @Before
    fun setUp() {
        vad = VoiceActivityDetector(
            minSpeechDurationMs = 1200L,
            silenceThresholdMs = 800L,
            isEnabled = true
        )
    }

    @Test
    fun testDefaultVadConstructorSettingsPreventPrematureCutoff() {
        val defaultVad = VoiceActivityDetector()
        assertThat(defaultVad.isEnabled).isFalse()
        assertThat(defaultVad.silenceThresholdMs).isEqualTo(2500L)
    }

    @Test
    fun testLowAmplitudeNoiseDoesNotTriggerSpeech() {
        var autoCommitted = false
        vad.onAutoCommit = { autoCommitted = true }

        // Feed 2000ms of low ambient noise (RMS = 0.003f)
        for (i in 0 until 50) {
            val triggered = vad.processRmsChunk(0.003f, 40L)
            assertThat(triggered).isFalse()
        }

        assertThat(vad.isSpeechActive).isFalse()
        assertThat(autoCommitted).isFalse()
    }

    @Test
    fun testShortUtteranceDoesNotAutoCommit() {
        var autoCommitted = false
        vad.onAutoCommit = { autoCommitted = true }

        // Speech for 600ms (below the 1200ms minimum speech floor)
        for (i in 0 until 15) {
            vad.processRmsChunk(0.08f, 40L)
        }
        assertThat(vad.isSpeechActive).isTrue()

        // Followed by 1000ms of silence
        for (i in 0 until 25) {
            val triggered = vad.processRmsChunk(0.002f, 40L)
            assertThat(triggered).isFalse()
        }

        assertThat(autoCommitted).isFalse()
    }

    @Test
    fun testSustainedSpeechFollowedBySilenceTriggersAutoCommit() {
        var autoCommitted = false
        vad.onAutoCommit = { autoCommitted = true }

        // Speech for 1600ms (satisfies 1200ms floor)
        for (i in 0 until 40) {
            val triggered = vad.processRmsChunk(0.12f, 40L)
            assertThat(triggered).isFalse()
        }
        assertThat(vad.isSpeechActive).isTrue()

        // Silence for 760ms (19 chunks of 40ms, just before 800ms)
        for (i in 0 until 19) {
            val triggered = vad.processRmsChunk(0.002f, 40L)
            assertThat(triggered).isFalse()
            assertThat(autoCommitted).isFalse()
        }

        // 20th chunk hits 800ms trailing silence -> triggers auto-commit!
        val finalTriggered = vad.processRmsChunk(0.002f, 40L)
        assertThat(finalTriggered).isTrue()
        assertThat(autoCommitted).isTrue()
    }

    @Test
    fun testResetClearsAccumulatedState() {
        var autoCommitted = false
        vad.onAutoCommit = { autoCommitted = true }

        // Speech for 1600ms
        for (i in 0 until 40) {
            vad.processRmsChunk(0.12f, 40L)
        }

        vad.reset()
        assertThat(vad.isSpeechActive).isFalse()

        // Silence for 1000ms after reset should not trigger
        for (i in 0 until 25) {
            vad.processRmsChunk(0.002f, 40L)
        }
        assertThat(autoCommitted).isFalse()
    }

    @Test
    fun testDisabledVadDoesNotProcessOrCommit() {
        vad.isEnabled = false
        var autoCommitted = false
        vad.onAutoCommit = { autoCommitted = true }

        // Speech for 2000ms then silence for 1000ms
        for (i in 0 until 50) {
            vad.processRmsChunk(0.15f, 40L)
        }
        for (i in 0 until 25) {
            vad.processRmsChunk(0.001f, 40L)
        }

        assertThat(vad.isSpeechActive).isFalse()
        assertThat(autoCommitted).isFalse()
    }
}
