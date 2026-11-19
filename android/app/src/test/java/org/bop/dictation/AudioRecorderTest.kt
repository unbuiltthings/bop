package org.bop.dictation

import com.google.common.truth.Truth.assertThat
import org.bop.dictation.engine.AudioRecorder
import org.junit.Test

class AudioRecorderTest {

    @Test
    fun testPcm16Conversion() {
        val recorder = AudioRecorder()

        // 3 samples: 0, 32767 (max positive), -32768 (min negative)
        // Little endian:
        // 0 -> 0x00, 0x00
        // 32767 (0x7FFF) -> 0xFF, 0x7F
        // -32768 (0x8000) -> 0x00, 0x80
        val pcmBytes = byteArrayOf(
            0x00, 0x00,
            0xFF.toByte(), 0x7F.toByte(),
            0x00, 0x80.toByte()
        )

        val floats = recorder.convertPcm16ToNormalizedFloat(pcmBytes)

        assertThat(floats.size).isEqualTo(3)
        assertThat(floats[0]).isWithin(0.001f).of(0.0f)
        assertThat(floats[1]).isWithin(0.001f).of(1.0f)
        assertThat(floats[2]).isWithin(0.001f).of(-1.0f)
    }
}
