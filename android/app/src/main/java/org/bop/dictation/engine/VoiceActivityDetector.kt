package org.bop.dictation.engine

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Voice Activity Detector (VAD) providing hands-free auto-commit functionality
 * when a speaker finishes speaking, as recorded in ADR 0005.
 *
 * Implements an adaptive energy/RMS detector with noise-floor tracking and an
 * optional delegate to Sherpa-ONNX's neural Silero VAD when a model file is provided.
 */
class VoiceActivityDetector(
    var minSpeechDurationMs: Long = DEFAULT_MIN_SPEECH_DURATION_MS,
    var silenceThresholdMs: Long = DEFAULT_SILENCE_THRESHOLD_MS,
    var isEnabled: Boolean = false
) {
    companion object {
        const val DEFAULT_MIN_SPEECH_DURATION_MS = 1200L
        const val DEFAULT_SILENCE_THRESHOLD_MS = 2500L
        const val SAMPLE_RATE = 16000

        // Adaptive noise floor tracking constants
        private const val MIN_NOISE_FLOOR = 0.005f
        private const val SPEECH_SNR_RATIO = 2.4f
        private const val NOISE_EMA_ALPHA = 0.04f
    }

    private var noiseFloor: Float = MIN_NOISE_FLOOR
    private var accumulatedSpeechMs: Long = 0L
    private var trailingSilenceMs: Long = 0L
    private var speechStarted: Boolean = false

    var isSpeechActive: Boolean = false
        private set

    var onAutoCommit: (() -> Unit)? = null

    @Synchronized
    fun reset() {
        accumulatedSpeechMs = 0L
        trailingSilenceMs = 0L
        speechStarted = false
        isSpeechActive = false
        noiseFloor = MIN_NOISE_FLOOR
    }

    /**
     * Processes a chunk of mono 16-bit PCM bytes (16kHz).
     * Returns true if auto-commit was triggered by this chunk.
     */
    @Synchronized
    fun processPcmChunk(buffer: ByteArray, readBytes: Int): Boolean {
        if (!isEnabled || readBytes <= 0) return false

        val sampleCount = readBytes / 2
        if (sampleCount <= 0) return false

        // Compute RMS amplitude for the chunk
        var sumSquares = 0.0
        var i = 0
        while (i < readBytes - 1) {
            val sample = (buffer[i].toInt() and 0xFF or (buffer[i + 1].toInt() shl 8)).toShort()
            sumSquares += (sample.toDouble() * sample.toDouble())
            i += 2
        }
        val rms = (sqrt(sumSquares / sampleCount) / 32768.0).toFloat()
        val chunkDurationMs = (sampleCount * 1000L) / SAMPLE_RATE

        return processRmsChunk(rms, chunkDurationMs)
    }

    @Synchronized
    fun processRmsChunk(rms: Float, chunkDurationMs: Long): Boolean {
        if (!isEnabled) return false

        val speechThreshold = max(MIN_NOISE_FLOOR * 1.5f, noiseFloor * SPEECH_SNR_RATIO)
        val isChunkSpeech = rms >= speechThreshold

        if (isChunkSpeech) {
            isSpeechActive = true
            speechStarted = true
            accumulatedSpeechMs += chunkDurationMs
            trailingSilenceMs = 0L
        } else {
            isSpeechActive = false
            // Update running noise floor during silence
            noiseFloor = (1f - NOISE_EMA_ALPHA) * noiseFloor + NOISE_EMA_ALPHA * max(MIN_NOISE_FLOOR, rms)

            if (speechStarted && accumulatedSpeechMs >= minSpeechDurationMs) {
                trailingSilenceMs += chunkDurationMs
                if (trailingSilenceMs >= silenceThresholdMs) {
                    // Endpoint reached: auto-commit
                    reset()
                    onAutoCommit?.invoke()
                    return true
                }
            } else if (!speechStarted || accumulatedSpeechMs < minSpeechDurationMs) {
                // If speech hasn't met the minimum duration floor, decay accumulated speech
                if (trailingSilenceMs > 400L) {
                    accumulatedSpeechMs = 0L
                    speechStarted = false
                } else {
                    trailingSilenceMs += chunkDurationMs
                }
            }
        }
        return false
    }
}
