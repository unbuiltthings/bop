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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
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
import org.bop.dictation.models.ModelCatalog
import org.bop.dictation.ui.design.GlassButton
import org.bop.dictation.ui.design.GlassButtonVariant
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassTypography

@Composable
fun SmartVoiceCommandsSettingsCard(
    modifier: Modifier = Modifier,
    onManageModels: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val app = context.applicationContext as BopApplication
    var enabled by remember { mutableStateOf(app.smartVoiceCommandPreferences.enabled) }
    val isModelLoaded = app.decisionEngine.isModelLoaded
    val isModelInstalled = app.storageManager.isModelInstalled(ModelCatalog.LAYA_INT4)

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
                                if (isModelLoaded) "Laya Q4 • experimental" else "80ms budget",
                                style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary)
                            )
                        }

                        Text(
                            if (isModelLoaded) {
                                "On-device Laya Q4 decision model loaded. It has not been calibrated for Bop voice commands, so it will ask for confirmation before actions."
                            } else {
                                "Using the calibrated heuristic fallback. The experimental English Laya Q4 model is available in the Models tab as a 452 MB download."
                            },
                            style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
                        )

                        if (!isModelInstalled && onManageModels != null) {
                            GlassButton(
                                onClick = onManageModels,
                                variant = GlassButtonVariant.Secondary,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, tint = LiquidGlassColors.AccentPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("Download Laya Q4 (452 MB)", style = LiquidGlassTypography.LabelMedium)
                                Spacer(Modifier.weight(1f))
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = LiquidGlassColors.OnGlassTertiary)
                            }
                        }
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
