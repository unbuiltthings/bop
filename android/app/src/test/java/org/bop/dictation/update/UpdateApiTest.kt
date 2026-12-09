package org.bop.dictation.update

import android.app.Application
import com.google.common.truth.Truth.assertThat
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateApiTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String

    private val apkBytes = ByteArray(64 * 1024) { (it % 251).toByte() }
    private val apkSha = UpdateVerifier.sha256Hex(apkBytes)

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        baseUrl = "http://127.0.0.1:${server.address.port}"

        server.createContext("/app.apk") { exchange ->
            exchange.sendResponseHeaders(200, apkBytes.size.toLong())
            exchange.responseBody.use { it.write(apkBytes) }
        }
        server.createContext("/manifest.json") { exchange ->
            val json = manifestJson(sha = apkSha).toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, json.size.toLong())
            exchange.responseBody.use { it.write(json) }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun fetchesAndDownloadsVerifiedApk() = runBlocking {
        val api = UpdateApi(allowInsecureUrls = true)
        val fetched = api.fetchManifest("$baseUrl/manifest.json")
        val release = fetched.manifest.latestFor(installedVersionCode = 1, deviceSdk = 34)

        assertThat(release).isNotNull()
        assertThat(release!!.versionCode).isEqualTo(2)

        val destination = File.createTempFile("bop-download", ".apk").apply { deleteOnExit() }
        var lastProgress = 0f
        api.download(release, destination) { _, _, fraction -> lastProgress = fraction }

        assertThat(destination.readBytes()).isEqualTo(apkBytes)
        assertThat(UpdateVerifier.sha256Hex(destination)).isEqualTo(apkSha)
        assertThat(lastProgress).isEqualTo(1f)
    }

    @Test
    fun rejectsManifestWhoseChecksumDoesNotMatchDownload() = runBlocking {
        val api = UpdateApi(allowInsecureUrls = true)
        val fetched = api.fetchManifest("$baseUrl/manifest.json")
        val honest = fetched.manifest.latestFor(installedVersionCode = 1, deviceSdk = 34)!!
        val tampered = honest.copy(sha256 = "b".repeat(64))

        val destination = File.createTempFile("bop-download", ".apk").apply { deleteOnExit() }
        val error = runCatching {
            api.download(tampered, destination) { _, _, _ -> }
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(UpdateException::class.java)
        assertThat(destination.exists()).isFalse()
    }

    @Test
    fun rejectsNonLoopbackCleartextManifestUrl() = runBlocking {
        val api = UpdateApi(allowInsecureUrls = true)
        val error = runCatching {
            api.fetchManifest("http://example.com/manifest.json")
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(UpdateException::class.java)
    }

    private fun manifestJson(sha: String): String = """
        {
          "schema": 1,
          "latest": {
            "versionCode": 2,
            "versionName": "0.2.0",
            "apkUrl": "$baseUrl/app.apk",
            "sha256": "$sha",
            "sizeBytes": ${apkBytes.size},
            "minSdk": 26
          }
        }
    """.trimIndent()
}
