package org.bop.dictation.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.bop.dictation.BopApplication
import org.bop.dictation.ui.design.GlassCard
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassTypography

@Composable
fun ManglishSettingsCard(modifier: Modifier = Modifier) {
    val app = remember { BopApplication.instance }
    var enabled by remember { mutableStateOf(app.manglishPreferences?.enabled ?: false) }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Manglish output", style = LiquidGlassTypography.TitleMedium)
            Text("When the Malayalam model is active, convert transcript output to Roman (Manglish) instead of Malayalam script.", style = LiquidGlassTypography.BodySmall, color = LiquidGlassColors.OnGlassSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(if (enabled) "On" else "Off", style = LiquidGlassTypography.LabelLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        app.manglishPreferences?.enabled = checked
                        enabled = checked
                    }
                )
            }
        }
    }
}
