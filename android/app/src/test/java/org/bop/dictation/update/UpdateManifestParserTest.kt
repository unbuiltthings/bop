package org.bop.dictation.update

import android.app.Application
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateManifestParserTest {

    private val sha = "a".repeat(64)

    private fun manifestJson(
        versionCode: Long = 3,
        versionName: String = "0.3.0",
        apkUrl: String = "https://cdn.example.com/bop-0.3.0.apk",
        sha256: String = sha,
        sizeBytes: Long = 12_000_000,
        minSdk: Int = 26,
        mandatory: Boolean = false
    ): String = """
        {
          "schema": 1,
          "latest": {
            "versionCode": $versionCode,
            "versionName": "$versionName",
            "apkUrl": "$apkUrl",
            "sha256": "$sha256",
            "sizeBytes": $sizeBytes,
            "minSdk": $minSdk,
            "mandatory": $mandatory,
            "changelog": ["Faster dictation", "Fixed overlay crash"]
          }
        }
    """.trimIndent()

    @Test
    fun parsesManifestAndSelectsNewerRelease() {
        val result = UpdateManifestParser.parse(manifestJson(versionCode = 3))

        assertThat(result).isInstanceOf(ManifestParseResult.Success::class.java)
        val manifest = (result as ManifestParseResult.Success).manifest
        val release = manifest.latestFor(installedVersionCode = 2, deviceSdk = 34)

        assertThat(release).isNotNull()
        assertThat(release!!.versionCode).isEqualTo(3)
        assertThat(release.versionName).isEqualTo("0.3.0")
        assertThat(release.changelog).containsExactly("Faster dictation", "Fixed overlay crash")
        assertThat(release.sha256).isEqualTo(sha)
    }

    @Test
    fun doesNotOfferTheInstalledOrOlderVersion() {
        val manifest = (UpdateManifestParser.parse(manifestJson(versionCode = 3)) as ManifestParseResult.Success).manifest

        assertThat(manifest.latestFor(installedVersionCode = 3, deviceSdk = 34)).isNull()
        assertThat(manifest.latestFor(installedVersionCode = 4, deviceSdk = 34)).isNull()
    }

    @Test
    fun ignoresReleaseThatRequiresANewerSdk() {
        val manifest = (UpdateManifestParser.parse(manifestJson(versionCode = 3, minSdk = 36)) as ManifestParseResult.Success).manifest

        assertThat(manifest.latestFor(installedVersionCode = 1, deviceSdk = 34)).isNull()
        assertThat(manifest.latestFor(installedVersionCode = 1, deviceSdk = 36)?.versionCode).isEqualTo(3)
    }

    @Test
    fun rejectsCleartextApkUrl() {
        val result = UpdateManifestParser.parse(
            manifestJson(apkUrl = "http://cdn.example.com/bop.apk")
        )

        assertThat(result).isInstanceOf(ManifestParseResult.Failure::class.java)
        assertThat((result as ManifestParseResult.Failure).reason).contains("HTTPS")
    }

    @Test
    fun allowsLoopbackHttpOnlyWhenExplicitlyEnabled() {
        val json = manifestJson(apkUrl = "http://10.0.2.2:8000/bop.apk")

        assertThat(UpdateManifestParser.parse(json)).isInstanceOf(ManifestParseResult.Failure::class.java)
        assertThat(UpdateManifestParser.parse(json, allowInsecureUrls = true))
            .isInstanceOf(ManifestParseResult.Success::class.java)
    }

    @Test
    fun rejectsMalformedChecksum() {
        val result = UpdateManifestParser.parse(manifestJson(sha256 = "not-a-hash"))

        assertThat(result).isInstanceOf(ManifestParseResult.Failure::class.java)
        assertThat((result as ManifestParseResult.Failure).reason).contains("sha256")
    }

    @Test
    fun rejectsUnsupportedSchema() {
        val json = manifestJson().replace("\"schema\": 1", "\"schema\": 99")
        val result = UpdateManifestParser.parse(json)

        assertThat(result).isInstanceOf(ManifestParseResult.Failure::class.java)
        assertThat((result as ManifestParseResult.Failure).reason).contains("schema")
    }

    @Test
    fun rejectsMissingSize() {
        val json = manifestJson().replace("\"sizeBytes\": 12000000,", "")
        val result = UpdateManifestParser.parse(json)

        assertThat(result).isInstanceOf(ManifestParseResult.Failure::class.java)
        assertThat((result as ManifestParseResult.Failure).reason).contains("sizeBytes")
    }

    @Test
    fun acceptsChangelogAsMultilineString() {
        val json = manifestJson().replace(
            "[\"Faster dictation\", \"Fixed overlay crash\"]",
            "\"- Faster dictation\\n- Fixed overlay crash\""
        )
        val manifest = (UpdateManifestParser.parse(json) as ManifestParseResult.Success).manifest

        assertThat(manifest.releases.single().changelog)
            .containsExactly("Faster dictation", "Fixed overlay crash")
    }

    @Test
    fun latestPointerWinsOverDuplicateReleaseEntry() {
        val json = """
            {
              "schema": 1,
              "latest": {
                "versionCode": 4,
                "versionName": "0.4.0",
                "apkUrl": "https://cdn.example.com/bop-0.4.0.apk",
                "sha256": "$sha",
                "sizeBytes": 1000
              },
              "releases": [
                {
                  "versionCode": 4,
                  "versionName": "0.4.0-duplicate",
                  "apkUrl": "https://cdn.example.com/bop-dup.apk",
                  "sha256": "$sha",
                  "sizeBytes": 1000
                },
                {
                  "versionCode": 3,
                  "versionName": "0.3.0",
                  "apkUrl": "https://cdn.example.com/bop-0.3.0.apk",
                  "sha256": "$sha",
                  "sizeBytes": 1000
                }
              ]
            }
        """.trimIndent()

        val manifest = (UpdateManifestParser.parse(json) as ManifestParseResult.Success).manifest

        assertThat(manifest.releases).hasSize(2)
        assertThat(manifest.latestFor(installedVersionCode = 2, deviceSdk = 34)?.versionName)
            .isEqualTo("0.4.0")
    }
}
