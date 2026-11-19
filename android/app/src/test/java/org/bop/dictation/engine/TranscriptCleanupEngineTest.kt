package org.bop.dictation.engine

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TranscriptCleanupEngineTest {

    @Test
    fun testFillerRemoval() {
        val raw = "Um, I was thinking that, uh, we should start soon."
        val cleaned = TranscriptCleanupEngine.cleanup(raw)
        assertThat(cleaned).isEqualTo("I was thinking that, we should start soon.")
    }

    @Test
    fun testStutterWordRemoval() {
        val raw = "We we need to go to the the store."
        val cleaned = TranscriptCleanupEngine.cleanup(raw)
        assertThat(cleaned).isEqualTo("We need to go to the store.")
    }

    @Test
    fun testFalseStartCorrection() {
        val raw = "Let us meet at two, actually three PM."
        val cleaned = TranscriptCleanupEngine.cleanup(raw)
        assertThat(cleaned).isEqualTo("Let us meet at three PM.")
    }

    @Test
    fun testFalseStartWaitNoCorrection() {
        val raw = "Call Sarah, wait no, John right away."
        val cleaned = TranscriptCleanupEngine.cleanup(raw)
        assertThat(cleaned).isEqualTo("Call John right away.")
    }

    @Test
    fun testFalseStartSorryCorrection() {
        val raw = "On Monday, sorry Tuesday morning."
        val cleaned = TranscriptCleanupEngine.cleanup(raw)
        assertThat(cleaned).isEqualTo("On Tuesday morning.")
    }

    @Test
    fun testCleanTextRemainsUnchanged() {
        val raw = "The project deployment was completely successful."
        val cleaned = TranscriptCleanupEngine.cleanup(raw)
        assertThat(cleaned).isEqualTo(raw)
    }
}
