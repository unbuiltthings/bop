package org.bop.dictation.storage

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import org.bop.dictation.models.ModelMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Dns
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed class DownloadState {
    object Idle : DownloadState()
    data class Downloading(
        val progress: Float, // 0.0 to 1.0
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val currentFileName: String
    ) : DownloadState()
    data class Completed(val modelId: String, val dir: File) : DownloadState()
    data class Failed(val error: String) : DownloadState()
}

class ModelDownloader(
    private val context: Context,
    private val storageManager: ModelStorageManager,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
) {

    fun downloadModel(model: ModelMetadata, wifiOnly: Boolean = false): Flow<DownloadState> = flow {
        try {
            val targetDir = storageManager.getModelDir(model.id)
            val totalExpectedBytes = model.files.sumOf { it.sizeBytes }
            var cumulativeBytesDownloaded = 0L

            emit(DownloadState.Downloading(0f, 0L, totalExpectedBytes, "Initializing..."))

            val downloadClient = if (wifiOnly) {
                val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val wifiNetwork = connectivity.activeNetwork
                    ?.takeIf { network ->
                        connectivity.getNetworkCapabilities(network)
                            ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                    }
                    ?: run {
                        emit(DownloadState.Failed("Connect to Wi-Fi to download this model."))
                        return@flow
                    }
                client.newBuilder()
                    .socketFactory(wifiNetwork.socketFactory)
                    .dns(object : Dns {
                        override fun lookup(hostname: String) = wifiNetwork.getAllByName(hostname).toList()
                    })
                    .build()
            } else client

            for (fileInfo in model.files) {
                val targetFile = File(targetDir, fileInfo.filename)
                val tempFile = File(targetDir, "${fileInfo.filename}.tmp")

                if (targetFile.exists() && targetFile.length() > 0) {
                    if (fileInfo.sha256 == null || fileMatchesSha256(targetFile, fileInfo.sha256)) {
                        cumulativeBytesDownloaded += targetFile.length()
                        continue
                    }
                    targetFile.delete()
                }

                var partialBytes = tempFile.takeIf { it.exists() }?.length() ?: 0L
                if (partialBytes >= fileInfo.sizeBytes && partialBytes > 0L) {
                    if (targetFile.exists()) targetFile.delete()
                    if (tempFile.renameTo(targetFile)) {
                        cumulativeBytesDownloaded += targetFile.length()
                        continue
                    }
                    partialBytes = 0L
                }
                cumulativeBytesDownloaded += partialBytes

                val request = Request.Builder()
                    .url(fileInfo.downloadUrl)
                    .apply { if (partialBytes > 0L) header("Range", "bytes=$partialBytes-") }
                    .build()

                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        emit(DownloadState.Failed("HTTP ${response.code} downloading ${fileInfo.filename}"))
                        return@flow
                    }

                    val body = response.body ?: run {
                        emit(DownloadState.Failed("Empty response body for ${fileInfo.filename}"))
                        return@flow
                    }

                    val inputStream = body.byteStream()
                    val appendPartial = partialBytes > 0L && response.code == 206
                    if (partialBytes > 0L && !appendPartial) {
                        cumulativeBytesDownloaded -= partialBytes
                        partialBytes = 0L
                    }
                    val buffer = ByteArray(8192)
                    var read: Int
                    val digest = if (fileInfo.sha256 != null) MessageDigest.getInstance("SHA-256") else null

                    if (appendPartial && digest != null) {
                        tempFile.inputStream().use { partialInput ->
                            while (partialInput.read(buffer).also { read = it } != -1) digest.update(buffer, 0, read)
                        }
                    }
                    FileOutputStream(tempFile, appendPartial).use { outputStream ->
                        inputStream.use { source ->
                            while (source.read(buffer).also { read = it } != -1) {
                                outputStream.write(buffer, 0, read)
                                digest?.update(buffer, 0, read)
                                cumulativeBytesDownloaded += read

                                val progress = if (totalExpectedBytes > 0) {
                                    (cumulativeBytesDownloaded.toFloat() / totalExpectedBytes).coerceIn(0f, 1f)
                                } else 0f

                                emit(
                                    DownloadState.Downloading(
                                        progress = progress,
                                        bytesDownloaded = cumulativeBytesDownloaded,
                                        totalBytes = totalExpectedBytes,
                                        currentFileName = fileInfo.filename
                                    )
                                )
                            }
                        }
                        outputStream.flush()
                    }

                    // Verify checksum if available
                    if (digest != null && fileInfo.sha256 != null) {
                        val computedHash = digest.digest().joinToString("") { "%02x".format(it) }
                        if (!computedHash.equals(fileInfo.sha256, ignoreCase = true)) {
                            tempFile.delete()
                            emit(DownloadState.Failed("SHA-256 mismatch for ${fileInfo.filename}"))
                            return@flow
                        }
                    }

                    // Rename temp to target safely
                    if (tempFile.exists()) {
                        if (targetFile.exists()) targetFile.delete()
                        tempFile.renameTo(targetFile)
                    }
                }
            }

            emit(DownloadState.Completed(model.id, targetDir))
        } catch (e: Exception) {
            emit(DownloadState.Failed("Download failed: ${e.message}"))
        }
    }.flowOn(Dispatchers.IO)

    private fun fileMatchesSha256(file: File, expected: String): Boolean = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) digest.update(buffer, 0, read)
        }
        digest.digest().joinToString("") { "%02x".format(it) }.equals(expected, ignoreCase = true)
    } catch (_: Exception) {
        false
    }
}
