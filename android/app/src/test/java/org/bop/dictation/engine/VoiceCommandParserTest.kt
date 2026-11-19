package org.bop.dictation.engine

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Test

class VoiceCommandParserTest {

    @Test
    fun testStandaloneCancelCommands() {
        val result1 = VoiceCommandParser.parse("scratch that")
        assertThat(result1.action).isEqualTo(VoiceAction.CANCEL_UTTERANCE)
        assertThat(result1.processedText).isEmpty()

        val result2 = VoiceCommandParser.parse("delete that.")
        assertThat(result2.action).isEqualTo(VoiceAction.CANCEL_UTTERANCE)

        val result3 = VoiceCommandParser.parse("never mind")
        assertThat(result3.action).isEqualTo(VoiceAction.CANCEL_UTTERANCE)
    }

    @Test
    fun testTrailingCancelCommand() {
        val result = VoiceCommandParser.parse("Let us schedule the meeting for Thursday scratch that")
        assertThat(result.action).isEqualTo(VoiceAction.CANCEL_UTTERANCE)
        assertThat(result.processedText).isEmpty()
    }

    @Test
    fun testStandaloneUndo() {
        val result = VoiceCommandParser.parse("undo")
        assertThat(result.action).isEqualTo(VoiceAction.UNDO)
        assertThat(result.processedText).isEmpty()
    }

    @Test
    fun testStandaloneClearAll() {
        val result = VoiceCommandParser.parse("clear all")
        assertThat(result.action).isEqualTo(VoiceAction.CLEAR_ALL)
        assertThat(result.processedText).isEmpty()
    }

    @Test
    fun testTrailingSubmitCommand() {
        val result = VoiceCommandParser.parse("I will arrive at five PM send")
        assertThat(result.action).isEqualTo(VoiceAction.SUBMIT)
        assertThat(result.processedText).isEqualTo("I will arrive at five PM")
    }

    @Test
    fun testStructuralPunctuationAndNewlines() {
        val raw = "hello Alice comma are you ready question mark new line yes comma I am period"
        val result = VoiceCommandParser.parse(raw)

        assertThat(result.action).isEqualTo(VoiceAction.NONE)
        assertThat(result.processedText).isEqualTo("Hello Alice, are you ready?\nYes, I am.")
    }

    @Test
    fun testNewParagraphReplacement() {
        val raw = "First thought period new paragraph second thought exclamation point"
        val result = VoiceCommandParser.parse(raw)

        assertThat(result.action).isEqualTo(VoiceAction.NONE)
        assertThat(result.processedText).isEqualTo("First thought.\n\nSecond thought!")
    }

    @Test
    fun testWhitespaceNormalization() {
        val raw = "this is a test   comma   with strange   spacing period"
        val result = VoiceCommandParser.parse(raw)

        assertThat(result.processedText).isEqualTo("This is a test, with strange spacing.")
    }

    @Test
    fun testHybridCancelHighConfidence() = runTest {
        val engine = LocalDecisionEngine()
        val result = VoiceCommandParser.parse("scratch that", engine)

        assertThat(result.action).isEqualTo(VoiceAction.CANCEL_UTTERANCE)
        assertThat(result.processedText).isEmpty()
        assertThat(result.confidence).isAtLeast(0.95f)
    }

    @Test
    fun testHybridNegatedCancelDoesNotTriggerAction() = runTest {
        val engine = LocalDecisionEngine()
        val raw = "Please do not cancel that order"
        val result = VoiceCommandParser.parse(raw, engine)

        // Under deterministic regex, "cancel that" would trigger CANCEL_UTTERANCE and wipe the text!
        // Under the CDM hybrid pipeline, it is safely recognized as dictated prose.
        assertThat(result.action).isEqualTo(VoiceAction.NONE)
        assertThat(result.processedText).isEqualTo("Please do not cancel that order")
        assertThat(result.actionChip).isNull()
    }

    @Test
    fun testHybridTrailingSubmit() = runTest {
        val engine = LocalDecisionEngine()
        val raw = "I will see you at the office send"
        val result = VoiceCommandParser.parse(raw, engine)

        assertThat(result.action).isEqualTo(VoiceAction.SUBMIT)
        assertThat(result.processedText).isEqualTo("I will see you at the office")
    }
}
