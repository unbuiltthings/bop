package org.bop.dictation.update

import android.content.Context
import android.os.Build
import org.bop.dictation.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class UpdateStatus {
    IDLE,
    NOT_CONFIGURED,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    INSTALLING,
    INSTALLED,
    FAILED
}

data class UpdateUiState(
    val status: UpdateStatus = UpdateStatus.IDLE,
    val installedVersionName: String = BuildConfig.VERSION_NAME,
    val installedVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
    val available: UpdateRelease? = null,
    val progress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val message: String? = null,
    val lastCheckedAt: Long = 0L,
    val autoCheckEnabled: Boolean = true,
    val autoDownloadEnabled: Boolean = true,
    val wifiOnlyDownloads: Boolean = true
) {
    val isMandatory: Boolean get() = available?.mandatory == true
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: UpdateRelease) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object NotConfigured : UpdateCheckResult
    data class Failed(val message: String, val retryable: Boolean = false) : UpdateCheckResult
}

/**
 * App-scoped coordinator for the self-hosted APK update flow.
 *
 * Lifecycle: check the HTTPS manifest -> pick a newer compatible release -> download to internal
 * storage -> verify size, SHA-256, package id, version code and signing certificate -> hand the
 * APK to PackageInstaller after the person confirms.
 */
class UpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = UpdatePreferences(appContext)
    private val api = UpdateApi(allowInsecureUrls = BuildConfig.DEBUG)
    private val installer = UpdateInstaller(appContext)
    private val notifications = UpdateNotifications(appContext)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    val manifestUrl: String get() = BuildConfig.UPDATE_MANIFEST_URL.trim()
    val isConfigured: Boolean get() = manifestUrl.isNotEmpty()
    val autoCheckEnabled: Boolean get() = prefs.autoCheckEnabled
    val autoDownloadEnabled: Boolean get() = prefs.autoDownloadEnabled
    val wifiOnlyDownloads: Boolean get() = prefs.wifiOnlyDownloads
    val canInstallPackages: Boolean get() = installer.canInstallPackages()

    fun shouldCheckOnLaunch(now: Long = System.currentTimeMillis()): Boolean =
        isConfigured && prefs.shouldCheckOnLaunch(now, LAUNCH_CHECK_INTERVAL_MS)

    suspend fun check(manual: Boolean): UpdateCheckResult = mutex.withLock {
        checkLocked(manual)
    }

    suspend fun download(): Boolean = mutex.withLock {
        downloadLocked()
    }

    suspend fun install(): Boolean {
        val release = _state.value.available ?: return false
        if (release.versionCode <= BuildConfig.VERSION_CODE.toLong()) {
            resetToCurrentState()
            return false
        }
        val apk = apkFile(release)
        if (!isDownloaded(release)) {
            _state.update {
                it.copy(
                    status = UpdateStatus.AVAILABLE,
                    message = "The update needs to be downloaded again."
                )
            }
            return false
        }
        if (!installer.canInstallPackages()) {
            _state.update {
                it.copy(
                    status = UpdateStatus.READY_TO_INSTALL,
                    message = "Allow Bop to install unknown apps, then tap Install again."
                )
            }
            return false
        }

        _state.update { it.copy(status = UpdateStatus.INSTALLING, message = null) }
        return when (val result = withContext(Dispatchers.IO) { installer.install(apk) }) {
            InstallStartResult.Started -> {
                _state.update { it.copy(status = UpdateStatus.INSTALLING, message = null) }
                true
            }
            is InstallStartResult.Failed -> {
                _state.update { it.copy(status = UpdateStatus.FAILED, message = result.message) }
                false
            }
        }
    }

    fun skipCurrent() {
        val release = _state.value.available ?: return
        if (release.mandatory) return
        prefs.skippedVersionCode = release.versionCode
        apkFile(release).delete()
        prefs.clearDownload()
        notifications.cancel()
        _state.update {
            it.copy(status = UpdateStatus.UP_TO_DATE, available = null, message = null, progress = 0f)
        }
    }

    fun setAutoCheckEnabled(enabled: Boolean) {
        prefs.autoCheckEnabled = enabled
        _state.update { it.copy(autoCheckEnabled = enabled) }
        if (enabled) {
            UpdateScheduler.ensurePeriodic(appContext)
            UpdateScheduler.checkSoon(appContext)
        } else {
            UpdateScheduler.cancel(appContext)
        }
    }

    fun setAutoDownloadEnabled(enabled: Boolean) {
        prefs.autoDownloadEnabled = enabled
        _state.update { it.copy(autoDownloadEnabled = enabled) }
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        prefs.wifiOnlyDownloads = enabled
        _state.update { it.copy(wifiOnlyDownloads = enabled) }
    }

    fun notifyUpdateAvailable(release: UpdateRelease) {
        notifications.notifyUpdateAvailable(release)
    }

    fun onInstallSucceeded() {
        _state.value.available?.let { apkFile(it).delete() }
        prefs.clearDownload()
        notifications.cancel()
        _state.update {
            it.copy(
                status = UpdateStatus.INSTALLED,
                progress = 0f,
                bytesDownloaded = 0L,
                message = null
            )
        }
    }

    fun onInstallFailed(message: String) {
        _state.update {
            it.copy(
                status = UpdateStatus.FAILED,
                message = "Android could not install the update: $message"
            )
        }
    }

    fun onInstallConfirmationFailed(message: String) {
        _state.update {
            it.copy(status = UpdateStatus.READY_TO_INSTALL, message = message)
        }
    }

    private suspend fun checkLocked(manual: Boolean): UpdateCheckResult {
        if (!isConfigured) {
            _state.update { it.copy(status = UpdateStatus.NOT_CONFIGURED, message = null) }
            return UpdateCheckResult.NotConfigured
        }
        val activeStatus = _state.value.status
        if (activeStatus == UpdateStatus.DOWNLOADING || activeStatus == UpdateStatus.INSTALLING) {
            return UpdateCheckResult.Failed("An update is already in progress.")
        }

        _state.update { it.copy(status = UpdateStatus.CHECKING, message = null) }
        val now = System.currentTimeMillis()

        return try {
            val fetched = api.fetchManifest(manifestUrl)
            prefs.lastCheckedAt = now
            prefs.cachedManifest = fetched.raw

            val release = fetched.manifest.latestFor(
                installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
                deviceSdk = Build.VERSION.SDK_INT
            )
            if (release == null) {
                cleanupOldDownloads(keep = null)
                prefs.clearDownload()
                notifications.cancel()
                _state.update {
                    it.copy(
                        status = UpdateStatus.UP_TO_DATE,
                        available = null,
                        progress = 0f,
                        bytesDownloaded = 0L,
                        totalBytes = 0L,
                        lastCheckedAt = now,
                        message = null
                    )
                }
                return UpdateCheckResult.UpToDate
            }

            val skipped = !manual &&
                release.versionCode == prefs.skippedVersionCode &&
                !release.mandatory
            if (skipped) {
                _state.update {
                    it.copy(
                        status = UpdateStatus.UP_TO_DATE,
                        available = null,
                        lastCheckedAt = now,
                        message = null
                    )
                }
                return UpdateCheckResult.UpToDate
            }

            val ready = isDownloaded(release)
            cleanupOldDownloads(keep = if (ready) apkFile(release) else null)
            _state.update {
                it.copy(
                    status = if (ready) UpdateStatus.READY_TO_INSTALL else UpdateStatus.AVAILABLE,
                    available = release,
                    progress = if (ready) 1f else 0f,
                    bytesDownloaded = if (ready) release.sizeBytes else 0L,
                    totalBytes = release.sizeBytes,
                    lastCheckedAt = now,
                    message = null
                )
            }
            UpdateCheckResult.UpdateAvailable(release)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Throwable) {
            val message = describe(t)
            prefs.lastCheckedAt = now
            _state.update { current ->
                if (current.status == UpdateStatus.DOWNLOADING ||
                    current.status == UpdateStatus.READY_TO_INSTALL ||
                    current.status == UpdateStatus.INSTALLING
                ) {
                    current.copy(lastCheckedAt = now, message = message)
                } else {
                    current.copy(status = UpdateStatus.FAILED, lastCheckedAt = now, message = message)
                }
            }
            UpdateCheckResult.Failed(message, retryable = t.isRetryable())
        }
    }

    private suspend fun downloadLocked(): Boolean {
        val release = _state.value.available ?: return false
        if (release.versionCode <= BuildConfig.VERSION_CODE.toLong()) {
            resetToCurrentState()
            return false
        }
        if (isDownloaded(release)) {
            markReady(release)
            return true
        }

        val destination = apkFile(release)
        _state.update {
            it.copy(
                status = UpdateStatus.DOWNLOADING,
                progress = 0f,
                bytesDownloaded = 0L,
                totalBytes = release.sizeBytes,
                message = null
            )
        }

        return try {
            api.download(release, destination) { downloaded, total, fraction ->
                _state.update {
                    it.copy(
                        progress = fraction,
                        bytesDownloaded = downloaded,
                        totalBytes = total
                    )
                }
            }

            when (val verification = UpdateVerifier.verifyApk(appContext, destination, release)) {
                is ApkVerification.Invalid -> {
                    destination.delete()
                    prefs.clearDownload()
                    _state.update {
                        it.copy(
                            status = UpdateStatus.FAILED,
                            progress = 0f,
                            bytesDownloaded = 0L,
                            message = verification.reason
                        )
                    }
                    false
                }

                ApkVerification.Valid -> {
                    prefs.recordDownload(release)
                    cleanupOldDownloads(keep = destination)
                    markReady(release)
                    notifications.notifyReadyToInstall(release)
                    true
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Throwable) {
            destination.delete()
            _state.update {
                it.copy(
                    status = UpdateStatus.FAILED,
                    progress = 0f,
                    bytesDownloaded = 0L,
                    message = describe(t)
                )
            }
            false
        }
    }

    private fun markReady(release: UpdateRelease) {
        _state.update {
            it.copy(
                status = UpdateStatus.READY_TO_INSTALL,
                available = release,
                progress = 1f,
                bytesDownloaded = release.sizeBytes,
                totalBytes = release.sizeBytes,
                message = null
            )
        }
    }

    private fun resetToCurrentState() {
        cleanupOldDownloads(keep = null)
        prefs.clearDownload()
        _state.update {
            it.copy(
                status = UpdateStatus.UP_TO_DATE,
                available = null,
                progress = 0f,
                bytesDownloaded = 0L,
                totalBytes = 0L,
                message = null
            )
        }
    }

    private fun initialState(): UpdateUiState {
        val cachedManifest = prefs.cachedManifest?.let { raw ->
            (UpdateManifestParser.parse(raw, BuildConfig.DEBUG) as? ManifestParseResult.Success)?.manifest
        }
        val release = cachedManifest
            ?.latestFor(BuildConfig.VERSION_CODE.toLong(), Build.VERSION.SDK_INT)
            ?.takeIf { it.versionCode != prefs.skippedVersionCode || it.mandatory }

        val status = when {
            !isConfigured -> UpdateStatus.NOT_CONFIGURED
            release == null -> UpdateStatus.IDLE
            isDownloaded(release) -> UpdateStatus.READY_TO_INSTALL
            else -> UpdateStatus.AVAILABLE
        }
        val activeRelease = if (isConfigured) release else null

        return UpdateUiState(
            status = status,
            available = activeRelease,
            progress = if (status == UpdateStatus.READY_TO_INSTALL) 1f else 0f,
            bytesDownloaded = if (status == UpdateStatus.READY_TO_INSTALL) (activeRelease?.sizeBytes ?: 0L) else 0L,
            totalBytes = activeRelease?.sizeBytes ?: 0L,
            lastCheckedAt = prefs.lastCheckedAt,
            autoCheckEnabled = prefs.autoCheckEnabled,
            autoDownloadEnabled = prefs.autoDownloadEnabled,
            wifiOnlyDownloads = prefs.wifiOnlyDownloads
        )
    }

    private fun isDownloaded(release: UpdateRelease): Boolean {
        val apk = apkFile(release)
        return apk.isFile &&
            apk.length() == release.sizeBytes &&
            prefs.downloadedVersionCode == release.versionCode &&
            prefs.downloadedSha256.equals(release.sha256, ignoreCase = true)
    }

    private fun apkFile(release: UpdateRelease): File =
        File(updateDir(), "bop-${release.versionCode}.apk")

    private fun updateDir(): File = File(appContext.cacheDir, "updates")

    private fun cleanupOldDownloads(keep: File?) {
        val dir = updateDir()
        dir.listFiles()?.forEach { file ->
            if (file != keep && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                file.delete()
            }
        }
    }

    private fun describe(t: Throwable): String = when (t) {
        is UpdateException -> t.message ?: "The update feed could not be read."
        is UnknownHostException -> "Couldn't reach the update server. Check your connection."
        is SocketTimeoutException -> "The update server took too long to respond. Try again."
        is ConnectException -> "Couldn't connect to the update server. Check your connection."
        is IOException -> t.message?.takeIf { it.isNotBlank() }
            ?: "Couldn't reach the update server. Check your connection."
        else -> t.message ?: "Something went wrong while checking for updates."
    }

    private fun Throwable.isRetryable(): Boolean =
        this is UnknownHostException || this is SocketTimeoutException || this is ConnectException

    private companion object {
        const val LAUNCH_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}
