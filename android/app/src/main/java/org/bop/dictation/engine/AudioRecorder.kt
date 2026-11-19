package org.bop.dictation.engine

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

class AudioRecorder {

    enum class CaptureState { IDLE, RECORDING, PAUSED }

    companion object {
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    val vad = VoiceActivityDetector()

    private val _amplitudeFlow = MutableSharedFlow<Float>(extraBufferCapacity = 1)
    val amplitudeFlow: SharedFlow<Float> = _amplitudeFlow

    private val _autoCommitFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val autoCommitFlow: SharedFlow<Unit> = _autoCommitFlow

    private val audioDataStream = WipingByteArrayOutputStream()
    private var pcmDataSink: ((ByteArray, Int) -> Unit)? = null
    private val _captureState = MutableStateFlow(CaptureState.IDLE)
    val captureState: StateFlow<CaptureState> = _captureState.asStateFlow()
    private val _recordingInterrupted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val recordingInterrupted: SharedFlow<Unit> = _recordingInterrupted

    init {
        vad.onAutoCommit = {
            _autoCommitFlow.tryEmit(Unit)
        }
    }

    @Volatile
    var isRecording: Boolean = false
        private set

    @Volatile
    var isPaused: Boolean = false
        private set

    @SuppressLint("MissingPermission")
    @Synchronized
    fun startRecording(onPcmChunk: ((ByteArray, Int) -> Unit)? = null) {
        cancelRecording()
        pcmDataSink = onPcmChunk
        startHardwareCapture()
    }

    @Synchronized
    fun resumeRecording() {
        if (!isPaused) return
        isPaused = false
        try {
            startHardwareCapture()
        } catch (error: Throwable) {
            isPaused = true
            _captureState.value = CaptureState.PAUSED
            throw error
        }
    }

    @Synchronized
    fun pauseRecording() {
        if (!isRecording && audioRecord == null) return
        stopHardwareCapture()
        isPaused = true
        _captureState.value = CaptureState.PAUSED
    }

    private fun startHardwareCapture() {
        vad.reset()

        val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = (minBufferSize * 2).coerceAtLeast(3200)

        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            CHANNEL_CONFIG,
            AUDIO_FORMAT,
            bufferSize
        )

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("AudioRecord could not be initialized")
        }

        audioRecord = record
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            record.release()
            audioRecord = null
            throw IllegalStateException("Microphone is busy")
        }
        isRecording = true
        isPaused = false
        _captureState.value = CaptureState.RECORDING
        runCatching {
            val prefs = org.bop.dictation.BopApplication.instance.quickPhrasesPreferences
            vad.isEnabled = prefs.autoCommitEnabled
            vad.silenceThresholdMs = prefs.silenceThresholdMs
        }

        recordingJob = scope.launch {
            val buffer = ByteArray(1024)
            while (isActive && isRecording && audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val read = try {
                    audioRecord?.read(buffer, 0, buffer.size) ?: -1
                } catch (_: Exception) {
                    -1
                }
                if (read > 0) {
                    synchronized(audioDataStream) {
                        if (isRecording) audioDataStream.write(buffer, 0, read)
                    }
                    runCatching { pcmDataSink?.invoke(buffer, read) }.onFailure {
                        isRecording = false
                        isPaused = true
                        _captureState.value = CaptureState.PAUSED
                        _recordingInterrupted.tryEmit(Unit)
                    }

                    // Process Voice Activity Detection (VAD) for hands-free auto-commit
                    vad.processPcmChunk(buffer, read)

                    // Calculate RMS amplitude for UI visualizer
                    var sum = 0.0
                    var sampleCount = 0
                    var i = 0
                    while (i < read - 1) {
                        val sample = (buffer[i].toInt() and 0xFF or (buffer[i + 1].toInt() shl 8)).toShort()
                        sum += (sample * sample)
                        sampleCount++
                        i += 2
                    }
                    val rms = if (sampleCount > 0) sqrt(sum / sampleCount).toFloat() / 32768f else 0f
                    _amplitudeFlow.tryEmit(rms)
                } else if (read < 0 && isRecording) {
                    isRecording = false
                    isPaused = true
                    _captureState.value = CaptureState.PAUSED
                    _recordingInterrupted.tryEmit(Unit)
                    break
                }
            }
            if (isActive && isRecording && audioRecord?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                isRecording = false
                isPaused = true
                _captureState.value = CaptureState.PAUSED
                _recordingInterrupted.tryEmit(Unit)
            }
        }
    }

    @Synchronized
    fun stopRecording(): FloatArray {
        val pcmBytes = takeCapture()
        return try {
            convertPcm16ToNormalizedFloat(pcmBytes)
        } finally {
            pcmBytes.fill(0)
        }
    }

    @Synchronized
    fun cancelRecording() {
        takeCapture().fill(0)
    }

    fun restoreRecording(pcmBytes: ByteArray, onPcmChunk: ((ByteArray, Int) -> Unit)? = null) {
        cancelRecording()
        synchronized(audioDataStream) {
            audioDataStream.write(pcmBytes, 0, pcmBytes.size)
        }
        pcmDataSink = onPcmChunk
        isPaused = true
        _captureState.value = CaptureState.PAUSED
    }

    private fun takeCapture(): ByteArray {
        stopHardwareCapture()
        isPaused = false
        pcmDataSink = null
        _captureState.value = CaptureState.IDLE
        return synchronized(audioDataStream) {
            val pcmBytes = audioDataStream.toByteArray()
            audioDataStream.clearAndWipe()
            pcmBytes
        }
    }

    private fun stopHardwareCapture() {
        vad.reset()
        recordingJob?.cancel()
        recordingJob = null
        isRecording = false

        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {}
        audioRecord = null
    }

    /**
     * Returns a non-destructive snapshot of the currently recorded float samples
     * without stopping or clearing the ongoing audio stream.
     */
    fun getRecordedSamplesSnapshot(): FloatArray {
        val pcmBytes = synchronized(audioDataStream) {
            audioDataStream.toByteArray()
        }
        return convertPcm16ToNormalizedFloat(pcmBytes)
    }

    /**
     * Converts raw 16-bit Mono Little-Endian PCM byte array to [-1.0f, 1.0f] float samples.
     */
    fun convertPcm16ToNormalizedFloat(pcmBytes: ByteArray): FloatArray {
        val numSamples = pcmBytes.size / 2
        val floatSamples = FloatArray(numSamples)
        for (i in 0 until numSamples) {
            val byteIndex = i * 2
            val sample = (pcmBytes[byteIndex].toInt() and 0xFF or (pcmBytes[byteIndex + 1].toInt() shl 8)).toShort()
            floatSamples[i] = sample / 32768.0f
        }
        return floatSamples
    }

    private class WipingByteArrayOutputStream : ByteArrayOutputStream() {
        fun clearAndWipe() {
            buf.fill(0)
            reset()
        }
    }
}
