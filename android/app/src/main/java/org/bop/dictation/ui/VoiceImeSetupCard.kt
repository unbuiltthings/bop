package org.bop.dictation.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.bop.dictation.ui.design.GlassCard
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassTypography

@Composable
fun VoiceImeSetupCard(context: Context) {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    val isEnabled = imm.enabledInputMethodList.any { it.packageName == context.packageName }
    val currentIme = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.DEFAULT_INPUT_METHOD
    )
    val isActive = currentIme?.startsWith(context.packageName) == true

    GlassCard(
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(42.dp).clip(CircleShape)
                        .background(LiquidGlassColors.AccentSuccess.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Security,
                        contentDescription = null,
                        tint = LiquidGlassColors.AccentSuccess,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Voice keyboard", style = LiquidGlassTypography.TitleMedium)
                    Text(
                        when {
                            !isEnabled -> "Not enabled yet"
                            !isActive -> "Enabled · select Bop"
                            else -> "Ready to use"
                        },
                        style = LiquidGlassTypography.BodySmall,
                        color = if (isActive) LiquidGlassColors.AccentSuccess else LiquidGlassColors.OnGlassSecondary
                    )
                }
            }

            HorizontalDivider(color = LiquidGlassColors.BorderSecondary)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Speech recognition stays on this device.",
                    style = LiquidGlassTypography.BodySmall,
                    color = LiquidGlassColors.OnGlassSecondary,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )

                OutlinedButton(
                    onClick = {
                        if (isEnabled) imm.showInputMethodPicker()
                        else context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    },
                    modifier = Modifier.heightIn(min = 44.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        when {
                            !isEnabled -> "Enable"
                            !isActive -> "Choose"
                            else -> "Switch"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
