package org.bop.dictation.engine

import java.util.Locale

enum class VoiceAction {
    NONE,
    CANCEL_UTTERANCE,
    UNDO,
    CLEAR_ALL,
    SUBMIT
}

data class ActionChipCandidate(
    val action: VoiceAction,
    val label: String,
    val confidence: Float
)

data class ParsedVoiceResult(
    val processedText: String,
    val action: VoiceAction = VoiceAction.NONE,
    val actionChip: ActionChipCandidate? = null,
    val confidence: Float = 1.0f
)

/**
 * Hybrid parser for structural voice formatting and editor actions.
 * Employs deterministic normalization for punctuation and breaks, paired with an on-device
 * Calibrated Decision Model (CDM) to classify command intent, as defined in ADR 0010 and ADR 0011.
 */
object VoiceCommandParser {

    private val STANDALONE_CANCEL_PATTERNS = listOf(
        Regex("^(scratch that|delete that|cancel that|nevermind|never mind)\\.?$", RegexOption.IGNORE_CASE)
    )

    private val STANDALONE_UNDO_PATTERNS = listOf(
        Regex("^(undo|undo that)\\.?$", RegexOption.IGNORE_CASE)
    )

    private val STANDALONE_CLEAR_PATTERNS = listOf(
        Regex("^(clear all|delete all|clear text)\\.?$", RegexOption.IGNORE_CASE)
    )

    private val STANDALONE_SUBMIT_PATTERNS = listOf(
        Regex("^(send|submit)\\.?$", RegexOption.IGNORE_CASE)
    )

    // Trailing command patterns (e.g. "... see you tomorrow scratch that")
    private val TRAILING_CANCEL_REGEX = Regex("[ \\t,]+(scratch that|delete that|cancel that|never mind)\\.?$", RegexOption.IGNORE_CASE)
    private val TRAILING_SUBMIT_REGEX = Regex("[ \\t,]+(send|submit)\\.?$", RegexOption.IGNORE_CASE)

    private val CANDIDATE_ACTION_TRIGGERS = listOf(
        "scratch that", "cancel that", "delete that", "nevermind", "never mind",
        "undo", "clear all", "delete all", "clear text", "send", "submit"
    )

    fun parse(rawText: String): ParsedVoiceResult = parseDeterministic(rawText)

