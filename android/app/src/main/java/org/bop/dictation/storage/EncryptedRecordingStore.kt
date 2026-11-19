package org.bop.dictation.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted, app-private write-ahead storage for the active voice-keyboard recording. */
class EncryptedRecordingStore(context: Context) {
    companion object {
        const val RECOVERY_WINDOW_MS = 30 * 60 * 1000L
        private const val KEY_ALIAS = "bop_ime_recording_v1"
        private const val PREFS = "ime_recording_recovery"
        private const val KEY_FILE = "file"
        private const val KEY_UPDATED_AT = "updated_at"
        private const val KEY_PAUSED = "paused"
        private const val FLUSH_BLOCK_BYTES = 32 * 1024
        private const val IV_SIZE = 12
        private const val TAG_BITS = 128
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val directory = File(appContext.noBackupFilesDir, "ime-recordings").apply { mkdirs() }
    private var block = WipingBlock(FLUSH_BLOCK_BYTES)
    private var currentFile: File? = null

    @Synchronized
    fun begin(): Boolean {
        expireIfNeeded()
        if (prefs.getString(KEY_FILE, null) != null) return false
        val file = File(directory, "${System.currentTimeMillis()}.pcm.enc")
        if (!file.createNewFile()) return false
        currentFile = file
        prefs.edit()
            .putString(KEY_FILE, file.name)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .putBoolean(KEY_PAUSED, false)
            .apply()
        return true
    }

    @Synchronized
    fun append(pcm: ByteArray, length: Int) {
        if (prefs.getString(KEY_FILE, null) == null || length <= 0) return
        var offset = 0
        while (offset < length) {
            val count = minOf(FLUSH_BLOCK_BYTES - block.size(), length - offset)
            block.write(pcm, offset, count)
            offset += count
            if (block.size() >= FLUSH_BLOCK_BYTES) flushBlock()
        }
    }

    @Synchronized
    fun pause() {
        flushBlock()
        prefs.edit().putBoolean(KEY_PAUSED, true).putLong(KEY_UPDATED_AT, System.currentTimeMillis()).apply()
    }

    @Synchronized
    fun resume() {
        if (prefs.getString(KEY_FILE, null) != null) {
            prefs.edit().putBoolean(KEY_PAUSED, false).putLong(KEY_UPDATED_AT, System.currentTimeMillis()).apply()
        }
    }

    @Synchronized
    fun hasRecoverableRecording(): Boolean {
        expireIfNeeded()
        return prefs.getString(KEY_FILE, null)?.let { File(directory, it).isFile } == true
    }

    @Synchronized
    fun readRecoverablePcm(): ByteArray? {
        expireIfNeeded()
        val name = prefs.getString(KEY_FILE, null) ?: return null
        val file = File(directory, name)
        if (!file.isFile) {
            delete()
            return null
        }
        flushBlock()
        return decrypt(file)
    }

    @Synchronized
    fun delete() {
        flushBlock()
        currentFile?.delete()
        currentFile = null
        prefs.getString(KEY_FILE, null)?.let { File(directory, it).delete() }
        prefs.edit().clear().apply()
        block.clearAndWipe()
        block = WipingBlock(FLUSH_BLOCK_BYTES)
    }

    @Synchronized
    fun expireIfNeeded(now: Long = System.currentTimeMillis()) {
        val name = prefs.getString(KEY_FILE, null) ?: return
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (updatedAt == 0L || now - updatedAt > RECOVERY_WINDOW_MS) {
            File(directory, name).delete()
            currentFile = null
            prefs.edit().clear().apply()
            block.clearAndWipe()
            block = WipingBlock(FLUSH_BLOCK_BYTES)
        }
    }

    private fun flushBlock() {
        if (block.size() == 0) return
        val file = currentFile ?: prefs.getString(KEY_FILE, null)?.let { File(directory, it) } ?: return
        val plain = block.toByteArray()
        block.clearAndWipe()
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val encrypted = cipher.doFinal(plain)
            DataOutputStream(BufferedOutputStream(FileOutputStream(file, true))).use { output ->
                output.writeInt(encrypted.size)
                output.writeInt(cipher.iv.size)
                output.write(cipher.iv)
                output.write(encrypted)
                output.flush()
            }
            FileOutputStream(file, true).use { it.fd.sync() }
            prefs.edit().putLong(KEY_UPDATED_AT, System.currentTimeMillis()).apply()
            encrypted.fill(0)
        } finally {
            plain.fill(0)
        }
    }

    private fun decrypt(file: File): ByteArray? = runCatching {
        val output = ByteArrayOutputStream()
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
            while (true) {
                val cipherSize = try {
                    input.readInt()
                } catch (_: EOFException) {
                    break
                }
                val ivSize = input.readInt()
                if (cipherSize < TAG_BITS / 8 || ivSize != IV_SIZE || cipherSize > FLUSH_BLOCK_BYTES + TAG_BITS / 8) break
                val iv = ByteArray(ivSize)
                val encrypted = ByteArray(cipherSize)
                try {
                    input.readFully(iv)
                    input.readFully(encrypted)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
                    val plain = cipher.doFinal(encrypted)
                    output.write(plain)
                    plain.fill(0)
                } catch (_: Exception) {
                    break
                } finally {
                    iv.fill(0)
                    encrypted.fill(0)
                }
            }
        }
        output.toByteArray()
    }.getOrNull()

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private class WipingBlock(initialSize: Int) : ByteArrayOutputStream(initialSize) {
        fun clearAndWipe() {
            buf.fill(0)
            reset()
        }
    }
}
