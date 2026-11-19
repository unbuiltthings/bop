package org.bop.dictation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.bop.dictation.BopApplication
import org.bop.dictation.storage.VocabularyPackStatus
import org.bop.dictation.storage.VocabularyRepository
import org.bop.dictation.storage.VocabularyTerm
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassShapes
import org.bop.dictation.ui.design.GlassCard
import org.bop.dictation.ui.design.LiquidGlassTypography
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun VocabularySettingsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as BopApplication
    val repository = remember(app) { app.vocabularyRepository }
    val scope = rememberCoroutineScope()
    var packStatus by remember { mutableStateOf(repository.packStatus()) }
    var personalTerms by remember { mutableStateOf(repository.personalTerms()) }
    var canonical by rememberSaveable { mutableStateOf("") }
    var variants by rememberSaveable { mutableStateOf("") }
    var showAddForm by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(repository) {
        if (packStatus.isInstalled && packStatus.autoUpdate) {
            packStatus = repository.refreshIfNeededOnWifi()
        }
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Vocabulary", style = LiquidGlassTypography.TitleMedium)
            Text(
                "Keep developer names and your preferred spellings on this device.",
                style = LiquidGlassTypography.BodySmall,
                color = LiquidGlassColors.OnGlassSecondary
            )

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Developer vocabulary pack", style = LiquidGlassTypography.LabelLarge)
                Text(
                    when {
                        packStatus.isUpdating -> "Updating from Wikidata…"
                        packStatus.isInstalled -> "${packStatus.termCount} names · updated ${formatDate(packStatus.updatedAtMillis)}"
                        else -> "Optional · downloaded and stored on this device"
                    },
                    style = LiquidGlassTypography.BodySmall,
                    color = LiquidGlassColors.OnGlassSecondary
                )
                packStatus.error?.let {
                    Text(it, style = LiquidGlassTypography.BodySmall, color = LiquidGlassColors.AccentError)
                }
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        packStatus = packStatus.copy(isUpdating = true, error = null)
                        packStatus = repository.refreshDeveloperPack(force = true, wifiOnly = true)
                    }
                },
                enabled = !packStatus.isUpdating,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (packStatus.isUpdating) "Updating…" else if (packStatus.isInstalled) "Refresh pack" else "Download pack",
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (packStatus.isInstalled) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Weekly Wi-Fi updates", style = LiquidGlassTypography.LabelLarge)
                        Text("Downloads only vocabulary data, never speech or transcripts.", style = LiquidGlassTypography.BodySmall, color = LiquidGlassColors.OnGlassSecondary)
                    }
                    Switch(
                        checked = packStatus.autoUpdate,
                        onCheckedChange = {
                            repository.setAutoUpdate(it)
                            packStatus = repository.packStatus()
                        }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Personal vocabulary", style = LiquidGlassTypography.LabelLarge)
                    Text(
                        "${personalTerms.size} custom term${if (personalTerms.size != 1) "s" else ""}",
                        style = LiquidGlassTypography.BodySmall,
                        color = LiquidGlassColors.OnGlassSecondary
                    )
                }
                TextButton(onClick = { showAddForm = !showAddForm }) {
                    Icon(
                        if (showAddForm) Icons.Filled.Close else Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = LiquidGlassColors.AccentPrimary
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAddForm) "Cancel" else "Add term", color = LiquidGlassColors.AccentPrimary, fontWeight = FontWeight.SemiBold)
                }
            }

            AnimatedVisibility(visible = showAddForm) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    OutlinedTextField(
                        value = canonical,
                        onValueChange = { canonical = it.take(80) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Name or technical term") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = variants,
                        onValueChange = { variants = it.take(240) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Spelling variants, separated by commas") },
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            repository.addPersonalTerm(canonical, variants.split(','))
                            personalTerms = repository.personalTerms()
                            canonical = ""
                            variants = ""
                            showAddForm = false
                        },
                        enabled = canonical.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LiquidGlassColors.AccentPrimary,
                            contentColor = LiquidGlassColors.AccentPrimaryOn
                        )
                    ) { Text("Save term", fontWeight = FontWeight.Bold) }
                }
            }

            if (personalTerms.isNotEmpty()) {
                Text("Saved on this device", style = LiquidGlassTypography.LabelSmall, color = LiquidGlassColors.OnGlassSecondary)
                personalTerms.take(5).forEach { term ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text(term.canonical, style = LiquidGlassTypography.BodyMedium)
                            if (term.variants.isNotEmpty()) {
                                Text(term.variants.joinToString(), style = LiquidGlassTypography.BodySmall, color = LiquidGlassColors.OnGlassSecondary)
                            }
                        }
                        IconButton(onClick = {
                            repository.removePersonalTerm(term.canonical)
                            personalTerms = repository.personalTerms()
                        }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove ${term.canonical}", tint = LiquidGlassColors.OnGlassSecondary)
                        }
                    }
                }
                if (personalTerms.size > 5) {
                    Text("${personalTerms.size - 5} more saved terms", style = LiquidGlassTypography.BodySmall, color = LiquidGlassColors.OnGlassSecondary)
                }
            }
        }
    }
}

private fun formatDate(timestamp: Long): String = if (timestamp > 0L) {
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(timestamp))
} else "unknown"