    suspend fun parse(
        rawText: String,
        decisionEngine: DecisionEngine?
    ): ParsedVoiceResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return ParsedVoiceResult("", VoiceAction.NONE)
        }

        val normalized = normalizeStructuralFormatting(trimmed)

        if (decisionEngine == null || !hasCandidateTriggers(trimmed)) {
            return parseDeterministic(trimmed, preNormalized = normalized)
        }

        val options = listOf("CANCEL_UTTERANCE", "UNDO", "CLEAR_ALL", "SUBMIT", "DICTATED_TEXT")
        val choice = decisionEngine.choice(trimmed, options)

        return when (choice.selected) {
            "CANCEL_UTTERANCE" -> {
                if (choice.usedNeuralModel) return actionChipOrText(normalized, VoiceAction.CANCEL_UTTERANCE, "Discard recording?", choice.confidence)
                if (choice.confidence >= DecisionEngine.DESTRUCTIVE_COMMAND_THRESHOLD) {
                    ParsedVoiceResult("", VoiceAction.CANCEL_UTTERANCE, confidence = choice.confidence)
                } else if (choice.confidence >= DecisionEngine.BORDERLINE_ACTION_CHIP_THRESHOLD) {
                    val candidate = ActionChipCandidate(
                        action = VoiceAction.CANCEL_UTTERANCE,
                        label = "Discard recording?",
                        confidence = choice.confidence
                    )
                    ParsedVoiceResult(normalized, VoiceAction.NONE, actionChip = candidate, confidence = choice.confidence)
                } else {
                    ParsedVoiceResult(normalized, VoiceAction.NONE, confidence = choice.confidence)
                }
            }
            "UNDO" -> {
                if (choice.usedNeuralModel) return actionChipOrText(normalized, VoiceAction.UNDO, "Undo?", choice.confidence)
                if (choice.confidence >= DecisionEngine.DESTRUCTIVE_COMMAND_THRESHOLD) {
                    ParsedVoiceResult("", VoiceAction.UNDO, confidence = choice.confidence)
                } else if (choice.confidence >= DecisionEngine.BORDERLINE_ACTION_CHIP_THRESHOLD) {
                    val candidate = ActionChipCandidate(
                        action = VoiceAction.UNDO,
                        label = "Undo?",
                        confidence = choice.confidence
                    )
                    ParsedVoiceResult(normalized, VoiceAction.NONE, actionChip = candidate, confidence = choice.confidence)
                } else {
                    ParsedVoiceResult(normalized, VoiceAction.NONE, confidence = choice.confidence)
                }
            }
            "CLEAR_ALL" -> {
                if (choice.usedNeuralModel) return actionChipOrText(normalized, VoiceAction.CLEAR_ALL, "Clear text?", choice.confidence)
                if (choice.confidence >= DecisionEngine.DESTRUCTIVE_COMMAND_THRESHOLD) {
                    ParsedVoiceResult("", VoiceAction.CLEAR_ALL, confidence = choice.confidence)
                } else if (choice.confidence >= DecisionEngine.BORDERLINE_ACTION_CHIP_THRESHOLD) {
                    val candidate = ActionChipCandidate(
                        action = VoiceAction.CLEAR_ALL,
                        label = "Clear text?",
                        confidence = choice.confidence
                    )
                    ParsedVoiceResult(normalized, VoiceAction.NONE, actionChip = candidate, confidence = choice.confidence)
                } else {
                    ParsedVoiceResult(normalized, VoiceAction.NONE, confidence = choice.confidence)
                }
            }
            "SUBMIT" -> {
                if (choice.usedNeuralModel) return actionChipOrText(normalized, VoiceAction.SUBMIT, "Submit?", choice.confidence)
                if (choice.confidence >= 0.70f) {
                    val cleanText = if (TRAILING_SUBMIT_REGEX.containsMatchIn(normalized)) {
                        normalized.replace(TRAILING_SUBMIT_REGEX, "").trim()
                    } else if (normalized.equals("send", ignoreCase = true) || normalized.equals("submit", ignoreCase = true)) {
                        ""
                    } else {
                        normalized
                    }
                    ParsedVoiceResult(cleanText, VoiceAction.SUBMIT, confidence = choice.confidence)
                } else {
                    ParsedVoiceResult(normalized, VoiceAction.NONE, confidence = choice.confidence)
                }
            }
            else -> {
                ParsedVoiceResult(normalized, VoiceAction.NONE, confidence = choice.confidence)
            }
        }
    }

    private fun actionChipOrText(
        text: String,
        action: VoiceAction,
        label: String,
        confidence: Float
    ): ParsedVoiceResult {
        // Generative CDM scores are not calibrated. Present its proposed action for explicit
        // confirmation instead of treating a raw score as authority to execute it.
        val chip = ActionChipCandidate(action, label, confidence)
        return ParsedVoiceResult(text, actionChip = chip, confidence = confidence)
    }

    private fun hasCandidateTriggers(text: String): Boolean {
        val lower = text.lowercase()
        return CANDIDATE_ACTION_TRIGGERS.any { lower.contains(it) }
    }

    fun parseDeterministic(rawText: String, preNormalized: String? = null): ParsedVoiceResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return ParsedVoiceResult("", VoiceAction.NONE)
        }

        // 1. Check standalone action commands
        for (pattern in STANDALONE_CANCEL_PATTERNS) {
            if (pattern.matches(trimmed)) {
                return ParsedVoiceResult("", VoiceAction.CANCEL_UTTERANCE)
            }
        }
        for (pattern in STANDALONE_UNDO_PATTERNS) {
            if (pattern.matches(trimmed)) {
                return ParsedVoiceResult("", VoiceAction.UNDO)
            }
        }
        for (pattern in STANDALONE_CLEAR_PATTERNS) {
            if (pattern.matches(trimmed)) {
                return ParsedVoiceResult("", VoiceAction.CLEAR_ALL)
            }
        }
        for (pattern in STANDALONE_SUBMIT_PATTERNS) {
            if (pattern.matches(trimmed)) {
                return ParsedVoiceResult("", VoiceAction.SUBMIT)
            }
        }

        // 2. Check trailing action commands
        if (TRAILING_CANCEL_REGEX.containsMatchIn(trimmed)) {
            return ParsedVoiceResult("", VoiceAction.CANCEL_UTTERANCE)
        }

        var text = preNormalized ?: normalizeStructuralFormatting(trimmed)
        var action = VoiceAction.NONE

        if (TRAILING_SUBMIT_REGEX.containsMatchIn(text)) {
            text = text.replace(TRAILING_SUBMIT_REGEX, "").trim()
            action = VoiceAction.SUBMIT
        }

        return ParsedVoiceResult(text, action)
    }

    private fun normalizeStructuralFormatting(rawText: String): String {
        var text = rawText

        // 1. Normalize spoken punctuation tokens if transcribed literally
        text = text
            .replace(Regex("(?i)[ \\t]*\\bperiod\\b[ \\t]*"), ". ")
            .replace(Regex("(?i)[ \\t]*\\bfull stop\\b[ \\t]*"), ". ")
            .replace(Regex("(?i)[ \\t]*\\bcomma\\b[ \\t]*"), ", ")
            .replace(Regex("(?i)[ \\t]*\\bquestion mark\\b[ \\t]*"), "? ")
            .replace(Regex("(?i)[ \\t]*\\bexclamation (mark|point)\\b[ \\t]*"), "! ")
            .replace(Regex("(?i)[ \\t]*\\bcolon\\b[ \\t]*"), ": ")
            .replace(Regex("(?i)[ \\t]*\\bsemicolon\\b[ \\t]*"), "; ")

        // 2. Apply structural markers (new line, new paragraph)
        text = text
            .replace(Regex("(?i)[ \\t]*\\b(new paragraph|next paragraph)\\b[ \\t]*"), "\n\n")
            .replace(Regex("(?i)[ \\t]*\\b(new line|next line)\\b[ \\t]*"), "\n")

        // 3. Clean whitespace artifacts
        text = text
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n[ \\t]+"), "\n")
            .replace(Regex("[ \\t]+([.,!?;:])"), "$1")
            .replace(Regex("([.,!?;:])(?=[a-zA-Z0-9])"), "$1 ")
            .replace(Regex("[ \\t]+"), " ")
            .trim()

        // 4. Capitalize sentence beginnings
        return capitalizeSentences(text)
    }

    private fun capitalizeSentences(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        var capitalizeNext = true

        for (ch in input) {
            if (capitalizeNext && ch.isLetter()) {
                sb.append(ch.titlecase(Locale.getDefault()))
                capitalizeNext = false
            } else {
                sb.append(ch)
                if (ch == '.' || ch == '?' || ch == '!' || ch == '\n') {
                    capitalizeNext = true
                }
            }
        }
        return sb.toString()
    }
}
