package org.bop.dictation.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.bop.dictation.BopApplication
import org.bop.dictation.accessibility.DictationAccessibilityService
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassTypography

@Composable
fun SmartReplySettingsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as BopApplication
    var enabled by remember { mutableStateOf(app.smartReplyPreferences.enabled) }
    var showDisclosure by remember { mutableStateOf(false) }
    val accessibilityRunning = DictationAccessibilityService.isRunning

    if (showDisclosure) {
        AlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text("Enable suggested replies?") },
            text = { Text("While the Bop keyboard is open, its optional Accessibility service reads text visible in the current app to find recent messages. Message text and reply suggestions stay on this device. Google ML Kit may contact Google to check for model updates and send performance and utilization metrics. Some apps hide their text, so suggestions may be unavailable. Suggestions only fill your message; they never send it.") },
            confirmButton = {
                TextButton(onClick = {
                    app.smartReplyPreferences.consented = true
                    app.smartReplyPreferences.enabled = true
                    enabled = true
                    showDisclosure = false
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { showDisclosure = false }) { Text("Not now") } }
        )
    }

    org.bop.dictation.ui.design.GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Suggested replies", style = LiquidGlassTypography.TitleMedium)
            Text("Get up to three on-device reply ideas in the keyboard, based on text visible in the app you’re using. Tap one to edit it in the composer.", style = LiquidGlassTypography.BodySmall, color = LiquidGlassColors.OnGlassSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(if (enabled) "Enabled" else "Off", style = LiquidGlassTypography.LabelLarge, modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = { checked ->
                    if (checked && !app.smartReplyPreferences.consented) showDisclosure = true
                    else {
                        app.smartReplyPreferences.enabled = checked
                        enabled = checked
                    }
                })
            }
            if (enabled) {
                if (accessibilityRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = LiquidGlassColors.AccentSuccess,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Accessibility service active · replies generated locally",
                            style = LiquidGlassTypography.BodySmall,
                            color = LiquidGlassColors.AccentSuccess
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Requires Bop’s Accessibility service. Turn it on in Android Accessibility settings; turn this switch off any time to stop reading visible app text.",
                            style = LiquidGlassTypography.BodySmall,
                            color = LiquidGlassColors.OnGlassSecondary
                        )
                        OutlinedButton(
                            onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Open Accessibility settings", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
