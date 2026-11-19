package org.bop.dictation.update

import android.content.Context

class UpdatePreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var autoCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply()

    var autoDownloadEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_DOWNLOAD, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD, value).apply()

    var wifiOnlyDownloads: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY, true)
        set(value) = prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()

    var lastCheckedAt: Long
        get() = prefs.getLong(KEY_LAST_CHECKED_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECKED_AT, value).apply()

    var skippedVersionCode: Long
        get() = prefs.getLong(KEY_SKIPPED_VERSION_CODE, -1L)
        set(value) = prefs.edit().putLong(KEY_SKIPPED_VERSION_CODE, value).apply()

    var cachedManifest: String?
        get() = prefs.getString(KEY_CACHED_MANIFEST, null)
        set(value) = prefs.edit().putString(KEY_CACHED_MANIFEST, value).apply()

    val downloadedVersionCode: Long
        get() = prefs.getLong(KEY_DOWNLOADED_VERSION_CODE, -1L)

    val downloadedSha256: String?
        get() = prefs.getString(KEY_DOWNLOADED_SHA256, null)

    fun recordDownload(release: UpdateRelease) {
        prefs.edit()
            .putLong(KEY_DOWNLOADED_VERSION_CODE, release.versionCode)
            .putString(KEY_DOWNLOADED_SHA256, release.sha256)
            .apply()
    }

    fun clearDownload() {
        prefs.edit()
            .remove(KEY_DOWNLOADED_VERSION_CODE)
            .remove(KEY_DOWNLOADED_SHA256)
            .apply()
    }

    fun shouldCheckOnLaunch(now: Long, minIntervalMs: Long): Boolean =
        autoCheckEnabled && now - lastCheckedAt >= minIntervalMs

    private companion object {
        const val PREFS_NAME = "bop_app_updates"
        const val KEY_AUTO_CHECK = "auto_check"
        const val KEY_AUTO_DOWNLOAD = "auto_download"
        const val KEY_WIFI_ONLY = "wifi_only"
        const val KEY_LAST_CHECKED_AT = "last_checked_at"
        const val KEY_SKIPPED_VERSION_CODE = "skipped_version_code"
        const val KEY_CACHED_MANIFEST = "cached_manifest"
        const val KEY_DOWNLOADED_VERSION_CODE = "downloaded_version_code"
        const val KEY_DOWNLOADED_SHA256 = "downloaded_sha256"
    }
}
