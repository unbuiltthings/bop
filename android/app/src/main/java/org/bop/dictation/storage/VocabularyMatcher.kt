package org.bop.dictation.storage

data class VocabularySuggestion(
    val matchedText: String,
    val replacement: String,
    val start: Int,
    val end: Int,
    val source: String
)

object VocabularyMatcher {
    private val tokenPattern = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}+#._-]*")

    fun findSuggestions(text: String, terms: List<VocabularyTerm>, limit: Int = 3): List<VocabularySuggestion> {
        if (text.isBlank() || terms.isEmpty() || limit <= 0) return emptyList()
        val aliases = terms.flatMap { term ->
            (listOf(term.canonical) + term.variants).mapNotNull { alias ->
                val normalized = normalize(alias)
                if (normalized.length < 4) null else Alias(normalized, term)
            }
        }.distinctBy { it.normalized to it.term.canonical }
        if (aliases.isEmpty()) return emptyList()
        val tokens = tokenPattern.findAll(text).toList()
        val found = mutableListOf<VocabularySuggestion>()
        var tokenIndex = 0
        while (tokenIndex < tokens.size && found.size < limit) {
            var best: VocabularySuggestion? = null
            var bestTokenEnd = tokenIndex
            for (endIndex in tokenIndex until minOf(tokens.size, tokenIndex + 6)) {
                val start = tokens[tokenIndex].range.first
                val end = tokens[endIndex].range.last + 1
                val sourceText = text.substring(start, end)
                val normalized = normalize(sourceText)
                if (normalized.length < 4) continue
                val match = nearestAlias(normalized, aliases) ?: continue
                val canonical = match.term.canonical
                if (sourceText == canonical) continue
                if (best == null || endIndex > bestTokenEnd) {
                    best = VocabularySuggestion(
                        matchedText = sourceText,
                        replacement = canonical,
                        start = start,
                        end = end,
                        source = match.term.source
                    )
                    bestTokenEnd = endIndex
                }
            }
            if (best != null) {
                found += best
                tokenIndex = bestTokenEnd + 1
            } else {
                tokenIndex++
            }
        }
        return found
    }

    private fun nearestAlias(candidate: String, aliases: List<Alias>): Alias? {
        val maxDistance = when (candidate.length) {
            in 4..6 -> 1
            in 7..13 -> 2
            else -> 3
        }
        return aliases.asSequence()
            .filter { kotlin.math.abs(it.normalized.length - candidate.length) <= maxDistance }
            .map { it to editDistance(candidate, it.normalized, maxDistance) }
            .filter { (_, distance) -> distance <= maxDistance }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }

    private fun normalize(value: String): String = value.lowercase().filter(Char::isLetterOrDigit)

    private fun editDistance(left: String, right: String, stopAfter: Int): Int {
        if (kotlin.math.abs(left.length - right.length) > stopAfter) return stopAfter + 1
        var previous = IntArray(right.length + 1) { it }
        for (leftIndex in left.indices) {
            val current = IntArray(right.length + 1)
            current[0] = leftIndex + 1
            var rowMin = current[0]
            for (rightIndex in right.indices) {
                val substitution = if (left[leftIndex] == right[rightIndex]) 0 else 1
                current[rightIndex + 1] = minOf(
                    current[rightIndex] + 1,
                    previous[rightIndex + 1] + 1,
                    previous[rightIndex] + substitution
                )
                rowMin = minOf(rowMin, current[rightIndex + 1])
            }
            if (rowMin > stopAfter) return stopAfter + 1
            previous = current
        }
        return previous[right.length]
    }

    private data class Alias(val normalized: String, val term: VocabularyTerm)
}
