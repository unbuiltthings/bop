package org.bop.dictation.update

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class UpdateVerifierTest {

    @Test
    fun sha256OfKnownVector() {
        assertThat(UpdateVerifier.sha256Hex("abc".toByteArray()))
            .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    }

    @Test
    fun sha256OfFileMatchesByteArray() {
        val file = File.createTempFile("bop-update", ".apk").apply {
            writeBytes("bop".toByteArray())
            deleteOnExit()
        }

        assertThat(UpdateVerifier.sha256Hex(file))
            .isEqualTo(UpdateVerifier.sha256Hex("bop".toByteArray()))
    }
}
