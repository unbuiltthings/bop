package org.bop.dictation.engine

import org.bop.dictation.storage.VocabularyTerm

enum class CandidateSource {
    ACOUSTIC_CONFUSION,
    VOCABULARY,
    SOUNDEX_PHONETIC,
    SPELLCHECK
}

data class ReplacementCandidate(
    val text: String,
    val source: CandidateSource,
    val score: Int = 0
)

object WordReplacementEngine {

    private val tokenPattern = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}+#._-]*")

    // Common ASR confusion pairs & homophones (lowercase mapped to list of alternatives)
    private val confusionTable: Map<String, List<String>> = mapOf(
        "their" to listOf("there", "they're"),
        "there" to listOf("their", "they're"),
        "they're" to listOf("there", "their"),
        "weather" to listOf("whether"),
        "whether" to listOf("weather"),
        "affect" to listOf("effect"),
        "effect" to listOf("affect"),
        "accept" to listOf("except"),
        "except" to listOf("accept"),
        "its" to listOf("it's"),
        "it's" to listOf("its"),
        "your" to listOf("you're"),
        "you're" to listOf("your"),
        "whose" to listOf("who's"),
        "who's" to listOf("whose"),
        "then" to listOf("than"),
        "than" to listOf("then"),
        "lose" to listOf("loose"),
        "loose" to listOf("lose"),
        "lead" to listOf("led"),
        "led" to listOf("lead"),
        "passed" to listOf("past"),
        "past" to listOf("passed"),
        "principal" to listOf("principle"),
        "principle" to listOf("principal"),
        "break" to listOf("brake"),
        "brake" to listOf("break"),
        "buy" to listOf("by", "bye"),
        "by" to listOf("buy", "bye"),
        "bye" to listOf("buy", "by"),
        "to" to listOf("too", "two"),
        "too" to listOf("to", "two"),
        "two" to listOf("to", "too"),
        "here" to listOf("hear"),
        "hear" to listOf("here"),
        "hole" to listOf("whole"),
        "whole" to listOf("hole"),
        "hour" to listOf("our"),
        "our" to listOf("hour"),
        "knew" to listOf("new"),
        "new" to listOf("knew"),
        "knight" to listOf("night"),
        "night" to listOf("knight"),
        "know" to listOf("no"),
        "no" to listOf("know"),
        "piece" to listOf("peace"),
        "peace" to listOf("piece"),
        "plain" to listOf("plane"),
        "plane" to listOf("plain"),
        "poor" to listOf("pour"),
        "pour" to listOf("poor"),
        "right" to listOf("write", "rite"),
        "write" to listOf("right"),
        "cite" to listOf("site", "sight"),
        "site" to listOf("cite", "sight"),
        "sight" to listOf("site", "cite"),
        "role" to listOf("roll"),
        "roll" to listOf("role"),
        "root" to listOf("route"),
        "route" to listOf("root"),
        "scene" to listOf("seen"),
        "seen" to listOf("scene"),
        "sea" to listOf("see"),
        "see" to listOf("sea"),
        "sole" to listOf("soul"),
        "soul" to listOf("sole"),
        "son" to listOf("sun"),
        "sun" to listOf("son"),
        "stair" to listOf("stare"),
        "stare" to listOf("stair"),
        "steal" to listOf("steel"),
        "steel" to listOf("steal"),
        "suite" to listOf("sweet"),
        "sweet" to listOf("suite"),
        "tail" to listOf("tale"),
        "tale" to listOf("tail"),
        "wait" to listOf("weight"),
        "weight" to listOf("wait"),
        "weak" to listOf("week"),
        "week" to listOf("weak"),
        "wear" to listOf("where"),
        "where" to listOf("wear"),
        "which" to listOf("witch"),
        "witch" to listOf("which"),
        "wood" to listOf("would"),
        "would" to listOf("wood"),
        "bare" to listOf("bear"),
        "bear" to listOf("bare"),
        "course" to listOf("coarse"),
        "coarse" to listOf("course"),
        "ensure" to listOf("insure"),
        "insure" to listOf("ensure"),
        "fair" to listOf("fare"),
        "fare" to listOf("fair"),
        "forth" to listOf("fourth"),
        "fourth" to listOf("forth"),
        "heal" to listOf("heel", "he'll"),
        "heel" to listOf("heal"),
        "peak" to listOf("peek", "pique"),
        "peek" to listOf("peak"),
        "pique" to listOf("peak"),
        "pray" to listOf("prey"),
        "prey" to listOf("pray"),
        "sail" to listOf("sale"),
        "sale" to listOf("sail"),
        "seam" to listOf("seem"),
        "seem" to listOf("seam"),
        "stationary" to listOf("stationery"),
        "stationery" to listOf("stationary"),
        "waist" to listOf("waste"),
        "waste" to listOf("waist"),
        // Tech sound-alikes
        "darker" to listOf("Docker"),
        "docker" to listOf("darker", "doctor"),
        "doctor" to listOf("Docker", "darker"),
        "cache" to listOf("cash"),
        "cash" to listOf("cache"),
        "queue" to listOf("cue", "Q"),
        "cue" to listOf("queue"),
        "byte" to listOf("bite"),
        "bite" to listOf("byte"),
        "kernel" to listOf("colonel"),
        "colonel" to listOf("kernel"),
        "sudo" to listOf("pseudo"),
        "pseudo" to listOf("sudo"),
        "sync" to listOf("sink"),
        "sink" to listOf("sync")
    )

    /**
     * Finds alternate word candidates for a user-selected text snippet.
     */
    fun findCandidates(
        selectedText: String,
        terms: List<VocabularyTerm> = emptyList(),
        additionalSpellcheckSuggestions: List<String> = emptyList(),
        limit: Int = 5
    ): List<ReplacementCandidate> {
        val trimmed = selectedText.trim()
        if (trimmed.isEmpty() || trimmed.length > 50) return emptyList()

        val normalized = trimmed.lowercase().filter { it.isLetterOrDigit() }
        if (normalized.isEmpty()) return emptyList()

        val results = mutableMapOf<String, ReplacementCandidate>()

        // 1. Acoustic / Homophone table
        val confusionMatches = confusionTable[normalized] ?: confusionTable[trimmed.lowercase()]
        confusionMatches?.forEach { alt ->
            val cased = applyCasing(trimmed, alt)
            if (!cased.equals(trimmed, ignoreCase = true)) {
                results[cased.lowercase()] = ReplacementCandidate(
                    text = cased,
                    source = CandidateSource.ACOUSTIC_CONFUSION,
                    score = 100
                )
            }
        }

        // 2. Vocabulary repository matches (Personal + Dev packs)
        for (term in terms) {
            val canonicalNorm = term.canonical.lowercase().filter { it.isLetterOrDigit() }
            val variantNorms = term.variants.map { it.lowercase().filter(Char::isLetterOrDigit) }

            // Check if selected matches a known variant of this canonical
            if (variantNorms.contains(normalized)) {
                val cased = applyCasing(trimmed, term.canonical, preserveReplacementCasing = true)
                if (!cased.equals(trimmed, ignoreCase = true)) {
                    results[cased.lowercase()] = ReplacementCandidate(
                        text = cased,
                        source = CandidateSource.VOCABULARY,
                        score = 95
                    )
                }
            } else if (normalized.length >= 4) {
                // Check fuzzy distance to canonical or variants
                val targets = listOf(term.canonical) + term.variants
                for (target in targets) {
                    val targetNorm = target.lowercase().filter(Char::isLetterOrDigit)
                    val distance = editDistance(normalized, targetNorm, maxDistance = 2)
                    if (distance in 1..2) {
                        val cased = applyCasing(trimmed, term.canonical, preserveReplacementCasing = true)
                        if (!cased.equals(trimmed, ignoreCase = true)) {
                            val candidate = results[cased.lowercase()]
                            val newScore = 90 - (distance * 10)
                            if (candidate == null || newScore > candidate.score) {
                                results[cased.lowercase()] = ReplacementCandidate(
                                    text = cased,
                                    source = CandidateSource.VOCABULARY,
                                    score = newScore
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Soundex phonetic matching against available confusion words & vocabulary
        val soundexCode = computeSoundex(normalized)
        if (soundexCode.isNotEmpty()) {
            for ((key, alts) in confusionTable) {
                if (key != normalized && computeSoundex(key) == soundexCode) {
                    for (alt in alts + key) {
                        val cased = applyCasing(trimmed, alt)
                        if (!cased.equals(trimmed, ignoreCase = true) && !results.containsKey(cased.lowercase())) {
                            results[cased.lowercase()] = ReplacementCandidate(
                                text = cased,
                                source = CandidateSource.SOUNDEX_PHONETIC,
                                score = 70
                            )
                        }
                    }
                }
            }
        }

        // 4. Android SpellCheck additions
        additionalSpellcheckSuggestions.forEach { suggestion ->
            val cased = applyCasing(trimmed, suggestion.trim())
            if (!cased.equals(trimmed, ignoreCase = true) && !results.containsKey(cased.lowercase())) {
                results[cased.lowercase()] = ReplacementCandidate(
                    text = cased,
                    source = CandidateSource.SPELLCHECK,
                    score = 60
                )
            }
        }

        return results.values
            .sortedByDescending { it.score }
            .take(limit)
    }

    /**
     * Preserves original word casing (UPPERCASE, TitleCase, or lowercase) when applying replacement,
     * unless preserveReplacementCasing is true (e.g. for proper nouns / vocabulary terms).
     */
    fun applyCasing(
        original: String,
        replacement: String,
        preserveReplacementCasing: Boolean = false
    ): String {
        if (original.isEmpty() || replacement.isEmpty()) return replacement
        val lettersOnly = original.filter { it.isLetter() }
        if (lettersOnly.isEmpty()) return replacement

        if (lettersOnly.all { it.isUpperCase() }) {
            return replacement.uppercase()
        }

        if (preserveReplacementCasing) {
            return replacement
        }

        return when {
            lettersOnly.first().isUpperCase() -> {
                replacement.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            lettersOnly.all { it.isLowerCase() } -> replacement.lowercase()
            else -> replacement
        }
    }

    /**
     * Replaces all whole-word occurrences of targetWord in fullText with replacement,
     * preserving each occurrence's casing.
     * Returns the transformed text and count of replacements made.
     */
    fun replaceAllOccurrences(
        fullText: String,
        targetWord: String,
        replacement: String
    ): Pair<String, Int> {
        val trimmed = targetWord.trim()
        if (trimmed.isEmpty() || fullText.isEmpty()) return fullText to 0

        // Strict word boundary pattern: \b<targetWord>\b
        val regex = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(trimmed) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        var count = 0
        val replaced = regex.replace(fullText) { matchResult ->
            count++
            applyCasing(matchResult.value, replacement)
        }
        return replaced to count
    }

    /**
     * American Soundex implementation.
     */
    fun computeSoundex(word: String): String {
        val clean = word.uppercase().filter { it in 'A'..'Z' }
        if (clean.isEmpty()) return ""

        val firstLetter = clean[0]
        val codes = buildString {
            for (i in 1 until clean.length) {
                val code = when (clean[i]) {
                    'B', 'F', 'P', 'V' -> '1'
                    'C', 'G', 'J', 'K', 'Q', 'S', 'X', 'Z' -> '2'
                    'D', 'T' -> '3'
                    'L' -> '4'
                    'M', 'N' -> '5'
                    'R' -> '6'
                    else -> '0' // A, E, I, O, U, H, W, Y
                }
                if (code != '0' && (isEmpty() || code != last())) {
                    append(code)
                }
            }
        }

        return (firstLetter + codes).padEnd(4, '0').take(4)
    }

    private fun editDistance(left: String, right: String, maxDistance: Int): Int {
        if (kotlin.math.abs(left.length - right.length) > maxDistance) return maxDistance + 1
        var previous = IntArray(right.length + 1) { it }
        for (i in left.indices) {
            val current = IntArray(right.length + 1)
            current[0] = i + 1
            var rowMin = current[0]
            for (j in right.indices) {
                val cost = if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + cost
                )
                rowMin = minOf(rowMin, current[j + 1])
            }
            if (rowMin > maxDistance) return maxDistance + 1
            previous = current
        }
        return previous[right.length]
    }
}
