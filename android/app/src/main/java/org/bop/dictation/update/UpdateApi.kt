package org.bop.dictation.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class UpdateException(message: String) : IOException(message)

data class FetchedManifest(
    val raw: String,
    val manifest: UpdateManifest
)

/**
 * Network access for the updater. Everything here fails closed: no redirects to cleartext, a
 * bounded manifest size, and a checksum check before an APK is handed to the installer.
 */
class UpdateApi(
    private val client: OkHttpClient = defaultClient(),
    private val allowInsecureUrls: Boolean = false
) {

    suspend fun fetchManifest(url: String): FetchedManifest = withContext(Dispatchers.IO) {
        validateManifestUrl(url)
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .cacheControl(CacheControl.Builder().noCache().build())
            .build()

        client.newCall(request).execute().use { response ->
            validateFinalUrl(response.request.url, "update feed")
            if (!response.isSuccessful) {
                throw UpdateException("The update server returned HTTP ${response.code}.")
            }
            val body = response.body ?: throw UpdateException("The update server sent an empty response.")
            val raw = readBounded(body.byteStream(), MAX_MANIFEST_BYTES).toString(Charsets.UTF_8)
            when (val parsed = UpdateManifestParser.parse(raw, allowInsecureUrls)) {
                is ManifestParseResult.Success -> FetchedManifest(raw = raw, manifest = parsed.manifest)
                is ManifestParseResult.Failure -> throw UpdateException(parsed.reason)
            }
        }
    }

    /**
     * Downloads [release] to [destination], reporting progress, and verifies its SHA-256 against
     * the manifest. The destination is only replaced after the checksum matches.
     */
    suspend fun download(
        release: UpdateRelease,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long, fraction: Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val targetDir = destination.parentFile
        if (targetDir != null && !targetDir.exists() && !targetDir.mkdirs()) {
            throw UpdateException("Could not create the update download folder.")
        }
        val partial = File(destination.parentFile, "${destination.name}.part")
        if (partial.exists()) partial.delete()
        if (destination.exists()) destination.delete()

        val request = Request.Builder()
            .url(release.apkUrl)
            .header("Accept", "application/vnd.android.package-archive")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                validateFinalUrl(response.request.url, "APK download")
                if (!response.isSuccessful) {
                    throw UpdateException("The update server returned HTTP ${response.code}.")
                }
                val body = response.body ?: throw UpdateException("The update server sent an empty APK response.")
                val totalBytes = release.sizeBytes.takeIf { it > 0 } ?: body.contentLength()
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partial).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            // Stop early if the host serves more than the manifest promised, so a
                            // misbehaving server cannot fill the cache before the hash check runs.
                            if (release.sizeBytes > 0 && downloaded > release.sizeBytes) {
                                throw UpdateException("The downloaded update is larger than the manifest promised.")
                            }
                            onProgress(
                                downloaded,
                                totalBytes,
                                if (totalBytes > 0) (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
                            )
                        }
                        output.flush()
                    }
                }

                val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualHash.equals(release.sha256, ignoreCase = true)) {
                    throw UpdateException("The downloaded update failed its checksum verification.")
                }
                if (release.sizeBytes > 0 && downloaded != release.sizeBytes) {
                    throw UpdateException("The downloaded update size did not match the manifest.")
                }

                if (destination.exists()) destination.delete()
                if (!partial.renameTo(destination)) {
                    partial.copyTo(destination, overwrite = true)
                    partial.delete()
                }
                destination
            }
        } catch (t: Throwable) {
            partial.delete()
            throw t
        }
    }

    private fun validateManifestUrl(url: String) {
        val uri = runCatching { java.net.URI(url) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        val host = uri?.host?.lowercase()
        val allowed = scheme == "https" ||
            (allowInsecureUrls && scheme == "http" && host in LOOPBACK_HOSTS)
        if (!allowed) {
            throw UpdateException(
                if (allowInsecureUrls) {
                    "The update feed URL must use HTTPS (or loopback HTTP in debug builds)."
                } else {
                    "The update feed URL must use HTTPS."
                }
            )
        }
    }

    private fun validateFinalUrl(url: okhttp3.HttpUrl, what: String) {
        val scheme = url.scheme
        val allowed = scheme == "https" ||
            (allowInsecureUrls && scheme == "http" && url.host.lowercase() in LOOPBACK_HOSTS)
        if (!allowed) {
            throw UpdateException("The $what redirected to an insecure URL.")
        }
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        input.use { stream ->
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > limit) {
                    throw UpdateException("The update manifest is larger than ${limit / 1024} KB.")
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    companion object {
        private const val MAX_MANIFEST_BYTES = 256 * 1024
        private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "10.0.2.2")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
