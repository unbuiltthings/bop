package org.bop.dictation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bop.dictation.BopApplication
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassTypography

@Composable
fun SmartVoiceCommandsSettingsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as BopApplication
    var enabled by remember { mutableStateOf(app.smartVoiceCommandPreferences.enabled) }
    val isModelLoaded = app.decisionEngine.isModelLoaded

    org.bop.dictation.ui.design.GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Smart voice commands", style = LiquidGlassTypography.TitleMedium)
            Text(
                "Intelligently distinguishes editing directives (like 'scratch that' or 'undo') from normal speech. Destructive actions require high confidence (≥95%) to prevent accidental discards. Runs 100% on-device.",
                style = LiquidGlassTypography.BodySmall,
                color = LiquidGlassColors.OnGlassSecondary
            )

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (enabled) "Enabled (Smart Intent Routing)" else "Basic commands only (Regex)",
                    style = LiquidGlassTypography.LabelLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        app.smartVoiceCommandPreferences.enabled = checked
                        enabled = checked
                    }
                )
            }

            if (enabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isModelLoaded) LiquidGlassColors.AccentSuccess.copy(alpha = 0.08f)
                            else LiquidGlassColors.SurfaceGlassSubtle,
                    border = BorderStroke(
                        1.dp,
                        if (isModelLoaded) LiquidGlassColors.AccentSuccess.copy(alpha = 0.25f)
                        else LiquidGlassColors.BorderSecondary
                    )
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isModelLoaded) LiquidGlassColors.AccentSuccess else Color(0xFFFCD34D))
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (isModelLoaded) "NEURAL CDM ACTIVE" else "CALIBRATED HEURISTIC MODE",
                                style = LiquidGlassTypography.LabelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.06.sp,
                                    color = if (isModelLoaded) LiquidGlassColors.AccentSuccess else Color(0xFFFCD34D)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                if (isModelLoaded) "Qwen2.5 CDM" else "80ms budget",
                                style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary)
                            )
                        }

                        Text(
                            if (isModelLoaded) {
                                "On-device Qwen2.5 decision model loaded. Its output is not calibrated, so it asks for confirmation before actions."
                            } else {
                                "Using the deterministic on-device command fallback."
                            },
                            style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
                        )

                    }
                }

                // Architectural Specification Badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SpecPill(label = "80ms Timeout", modifier = Modifier.weight(1f))
                    SpecPill(label = "≥95% Destructive Gate", modifier = Modifier.weight(1f))
                    SpecPill(label = "60-95% Action Chips", modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SpecPill(label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = LiquidGlassColors.SurfaceGlassSubtle,
        border = BorderStroke(1.dp, LiquidGlassColors.GlassBorder)
    ) {
        Text(
            label,
            style = LiquidGlassTypography.LabelSmall.copy(fontSize = 10.sp),
            color = LiquidGlassColors.OnGlassTertiary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            maxLines = 1
        )
    }
}
