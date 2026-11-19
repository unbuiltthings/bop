package org.bop.dictation.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import org.bop.dictation.BopApplication
import org.bop.dictation.engine.AudioFileDecoder
import org.bop.dictation.engine.FormattingProfileManager
import org.bop.dictation.engine.VoiceCommandParser
import org.bop.dictation.ui.design.LiquidGlassColors
import org.bop.dictation.ui.design.LiquidGlassTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AudioShareState {
    LOADING,
    TRANSCRIBING,
    COMPLETED,
    ERROR
}

class AudioShareActivity : ComponentActivity() {

    private var state by mutableStateOf(AudioShareState.LOADING)
    private var transcriptText by mutableStateOf("")
    private var statusDetail by mutableStateOf("Preparing audio file…")
    private var inferenceMs by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val audioUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: intent.data
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM) ?: intent.data
        }

        setContent {
            LiquidGlassTheme {
                Scaffold(
                    containerColor = LiquidGlassColors.SurfaceBase
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight(),
                            shape = RoundedCornerShape(24.dp),
                            color = LiquidGlassColors.SurfaceElevated,
                            border = androidx.compose.foundation.BorderStroke(1.dp, LiquidGlassColors.BorderPrimary)
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(24.dp)
                                    .fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Voice Note Transcription",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = LiquidGlassColors.OnGlassPrimary
                                    )
                                    IconButton(onClick = { finish() }) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Close",
                                            tint = LiquidGlassColors.OnGlassSecondary
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                when (state) {
                                    AudioShareState.LOADING, AudioShareState.TRANSCRIBING -> {
                                        CircularProgressIndicator(
                                            color = LiquidGlassColors.AccentPrimary,
                                            modifier = Modifier.size(48.dp)
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Text(
                                            statusDetail,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = LiquidGlassColors.OnGlassSecondary
                                        )
                                    }
                                    AudioShareState.COMPLETED -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 100.dp, max = 280.dp)
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(LiquidGlassColors.SurfaceOverlay)
                                                .padding(16.dp)
                                                .verticalScroll(rememberScrollState())
                                        ) {
                                            Text(
                                                text = transcriptText,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = LiquidGlassColors.OnGlassPrimary,
                                                lineHeight = 22.sp
                                            )
                                        }

                                        if (inferenceMs > 0) {
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                "Transcribed locally in ${inferenceMs}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = LiquidGlassColors.OnGlassTertiary
                                            )
                                        }

                                        Spacer(modifier = Modifier.height(20.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Button(
                                                onClick = { copyTranscript() },
                                                modifier = Modifier.weight(1f),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = LiquidGlassColors.AccentPrimary,
                                                    contentColor = LiquidGlassColors.AccentPrimaryOn
                                                ),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Copy")
                                            }

                                            OutlinedButton(
                                                onClick = { shareTranscript() },
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(12.dp)
                                            ) {
                                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Share")
                                            }
                                        }
                                    }
                                    AudioShareState.ERROR -> {
                                        Text(
                                            text = statusDetail,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = LiquidGlassColors.AccentError
                                        )
                                        Spacer(modifier = Modifier.height(16.dp))
                                        Button(
                                            onClick = { finish() },
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("Close")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (audioUri != null) {
            transcribeAudioUri(audioUri)
        } else {
            state = AudioShareState.ERROR
            statusDetail = "No audio stream found in share request"
        }
    }

    private fun transcribeAudioUri(uri: Uri) {
        val app = BopApplication.instance
        if (!app.speechEngine.isModelLoaded) {
            state = AudioShareState.ERROR
            statusDetail = "Open Bop first and ensure a speech model is selected"
            return
        }

        lifecycleScope.launch {
            try {
                state = AudioShareState.LOADING
                statusDetail = "Decoding audio note…"
                val samples = AudioFileDecoder.decodeToMono16kFloat(applicationContext, uri)

                if (samples.isEmpty()) {
                    state = AudioShareState.ERROR
                    statusDetail = "Could not decode audio format"
                    return@launch
                }

                state = AudioShareState.TRANSCRIBING
                statusDetail = "Transcribing speech on-device…"

                val result = withContext(Dispatchers.Default) {
                    app.speechEngine.transcribe(samples)
                }

                val parsed = VoiceCommandParser.parse(result.text)
                val cleaned = org.bop.dictation.engine.TranscriptCleanupEngine.cleanup(parsed.processedText)
                val formatted = FormattingProfileManager.applyProfile(
                    cleaned,
                    FormattingProfileManager.resolveDefaultProfile(callingPackage)
                )

                if (formatted.isNotBlank()) {
                    transcriptText = formatted
                    inferenceMs = result.inferenceTimeMs
                    state = AudioShareState.COMPLETED
                } else {
                    state = AudioShareState.ERROR
                    statusDetail = "No spoken words were recognized in this audio file"
                }
            } catch (t: Throwable) {
                state = AudioShareState.ERROR
                statusDetail = "Transcription failed: ${t.message}"
            }
        }
    }

    private fun copyTranscript() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Bop Voice Note", transcriptText))
        Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun shareTranscript() {
        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, transcriptText)
            type = "text/plain"
        }
        startActivity(Intent.createChooser(sendIntent, "Share Transcript"))
    }
}
