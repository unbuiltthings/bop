package org.bop.dictation.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.bop.dictation.BopApplication
import kotlinx.coroutines.CancellationException

/**
 * Background update check. Downloads the APK only when the person allows it and the network
 * policy matches; installation always stays a deliberate user action.
 */
class UpdateWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? BopApplication ?: return Result.success()
        val manager = app.updateManager
        if (!manager.isConfigured || !manager.autoCheckEnabled) return Result.success()
        if (manager.state.value.status == UpdateStatus.DOWNLOADING ||
            manager.state.value.status == UpdateStatus.INSTALLING
        ) {
            return Result.success()
        }

        val check = try {
            manager.check(manual = false)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            return Result.retry()
        }

        return when (check) {
            is UpdateCheckResult.Failed ->
                if (check.retryable && runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()

            is UpdateCheckResult.UpdateAvailable -> {
                val release = check.release
                if (!manager.autoDownloadEnabled || (manager.wifiOnlyDownloads && isMeteredNetwork())) {
                    manager.notifyUpdateAvailable(release)
                    return Result.success()
                }
                if (manager.state.value.status == UpdateStatus.READY_TO_INSTALL) {
                    return Result.success()
                }
                if (!manager.download()) {
                    manager.notifyUpdateAvailable(release)
                }
                Result.success()
            }

            UpdateCheckResult.UpToDate, UpdateCheckResult.NotConfigured -> Result.success()
        }
    }

    private fun isMeteredNetwork(): Boolean {
        val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java)
            ?: return true
        val network = connectivity.activeNetwork ?: return true
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return true
        return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
