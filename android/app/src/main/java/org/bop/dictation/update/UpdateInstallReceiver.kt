package org.bop.dictation.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.bop.dictation.BopApplication

/**
 * Receives PackageInstaller session status. The system may hand back an Intent that must be
 * launched to show the user the install confirmation dialog.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? BopApplication
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmation = intent.confirmationIntent()
                if (confirmation == null) {
                    app?.updateManager?.onInstallConfirmationFailed("The install dialog could not be opened.")
                    return
                }
                confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(confirmation) }.onFailure { error ->
                    app?.updateManager?.onInstallConfirmationFailed(
                        error.message ?: "The install dialog could not be opened."
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                app?.updateManager?.onInstallSucceeded()
            }

            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                app?.updateManager?.onInstallFailed(
                    detail?.takeIf { it.isNotBlank() } ?: "Android reported install status $status."
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun Intent.confirmationIntent(): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            getParcelableExtra(Intent.EXTRA_INTENT)
        }

    companion object {
        const val ACTION_STATUS = "org.bop.dictation.update.INSTALL_STATUS"
    }
}
