package org.bop.dictation.engine

import com.google.common.truth.Truth.assertThat
import org.bop.dictation.storage.VocabularyTerm
import org.junit.Test

class WordReplacementEngineTest {

    @Test
    fun testPhoneticConfusionCandidates() {
        val candidatesWeather = WordReplacementEngine.findCandidates("weather")
        val textsWeather = candidatesWeather.map { it.text }
        assertThat(textsWeather).contains("whether")

        val candidatesTheir = WordReplacementEngine.findCandidates("their")
        val textsTheir = candidatesTheir.map { it.text }
        assertThat(textsTheir).contains("there")

        val candidatesDarker = WordReplacementEngine.findCandidates("darker")
        val textsDarker = candidatesDarker.map { it.text }
        assertThat(textsDarker).contains("docker")
    }

    @Test
    fun testVocabularyCandidatesIntegration() {
        val terms = listOf(
            VocabularyTerm(canonical = "Kubernetes", variants = listOf("k8s", "kubenetes", "cube net tees")),
            VocabularyTerm(canonical = "PostgreSQL", variants = listOf("postgres"))
        )

        // Exact variant match
        val candidatesVariant = WordReplacementEngine.findCandidates("postgres", terms = terms)
        assertThat(candidatesVariant.map { it.text }).contains("PostgreSQL")

        // Fuzzy match
        val candidatesFuzzy = WordReplacementEngine.findCandidates("kubernets", terms = terms)
        assertThat(candidatesFuzzy.map { it.text }).contains("Kubernetes")
    }

    @Test
    fun testSoundexComputation() {
        assertThat(WordReplacementEngine.computeSoundex("Robert")).isEqualTo("R163")
        assertThat(WordReplacementEngine.computeSoundex("Rupert")).isEqualTo("R163")
        assertThat(WordReplacementEngine.computeSoundex("Weather")).isEqualTo("W360")
    }

    @Test
    fun testCasingPreservation() {
        assertThat(WordReplacementEngine.applyCasing("DARKER", "docker")).isEqualTo("DOCKER")
        assertThat(WordReplacementEngine.applyCasing("Darker", "docker")).isEqualTo("Docker")
        assertThat(WordReplacementEngine.applyCasing("darker", "Docker")).isEqualTo("docker")
        assertThat(WordReplacementEngine.applyCasing("THEIR", "there")).isEqualTo("THERE")
        assertThat(WordReplacementEngine.applyCasing("Their", "there")).isEqualTo("There")
    }

    @Test
    fun testReplaceAllOccurrences() {
        val original = "Darker tones and darker shades are preferred by the doctor."
        val (replaced, count) = WordReplacementEngine.replaceAllOccurrences(
            fullText = original,
            targetWord = "darker",
            replacement = "docker"
        )

        assertThat(count).isEqualTo(2)
        // First occurrence was "Darker" -> becomes "Docker", second was "darker" -> becomes "docker"
        assertThat(replaced).isEqualTo("Docker tones and docker shades are preferred by the doctor.")
    }

    @Test
    fun testReplaceAllWordBoundariesSafety() {
        val original = "The cat in the caterpillar ate a bobcat."
        val (replaced, count) = WordReplacementEngine.replaceAllOccurrences(
            fullText = original,
            targetWord = "cat",
            replacement = "dog"
        )

        assertThat(count).isEqualTo(1)
        assertThat(replaced).isEqualTo("The dog in the caterpillar ate a bobcat.")
    }

    @Test
    fun testEmptyOrInvalidInputs() {
        assertThat(WordReplacementEngine.findCandidates("")).isEmpty()
        assertThat(WordReplacementEngine.findCandidates("   ")).isEmpty()

        val (replaced, count) = WordReplacementEngine.replaceAllOccurrences("hello world", "", "replacement")
        assertThat(count).isEqualTo(0)
        assertThat(replaced).isEqualTo("hello world")
    }
}
