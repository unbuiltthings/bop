package org.bop.dictation.ime

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BackspaceGestureEngineTest {

    @Test
    fun testWordDeletionOnEmptyOrInvalidInput() {
        assertThat(BopVoiceImeService.calculateCharsForWordDeletion("", 1)).isEqualTo(0)
        assertThat(BopVoiceImeService.calculateCharsForWordDeletion("hello", 0)).isEqualTo(0)
        assertThat(BopVoiceImeService.calculateCharsForWordDeletion("hello", -1)).isEqualTo(0)
    }

    @Test
    fun testSingleWordDeletion() {
        val text = "Bop"
        val chars = BopVoiceImeService.calculateCharsForWordDeletion(text, 1)
        assertThat(chars).isEqualTo(text.length)
    }

    @Test
    fun testMultiWordDeletion() {
        val text = "The quick brown fox"
        // 1 word: " fox" -> 4 characters
        val oneWordChars = BopVoiceImeService.calculateCharsForWordDeletion(text, 1)
        assertThat(oneWordChars).isEqualTo(4)
        assertThat(text.dropLast(oneWordChars)).isEqualTo("The quick brown")

        // 2 words: " brown fox" -> 10 characters
        val twoWordsChars = BopVoiceImeService.calculateCharsForWordDeletion(text, 2)
        assertThat(twoWordsChars).isEqualTo(10)
        assertThat(text.dropLast(twoWordsChars)).isEqualTo("The quick")

        // 4 words (all): -> 19 characters
        val allWordsChars = BopVoiceImeService.calculateCharsForWordDeletion(text, 4)
        assertThat(allWordsChars).isEqualTo(19)
    }

    @Test
    fun testDeletionWithTrailingWhitespace() {
        val text = "Commit and push   "
        // Should delete trailing whitespace, "push", and the preceding space
        val chars = BopVoiceImeService.calculateCharsForWordDeletion(text, 1)
        assertThat(chars).isEqualTo(8) // 3 trailing spaces + 4 letters of "push" + 1 space before "push"
        assertThat(text.dropLast(chars)).isEqualTo("Commit and")
    }

    @Test
    fun testDeletionCountExceedingTotalWords() {
        val text = "Just two"
        val chars = BopVoiceImeService.calculateCharsForWordDeletion(text, 10)
        assertThat(chars).isEqualTo(text.length)
        assertThat(text.dropLast(chars)).isEmpty()
    }

    @Test
    fun testSwipeWordCountCalculation() {
        // Below deadzone (< 15dp) -> 0
        assertThat(BopVoiceImeService.calculateSwipeWordCount(0f)).isEqualTo(0)
        assertThat(BopVoiceImeService.calculateSwipeWordCount(14f)).isEqualTo(0)

        // Between 15dp and 45dp -> 1 word
        assertThat(BopVoiceImeService.calculateSwipeWordCount(16f)).isEqualTo(1)
        assertThat(BopVoiceImeService.calculateSwipeWordCount(44f)).isEqualTo(1)

        // 45dp to 75dp -> 2 words
        assertThat(BopVoiceImeService.calculateSwipeWordCount(46f)).isEqualTo(2)
        assertThat(BopVoiceImeService.calculateSwipeWordCount(74f)).isEqualTo(2)

        // 75dp to 105dp -> 3 words
        assertThat(BopVoiceImeService.calculateSwipeWordCount(76f)).isEqualTo(3)

        // 105dp to 134dp -> 4 words
        assertThat(BopVoiceImeService.calculateSwipeWordCount(110f)).isEqualTo(4)

        // At or beyond 135dp threshold (Clear All mode) -> 0 words scrub
        assertThat(BopVoiceImeService.calculateSwipeWordCount(135f)).isEqualTo(0)
        assertThat(BopVoiceImeService.calculateSwipeWordCount(180f)).isEqualTo(0)
    }

    @Test
    fun testClearAllThresholdDetection() {
        assertThat(BopVoiceImeService.isClearAllSwipe(50f)).isFalse()
        assertThat(BopVoiceImeService.isClearAllSwipe(134.9f)).isFalse()
        assertThat(BopVoiceImeService.isClearAllSwipe(135f)).isTrue()
        assertThat(BopVoiceImeService.isClearAllSwipe(200f)).isTrue()
    }
}
