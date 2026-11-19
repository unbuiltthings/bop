package org.bop.dictation.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import org.bop.dictation.BuildConfig
import java.io.File
import java.security.MessageDigest

sealed interface ApkVerification {
    data object Valid : ApkVerification
    data class Invalid(val reason: String) : ApkVerification
}

/**
 * Verifies that a downloaded APK is the build described by the manifest and was signed by the
 * same key as the installed app. This blocks a compromised download host from replacing Bop
 * with a repackaged APK, even if it can serve arbitrary files.
 */
object UpdateVerifier {

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    fun verifyApk(context: Context, apk: File, release: UpdateRelease): ApkVerification {
        if (!apk.isFile || apk.length() <= 0L) {
            return ApkVerification.Invalid("The downloaded update file is missing.")
        }
        if (release.sizeBytes > 0 && apk.length() != release.sizeBytes) {
            return ApkVerification.Invalid("The downloaded update is not the expected size.")
        }
        if (!sha256Hex(apk).equals(release.sha256, ignoreCase = true)) {
            return ApkVerification.Invalid("The downloaded update failed its checksum verification.")
        }

        val packageManager = context.packageManager
        val archive = packageManager.getPackageArchiveInfo(apk.absolutePath, modernFlags())
            ?: return ApkVerification.Invalid("The downloaded file is not a valid APK.")

        if (archive.packageName != context.packageName) {
            return ApkVerification.Invalid("The downloaded APK belongs to a different app.")
        }

        val archiveVersionCode = archive.longVersionCodeCompat()
        if (archiveVersionCode != release.versionCode) {
            return ApkVerification.Invalid(
                "The downloaded APK is version $archiveVersionCode, but the manifest says ${release.versionCode}."
            )
        }
        if (archiveVersionCode <= BuildConfig.VERSION_CODE.toLong()) {
            return ApkVerification.Invalid("This update version is already installed.")
        }

        val installed = packageManager.getPackageInfo(context.packageName, modernFlags())
        var installedSigners = installed.modernSignerHashes()
        var archiveSigners = archive.modernSignerHashes()

        // Some OEM package managers only populate the legacy signature field for archives.
        if (installedSigners.isEmpty() || archiveSigners.isEmpty()) {
            @Suppress("DEPRECATION")
            val legacyFlags = PackageManager.GET_SIGNATURES
            installedSigners = packageManager.getPackageInfo(context.packageName, legacyFlags).legacySignerHashes()
            archiveSigners = packageManager.getPackageArchiveInfo(apk.absolutePath, legacyFlags)
                ?.legacySignerHashes()
                .orEmpty()
        }

        if (installedSigners.isEmpty() || archiveSigners.isEmpty()) {
            return ApkVerification.Invalid("Could not read the APK signing certificate.")
        }
        if (installedSigners != archiveSigners) {
            return ApkVerification.Invalid("The update is signed with a different key than this build.")
        }

        return ApkVerification.Valid
    }

    private fun modernFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    @Suppress("DEPRECATION")
    private fun PackageInfo.longVersionCodeCompat(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun PackageInfo.modernSignerHashes(): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.apkContentsSigners.orEmpty()
        } else {
            signatures.orEmpty()
        }
        return signatures.map { sha256Hex(it.toByteArray()) }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.legacySignerHashes(): Set<String> =
        signatures.orEmpty().map { sha256Hex(it.toByteArray()) }.toSet()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
