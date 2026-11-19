package org.bop.dictation.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.bop.dictation.BopApplication
import org.bop.dictation.update.UpdateRelease
import org.bop.dictation.update.UpdateStatus
import org.bop.dictation.ui.design.GlassButton
import org.bop.dictation.ui.design.GlassButtonVariant
import org.bop.dictation.ui.design.GlassCard
import org.bop.dictation.ui.design.GlassChip
import org.bop.dictation.ui.design.GlassChipVariant
import org.bop.dictation.ui.design.GlassSwitch
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassTypography
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun UpdateSettingsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as BopApplication
    val manager = app.updateManager
    val state by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var canInstall by remember { mutableStateOf(manager.canInstallPackages) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canInstall = manager.canInstallPackages
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("App updates", style = LiquidGlassTypography.TitleMedium)
                    Text(
                        "Version ${state.installedVersionName} (${state.installedVersionCode})",
                        style = LiquidGlassTypography.BodySmall,
                        color = LiquidGlassColors.OnGlassSecondary
                    )
                }
                if (state.status == UpdateStatus.AVAILABLE ||
                    state.status == UpdateStatus.DOWNLOADING ||
                    state.status == UpdateStatus.READY_TO_INSTALL
                ) {
                    GlassChip(
                        label = if (state.isMandatory) "Required" else "Update ready",
                        variant = if (state.isMandatory) GlassChipVariant.Warning else GlassChipVariant.Info,
                        selected = true
                    )
                }
            }

            UpdateStatusBlock(state = state, canInstall = canInstall)

            if (state.status != UpdateStatus.NOT_CONFIGURED) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (state.status) {
                        UpdateStatus.AVAILABLE -> GlassButton(onClick = {
                            scope.launch { manager.download() }
                        }) {
                            Text("Download update")
                        }

                        UpdateStatus.READY_TO_INSTALL -> {
                            if (canInstall) {
                                GlassButton(onClick = {
                                    scope.launch {
                                        manager.install()
                                        canInstall = manager.canInstallPackages
                                    }
                                }) {
                                    Text("Install update")
                                }
                            } else {
                                GlassButton(onClick = { openUnknownAppSources(context) }) {
                                    Text("Allow installs")
                                }
                            }
                        }

                        UpdateStatus.FAILED -> GlassButton(onClick = {
                            scope.launch {
                                if (manager.state.value.available != null) manager.download()
                                else manager.check(manual = true)
                            }
                        }) {
                            Text("Try again")
                        }

                        else -> Unit
                    }

                    if (state.status != UpdateStatus.CHECKING &&
                        state.status != UpdateStatus.DOWNLOADING &&
                        state.status != UpdateStatus.INSTALLING
                    ) {
                        GlassButton(
                            onClick = { scope.launch { manager.check(manual = true) } },
                            variant = GlassButtonVariant.Secondary
                        ) {
                            Text(if (state.lastCheckedAt > 0L) "Check again" else "Check now")
                        }
                    }
                }
            }

            if (state.status == UpdateStatus.AVAILABLE && !state.isMandatory) {
                TextButton(onClick = { manager.skipCurrent() }) {
                    Text(
                        "Skip this version",
                        style = LiquidGlassTypography.LabelLarge,
                        color = LiquidGlassColors.OnGlassSecondary
                    )
                }
            }

            if (state.lastCheckedAt > 0L) {
                Text(
                    "Last checked " + DateUtils.getRelativeTimeSpanString(
                        state.lastCheckedAt,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS
                    ),
                    style = LiquidGlassTypography.LabelSmall,
                    color = LiquidGlassColors.OnGlassTertiary
                )
            }

            if (state.status != UpdateStatus.NOT_CONFIGURED) {
                HorizontalDivider(color = LiquidGlassColors.BorderSecondary)
                UpdateSwitchRow(
                    title = "Check for updates automatically",
                    subtitle = "Checks in the background about every 12 hours.",
                    checked = state.autoCheckEnabled,
                    onCheckedChange = { enabled ->
                        manager.setAutoCheckEnabled(enabled)
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
                if (state.autoCheckEnabled) {
                    UpdateSwitchRow(
                        title = "Download automatically",
                        subtitle = "Fetches the APK when an update is found; you still confirm the install.",
                        checked = state.autoDownloadEnabled,
                        onCheckedChange = manager::setAutoDownloadEnabled
                    )
                }
                if (state.autoCheckEnabled && state.autoDownloadEnabled) {
                    UpdateSwitchRow(
                        title = "Download over Wi-Fi only",
                        subtitle = "Waits for an unmetered connection before downloading.",
                        checked = state.wifiOnlyDownloads,
                        onCheckedChange = manager::setWifiOnlyDownloads
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateStatusBlock(
    state: org.bop.dictation.update.UpdateUiState,
    canInstall: Boolean
) {
    when (state.status) {
        UpdateStatus.IDLE -> Text(
            "Tap Check now to look for a newer build.",
            style = LiquidGlassTypography.BodySmall,
            color = LiquidGlassColors.OnGlassSecondary
        )

        UpdateStatus.NOT_CONFIGURED -> Text(
            "This build does not have an update feed configured. Set bop.updateManifestUrl when building to enable updates.",
            style = LiquidGlassTypography.BodySmall,
            color = LiquidGlassColors.OnGlassSecondary
        )

        UpdateStatus.CHECKING -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = LiquidGlassColors.AccentPrimary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "Checking for updates…",
                style = LiquidGlassTypography.BodySmall,
                color = LiquidGlassColors.OnGlassSecondary
            )
        }

        UpdateStatus.UP_TO_DATE -> Text(
            "You're up to date.",
            style = LiquidGlassTypography.BodySmall,
            color = LiquidGlassColors.AccentSuccess
        )

        UpdateStatus.AVAILABLE -> state.available?.let { release ->
            ReleaseDetails(release)
        }

        UpdateStatus.DOWNLOADING -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinearProgressIndicator(
                progress = { state.progress },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = LiquidGlassColors.AccentPrimary,
                trackColor = LiquidGlassColors.SurfaceGlassStrong
            )
            Text(
                "Downloading ${formatBytes(state.bytesDownloaded)} of ${formatBytes(state.totalBytes)}",
                style = LiquidGlassTypography.BodySmall,
                color = LiquidGlassColors.OnGlassSecondary
            )
        }

        UpdateStatus.READY_TO_INSTALL -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.available?.let { ReleaseDetails(it) }
            Text(
                if (canInstall) {
                    "Downloaded and verified. Android will ask you to confirm the install."
                } else {
                    "Allow Bop to install unknown apps, then come back and tap Install."
                },
                style = LiquidGlassTypography.BodySmall,
                color = if (canInstall) LiquidGlassColors.AccentSuccess else LiquidGlassColors.AccentWarning
            )
        }

        UpdateStatus.INSTALLING -> Text(
            "Android is installing the update. Follow the system prompt.",
            style = LiquidGlassTypography.BodySmall,
            color = LiquidGlassColors.OnGlassSecondary
        )

        UpdateStatus.INSTALLED -> Text(
            "Update installed. Reopen Bop to use the new version.",
            style = LiquidGlassTypography.BodySmall,
            color = LiquidGlassColors.AccentSuccess
        )

        UpdateStatus.FAILED -> Text(
            state.message ?: "The update could not be completed.",
            style = LiquidGlassTypography.BodySmall,
            color = LiquidGlassColors.AccentError
        )
    }

    if (state.status == UpdateStatus.READY_TO_INSTALL && state.message != null) {
        Text(
            state.message,
            style = LiquidGlassTypography.BodySmall,
            color = LiquidGlassColors.AccentWarning
        )
    }
}

@Composable
private fun ReleaseDetails(release: UpdateRelease) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Version ${release.versionName} · ${formatBytes(release.sizeBytes)}",
            style = LiquidGlassTypography.BodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        release.publishedAt?.let { published ->
            Text(
                "Published $published",
                style = LiquidGlassTypography.LabelSmall,
                color = LiquidGlassColors.OnGlassTertiary
            )
        }
        release.changelog.take(8).forEach { line ->
            Text(
                "• $line",
                style = LiquidGlassTypography.BodySmall,
                color = LiquidGlassColors.OnGlassSecondary
            )
        }
    }
}

@Composable
private fun UpdateSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(title, style = LiquidGlassTypography.LabelLarge)
            Text(
                subtitle,
                style = LiquidGlassTypography.BodySmall,
                color = LiquidGlassColors.OnGlassSecondary
            )
        }
        Spacer(Modifier.width(12.dp))
        GlassSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun openUnknownAppSources(context: Context) {
    val packageUri = Uri.parse("package:${context.packageName}")
    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val megabytes = bytes / (1024.0 * 1024.0)
    return if (megabytes >= 1.0) {
        String.format(Locale.US, "%.1f MB", megabytes)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}
