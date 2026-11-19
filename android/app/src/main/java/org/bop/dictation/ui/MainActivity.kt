package org.bop.dictation.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import org.bop.dictation.ui.design.LiquidGlassTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_INITIAL_DASHBOARD_PAGE = "org.bop.dictation.initialDashboardPage"
        const val EXTRA_REQUEST_NOTIFICATION_PERMISSION = "org.bop.dictation.requestNotificationPermission"
        const val EXTRA_SHOW_UPDATES = "org.bop.dictation.showUpdates"
    }

    private val viewModel: MainViewModel by viewModels()

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // The keyboard rechecks this before starting a background recording.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        org.bop.dictation.ui.design.AppAppearanceSettings.initialize(this)
        updateSystemBarStyle()

        if (intent.getBooleanExtra(EXTRA_REQUEST_NOTIFICATION_PERMISSION, false) &&
            android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            LiquidGlassTheme {
                DashboardScreen(
                    viewModel = viewModel,
                    initialPage = if (intent.getBooleanExtra(EXTRA_SHOW_UPDATES, false)) {
                        2
                    } else {
                        intent.getIntExtra(EXTRA_INITIAL_DASHBOARD_PAGE, 0)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateSystemBarStyle()
        viewModel.refreshState()
    }

    private fun updateSystemBarStyle() {
        val systemDark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val dark = org.bop.dictation.ui.design.AppAppearanceSettings.isDark(systemDark)
        val style = if (dark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

}
