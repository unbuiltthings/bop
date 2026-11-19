package org.bop.dictation.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

object AudioFileDecoder {

    private const val TARGET_SAMPLE_RATE = 16000

    /**
     * Decodes an audio file from a content/file Uri into 16kHz mono float samples
     * using Android's built-in MediaExtractor and MediaCodec.
     */
    suspend fun decodeToMono16kFloat(context: Context, audioUri: Uri): FloatArray = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, audioUri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = trackFormat
                    break
                }
            }

            if (audioTrackIndex == -1 || format == null) {
                return@withContext FloatArray(0)
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext FloatArray(0)
            val inputSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1

            val codec = MediaCodec.createDecoderByType(mime)
            val pcmOutStream = ByteArrayOutputStream()

            try {
                codec.configure(format, null, null, 0)
                codec.start()

                val info = MediaCodec.BufferInfo()
                var isEos = false
                val timeoutUs = 5000L

                while (!isEos) {
                    val inIndex = codec.dequeueInputBuffer(timeoutUs)
                    if (inIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                isEos = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    var outIndex = codec.dequeueOutputBuffer(info, timeoutUs)
                    while (outIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outIndex)
                        if (outputBuffer != null && info.size > 0) {
                            outputBuffer.position(info.offset)
                            outputBuffer.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            outputBuffer.get(chunk)
                            pcmOutStream.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            isEos = true
                            break
                        }
                        outIndex = codec.dequeueOutputBuffer(info, 0)
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }

            val rawPcmBytes = pcmOutStream.toByteArray()
            if (rawPcmBytes.isEmpty()) return@withContext FloatArray(0)

            // Convert to mono 16kHz float array
            convertPcmBytesToMono16kFloat(rawPcmBytes, inputSampleRate, channelCount)
        } catch (t: Throwable) {
            android.util.Log.e("Bop", "Error decoding audio Uri $audioUri: ${t.message}", t)
            FloatArray(0)
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun convertPcmBytesToMono16kFloat(
        pcmBytes: ByteArray,
        srcSampleRate: Int,
        channels: Int
    ): FloatArray {
        val totalSourceSamples = pcmBytes.size / (2 * channels)
        if (totalSourceSamples <= 0) return FloatArray(0)

        // 1. Extract to mono float array at srcSampleRate
        val monoSrcFloats = FloatArray(totalSourceSamples)
        var byteIdx = 0
        for (i in 0 until totalSourceSamples) {
            var channelSum = 0f
            for (ch in 0 until channels) {
                if (byteIdx + 1 < pcmBytes.size) {
                    val s = (pcmBytes[byteIdx].toInt() and 0xFF or (pcmBytes[byteIdx + 1].toInt() shl 8)).toShort()
                    channelSum += s / 32768f
                }
                byteIdx += 2
            }
            monoSrcFloats[i] = channelSum / channels
        }

        // 2. Resample to 16kHz if needed (linear interpolation)
        if (srcSampleRate == TARGET_SAMPLE_RATE) {
            return monoSrcFloats
        }

        val resampledSize = (totalSourceSamples.toDouble() * TARGET_SAMPLE_RATE / srcSampleRate).toInt()
        if (resampledSize <= 0) return FloatArray(0)
        val resampledFloats = FloatArray(resampledSize)
        val ratio = srcSampleRate.toDouble() / TARGET_SAMPLE_RATE

        for (i in 0 until resampledSize) {
            val srcPos = i * ratio
            val srcIdx = srcPos.toInt()
            val frac = (srcPos - srcIdx).toFloat()

            val s1 = if (srcIdx < monoSrcFloats.size) monoSrcFloats[srcIdx] else 0f
            val s2 = if (srcIdx + 1 < monoSrcFloats.size) monoSrcFloats[srcIdx + 1] else s1
            resampledFloats[i] = s1 + frac * (s2 - s1)
        }

        return resampledFloats
    }
}
