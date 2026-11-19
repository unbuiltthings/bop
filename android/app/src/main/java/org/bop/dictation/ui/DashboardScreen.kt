package org.bop.dictation.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.bop.dictation.accessibility.DictationAccessibilityService
import org.bop.dictation.models.ModelMetadata
import org.bop.dictation.models.ModelRecommendation
import org.bop.dictation.models.RecommendationLevel
import org.bop.dictation.models.ModelPurpose
import org.bop.dictation.models.HuggingFaceModelCandidate
import org.bop.dictation.overlay.FloatingDictationService
import org.bop.dictation.profiler.DeviceProfile
import org.bop.dictation.profiler.DeviceTier
import org.bop.dictation.storage.DownloadState
import org.bop.dictation.ui.design.*

// ============================================================================
// MAIN DASHBOARD SCREEN - Liquid Glass
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    initialPage: Int = 0,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedPage by rememberSaveable(initialPage) { mutableIntStateOf(initialPage.coerceIn(0, 3)) }
    var activityResume by remember { mutableIntStateOf(0) }
    var downloadCandidate by remember { mutableStateOf<ModelMetadata?>(null) }
    var modelToRemove by remember { mutableStateOf<ModelMetadata?>(null) }
    var showModelDiagnostic by rememberSaveable { mutableStateOf(false) }
    var wifiOnly by remember { mutableStateOf(false) }
    var huggingFaceQuery by rememberSaveable { mutableStateOf("") }
    var huggingFacePurpose by rememberSaveable { mutableStateOf(ModelPurpose.SPEECH_RECOGNITION) }
    val imm = remember(context) {
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    }
    val imeEnabled = remember(state, activityResume) {
        imm.enabledInputMethodList.any { it.packageName == context.packageName }
    }
    val imeActive = remember(state, activityResume) {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith(context.packageName) == true
    }
    val installedModel = state.recommendations.firstOrNull {
        it.model.id in state.installedModelIds
    }?.model
    val bestFit = remember(state.recommendations, state.preferredLanguages) {
        viewModel.bestFit(state.recommendations, state.preferredLanguages)
    }
    var pendingMicrophoneAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var microphonePermissionDenied by remember { mutableStateOf(false) }
    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        microphonePermissionDenied = !granted
        if (granted) pendingMicrophoneAction?.invoke()
        pendingMicrophoneAction = null
    }
    fun withMicrophonePermission(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            pendingMicrophoneAction = action
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    DisposableEffect(selectedPage) {
        onDispose { if (selectedPage == 3) viewModel.clearTestResults() }
    }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                activityResume++
                viewModel.refreshState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sortedRecommendations = remember(state.recommendations, state.preferredLanguages) {
        state.recommendations.sortedWith(
            compareBy<ModelRecommendation> { it.level == RecommendationLevel.NOT_RECOMMENDED }
                .thenByDescending { viewModel.languageCoverage(it.model, state.preferredLanguages) }
                .thenByDescending { it.score }
        )
    }
    val catalogLanguages = remember(sortedRecommendations, state.preferredLanguages) {
        (sortedRecommendations.flatMap { it.model.languages } + state.preferredLanguages)
            .filterNot { it.contains("99+") }
            .distinct()
            .sorted()
    }
    val visibleRecommendations = remember(sortedRecommendations, state.preferredLanguages) {
        if (state.preferredLanguages.isEmpty()) sortedRecommendations
        else sortedRecommendations.filter { recommendation ->
            val languages = recommendation.model.languages
            languages.any { it in state.preferredLanguages } || languages.any { it.contains("99+") }
        }
    }

    Scaffold(
        containerColor = LiquidGlassColors.SurfaceBase,
        topBar = { if (selectedPage == 0) GlassTopAppBar() }
    ) { paddingValues ->
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .then(if (selectedPage == 0) Modifier else Modifier.statusBarsPadding())
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val accent = LiquidGlassColors.AccentPrimary
                val info = LiquidGlassColors.AccentInfo
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.11f), accent.copy(alpha = 0f)),
                        center = Offset(size.width * 0.92f, size.height * 0.08f),
                        radius = size.width * 0.72f
                    ),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.92f, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(info.copy(alpha = 0.08f), info.copy(alpha = 0f)),
                        center = Offset(size.width * 0.02f, size.height * 0.56f),
                        radius = size.width * 0.62f
                    ),
                    radius = size.width * 0.62f,
                    center = Offset(size.width * 0.02f, size.height * 0.56f)
                )
            }
            Crossfade(
                targetState = selectedPage,
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                label = "dashboardPage"
            ) { page ->
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = LiquidGlassSpacing.Lg,
                        end = LiquidGlassSpacing.Lg,
                        top = if (page == 0) 4.dp else LiquidGlassSpacing.Md,
                        bottom = 100.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Lg),
                    modifier = Modifier.fillMaxSize()
                ) {
                    when (page) {
                        0 -> {
                            item {
                                UnifiedDictationStageCard(
                                    modifier = Modifier.fillParentMaxHeight(),
                                    activeModelId = state.activeModelId,
                                    activeModelName = state.recommendations.firstOrNull {
                                        it.model.id == state.activeModelId
                                    }?.model?.name,
                                    recommendedModel = bestFit?.model,
                                    installedModel = installedModel,
                                    recommendedDownloadState = bestFit?.model?.let {
                                        state.downloadStates[it.id] ?: DownloadState.Idle
                                    } ?: DownloadState.Idle,
                                    imeEnabled = imeEnabled,
                                    imeActive = imeActive,
                                    isRecording = state.isTestingRecording,
                                    transcriptionText = state.testTranscriptionText,
                                    statsText = state.testInferenceStats,
                                    amplitude = state.audioAmplitude,
                                    onPrimaryAction = {
                                        when {
                                            state.activeModelId == null && bestFit == null -> selectedPage = 1
                                            state.activeModelId == null -> {
                                                if (installedModel != null) viewModel.activateModel(installedModel)
                                                else downloadCandidate = bestFit?.model
                                            }
                                            !imeEnabled -> context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                                            !imeActive -> imm.showInputMethodPicker()
                                            else -> withMicrophonePermission {
                                                context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                                            }
                                        }
                                    },
                                    onManageModels = { selectedPage = 1 },
                                    onKeyboardTest = { showModelDiagnostic = false; selectedPage = 3 },
                                    onSetupKeyboard = {
                                        if (!imeEnabled) context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                                        else if (!imeActive) imm.showInputMethodPicker()
                                    },
                                    onStartRecord = { withMicrophonePermission { viewModel.startTestRecording() } },
                                    onStopRecord = { viewModel.stopTestRecording() }
                                )
                            }
                        }
                        1 -> {
                            item {
                                GlassSectionHeader(
                                    title = "Speech models",
                                    subtitle = "A quick catalog of speech and on-device decision models."
                                )
                            }
                            item {
                                ActiveModelSpotlightCard(
                                    activeModel = state.recommendations.firstOrNull { it.model.id == state.activeModelId }?.model,
                                    recommendedModel = bestFit?.model,
                                    installedModelIds = state.installedModelIds,
                                    onManageModels = { selectedPage = 1 }
                                )
                            }
                            item {
                                LanguageFilterBar(
                                    languages = catalogLanguages,
                                    selectedLanguages = state.preferredLanguages,
                                    inferredFromDevice = state.preferredLanguagesInferred,
                                    onClear = { viewModel.setPreferredLanguages(emptySet()) },
                                    onToggle = { language ->
                                        val updated = state.preferredLanguages.toMutableSet()
                                        if (!updated.add(language)) updated.remove(language)
                                        viewModel.setPreferredLanguages(updated)
                                    }
                                )
                            }
                            val installedRecs = visibleRecommendations.filter { state.installedModelIds.contains(it.model.id) }
                            val availableRecs = visibleRecommendations.filterNot { state.installedModelIds.contains(it.model.id) }

                            if (installedRecs.isNotEmpty() || availableRecs.isNotEmpty()) {
                                item {
                                    GroupedModelSection(
                                        title = "On this device",
                                        countLabel = "${installedRecs.size} installed",
                                        emptyLabel = if (installedRecs.isEmpty()) {
                                            "No installed speech models match this language."
                                        } else {
                                            null
                                        }
                                    ) {
                                        installedRecs.forEachIndexed { index, rec ->
                                            CompactModelRow(
                                                recommendation = rec,
                                                isInstalled = true,
                                                isActive = state.activeModelId == rec.model.id,
                                                isDecisionModel = false,
                                                isDecisionActive = false,
                                                downloadState = state.downloadStates[rec.model.id] ?: DownloadState.Idle,
                                                preferredLanguages = state.preferredLanguages,
                                                languageCoverage = viewModel.languageCoverage(rec.model, state.preferredLanguages),
                                                onDownload = { downloadCandidate = rec.model },
                                                onActivate = { viewModel.activateModel(rec.model) },
                                                onDelete = { modelToRemove = rec.model }
                                            )
                                            if (index != installedRecs.lastIndex) ModelRowDivider()
                                        }
                                    }
                                }
                            }

                            if (availableRecs.isNotEmpty()) {
                                item {
                                    GroupedModelSection(
                                        title = "Available to download",
                                        countLabel = "${availableRecs.size} models"
                                    ) {
                                        availableRecs.forEachIndexed { index, rec ->
                                            CompactModelRow(
                                                recommendation = rec,
                                                isInstalled = false,
                                                isActive = false,
                                                isDecisionModel = false,
                                                isDecisionActive = false,
                                                downloadState = state.downloadStates[rec.model.id] ?: DownloadState.Idle,
                                                preferredLanguages = state.preferredLanguages,
                                                languageCoverage = viewModel.languageCoverage(rec.model, state.preferredLanguages),
                                                onDownload = { downloadCandidate = rec.model },
                                                onActivate = { viewModel.activateModel(rec.model) },
                                                onDelete = { modelToRemove = rec.model }
                                            )
                                            if (index != availableRecs.lastIndex) ModelRowDivider()
                                        }
                                    }
                                }
                            } else if (installedRecs.isEmpty()) {
                                item {
                                    NoModelsForLanguageCard(
                                        languages = state.preferredLanguages,
                                        onClear = { viewModel.setPreferredLanguages(emptySet()) }
                                    )
                                }
                            }

                            val decisionRecommendations = state.decisionRecommendations
                            if (decisionRecommendations.isNotEmpty()) {
                                val installedDecision = decisionRecommendations.filter { it.model.id in state.installedModelIds }
                                val availableDecision = decisionRecommendations.filterNot { it.model.id in state.installedModelIds }
                                item {
                                    GlassSectionHeader(
                                        title = "Smart intent models",
                                        subtitle = "Optional on-device models for interpreting voice commands."
                                    )
                                }
                                if (installedDecision.isNotEmpty()) item {
                                    GroupedModelSection(
                                        title = "Installed decision models",
                                        countLabel = if (state.isDecisionModelActive) "active" else "${installedDecision.size} installed"
                                    ) {
                                        installedDecision.forEachIndexed { index, rec ->
                                            CompactModelRow(
                                                recommendation = rec,
                                                isInstalled = true,
                                                isActive = state.isDecisionModelActive,
                                                isDecisionModel = true,
                                                isDecisionActive = state.isDecisionModelActive,
                                                downloadState = state.downloadStates[rec.model.id] ?: DownloadState.Idle,
                                                preferredLanguages = emptySet(),
                                                languageCoverage = 0,
                                                onDownload = { downloadCandidate = rec.model },
                                                onActivate = { viewModel.activateDecisionModel(rec.model) },
                                                onDelete = { modelToRemove = rec.model }
                                            )
                                            if (index != installedDecision.lastIndex) ModelRowDivider()
                                        }
                                    }
                                }
                                if (availableDecision.isNotEmpty()) item {
                                    GroupedModelSection(
                                        title = "Available decision models",
                                        countLabel = "${availableDecision.size} models"
                                    ) {
                                        availableDecision.forEachIndexed { index, rec ->
                                            CompactModelRow(
                                                recommendation = rec,
                                                isInstalled = false,
                                                isActive = false,
                                                isDecisionModel = true,
                                                isDecisionActive = false,
                                                downloadState = state.downloadStates[rec.model.id] ?: DownloadState.Idle,
                                                preferredLanguages = emptySet(),
                                                languageCoverage = 0,
                                                onDownload = { downloadCandidate = rec.model },
                                                onActivate = { viewModel.activateDecisionModel(rec.model) },
                                                onDelete = { modelToRemove = rec.model }
                                            )
                                            if (index != availableDecision.lastIndex) ModelRowDivider()
                                        }
                                    }
                                }
                            }

                            val cleanupRecommendations = state.cleanupRecommendations
                            if (cleanupRecommendations.isNotEmpty()) {
                                val installedCleanup = cleanupRecommendations.filter { it.model.id in state.installedModelIds }
                                val availableCleanup = cleanupRecommendations.filterNot { it.model.id in state.installedModelIds }
                                item {
                                    GlassSectionHeader(
                                        title = "Transcript cleanup models",
                                        subtitle = "Optional on-device suggestions after the transcript is inserted."
                                    )
                                }
                                if (installedCleanup.isNotEmpty()) item {
                                    GroupedModelSection("Installed cleanup models", if (state.isCleanupModelActive) "ready" else "${installedCleanup.size} installed") {
                                        installedCleanup.forEachIndexed { index, rec ->
                                            CompactModelRow(
                                                recommendation = rec,
                                                isInstalled = true,
                                                isActive = false,
                                                isDecisionModel = true,
                                                isDecisionActive = state.isCleanupModelActive,
                                                downloadState = state.downloadStates[rec.model.id] ?: DownloadState.Idle,
                                                preferredLanguages = emptySet(), languageCoverage = 0,
                                                onDownload = { downloadCandidate = rec.model },
                                                onActivate = { viewModel.activateCleanupModel(rec.model) },
                                                onDelete = { modelToRemove = rec.model }
                                            )
                                            if (index != installedCleanup.lastIndex) ModelRowDivider()
                                        }
                                    }
                                }
                                if (availableCleanup.isNotEmpty()) item {
                                    GroupedModelSection("Available cleanup models", "${availableCleanup.size} models") {
                                        availableCleanup.forEachIndexed { index, rec ->
                                            CompactModelRow(
                                                recommendation = rec,
                                                isInstalled = false,
                                                isActive = false,
                                                isDecisionModel = true,
                                                isDecisionActive = false,
                                                downloadState = state.downloadStates[rec.model.id] ?: DownloadState.Idle,
                                                preferredLanguages = emptySet(), languageCoverage = 0,
                                                onDownload = { downloadCandidate = rec.model },
                                                onActivate = { viewModel.activateCleanupModel(rec.model) },
                                                onDelete = { modelToRemove = rec.model }
                                            )
                                            if (index != availableCleanup.lastIndex) ModelRowDivider()
                                        }
                                    }
                                }
                            }

                            if (state.experimentalModels.isNotEmpty()) item {
                                GroupedModelSection("Hugging Face experiments", "${state.experimentalModels.size} saved") {
                                    state.experimentalModels.forEachIndexed { index, model ->
                                        val recommendation = ModelRecommendation(
                                            model = model,
                                            level = RecommendationLevel.SUPPORTED,
                                            score = 0,
                                            reason = "Experimental. The runtime can load this model family, but Bop has not validated its quality, latency, or license."
                                        )
                                        val installed = model.id in state.installedModelIds
                                        CompactModelRow(
                                            recommendation = recommendation,
                                            isInstalled = installed,
                                                isActive = (model.purpose == ModelPurpose.SPEECH_RECOGNITION && model.id == state.activeModelId) ||
                                                    (model.purpose == ModelPurpose.VOICE_COMMANDS && model.id == state.activeDecisionModelId) ||
                                                    (model.purpose == ModelPurpose.TRANSCRIPT_CLEANUP && state.isCleanupModelActive),
                                            isDecisionModel = model.purpose != ModelPurpose.SPEECH_RECOGNITION,
                                                isDecisionActive = when (model.purpose) {
                                                    ModelPurpose.SPEECH_RECOGNITION -> model.id == state.activeModelId
                                                    ModelPurpose.VOICE_COMMANDS -> model.id == state.activeDecisionModelId
                                                    ModelPurpose.TRANSCRIPT_CLEANUP -> state.isCleanupModelActive
                                                },
                                            downloadState = state.downloadStates[model.id] ?: DownloadState.Idle,
                                            preferredLanguages = emptySet(), languageCoverage = 0,
                                            onDownload = { downloadCandidate = model },
                                            onActivate = {
                                                when (model.purpose) {
                                                    ModelPurpose.SPEECH_RECOGNITION -> viewModel.activateModel(model)
                                                    ModelPurpose.VOICE_COMMANDS -> viewModel.activateDecisionModel(model)
                                                    ModelPurpose.TRANSCRIPT_CLEANUP -> viewModel.activateCleanupModel(model)
                                                }
                                            },
                                            onDelete = { modelToRemove = model }
                                        )
                                        if (index != state.experimentalModels.lastIndex) ModelRowDivider()
                                    }
                                }
                            }

                            item {
                                HuggingFaceRegistryCard(
                                    query = huggingFaceQuery,
                                    onQueryChange = { huggingFaceQuery = it },
                                    purpose = huggingFacePurpose,
                                    onPurposeChange = { huggingFacePurpose = it },
                                    results = state.huggingFaceResults,
                                    searching = state.isSearchingHuggingFace,
                                    error = state.huggingFaceError,
                                    supportsGguf = state.supportsGgufModels,
                                    onSearch = { viewModel.searchHuggingFaceModels(huggingFaceQuery, huggingFacePurpose) },
                                    onDownload = { downloadCandidate = it }
                                )
                            }
                        }
                        2 -> {
                            item { GlassSectionHeader("Settings", "Preferences and device configuration") }
                            item {
                                GroupedSettingsPanel("Appearance & theme") {
                                    AppearanceSettingsCard(context)
                                }
                            }
                            item {
                                GroupedSettingsPanel("Keyboard & input tools") {
                                    VoiceImeSetupCard(context = context)
                                    GroupedSettingsDivider()
                                    GlassServiceControlCard(
                                        context = context,
                                        activeModelId = state.activeModelId,
                                        onToggleOverlay = { enabled ->
                                            if (enabled) FloatingDictationService.start(context)
                                            else FloatingDictationService.stop(context)
                                        }
                                    )
                                }
                            }
                            item {
                                GroupedSettingsPanel("Vocabulary & language") {
                                    VocabularySettingsCard()
                                    GroupedSettingsDivider()
                                    ManglishSettingsCard()
                                }
                            }
                            item {
                                GroupedSettingsPanel("Smart features") {
                                    SmartVoiceCommandsSettingsCard(onManageModels = { selectedPage = 1 })
                                    GroupedSettingsDivider()
                                    SmartReplySettingsCard()
                                }
                            }
                            item {
                                GroupedSettingsPanel("Device & system") {
                                    DeviceDetailsDisclosure(profile = state.deviceProfile)
                                    GroupedSettingsDivider()
                                    UpdateSettingsCard()
                                }
                            }
                        }
                        else -> {
                            item {
                                TextButton(onClick = { selectedPage = 0 }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Back to dictation")
                                }
                            }
                            item {
                                VoiceKeyboardTestCard(
                                    activeModelId = state.activeModelId,
                                    imeActive = imeActive,
                                    hasMicrophonePermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                                    microphonePermissionDenied = microphonePermissionDenied,
                                    onRequestMicrophone = {
                                        if (microphonePermissionDenied) {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                            )
                                        } else withMicrophonePermission {}
                                    },
                                    onChooseKeyboard = { imm.showInputMethodPicker() },
                                    onManageModels = { selectedPage = 1 }
                                )
                            }
                            item {
                                TextButton(
                                    onClick = { showModelDiagnostic = !showModelDiagnostic },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(if (showModelDiagnostic) "Hide speech model diagnostic" else "Run speech model diagnostic")
                                }
                            }
                            item(key = "speech_model_diagnostic") {
                                AnimatedVisibility(
                                    visible = showModelDiagnostic,
                                    enter = fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                                        expandVertically(
                                            expandFrom = Alignment.Top,
                                            animationSpec = tween(180, easing = FastOutSlowInEasing)
                                        ),
                                    exit = fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                        shrinkVertically(
                                            shrinkTowards = Alignment.Top,
                                            animationSpec = tween(180, easing = FastOutSlowInEasing)
                                        )
                                ) {
                                    GlassTestDictationCard(
                                        activeModelId = state.activeModelId,
                                        isRecording = state.isTestingRecording,
                                        transcriptionText = state.testTranscriptionText,
                                        statsText = state.testInferenceStats,
                                        amplitude = state.audioAmplitude,
                                        onStartRecord = { withMicrophonePermission { viewModel.startTestRecording() } },
                                        onStopRecord = { viewModel.stopTestRecording() }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Canvas(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(176.dp)
            ) {
                val base = LiquidGlassColors.SurfaceBase
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            0.34f to LiquidGlassColors.ShadowAmbient.copy(alpha = 0.12f),
                            0.72f to base.copy(alpha = 0.84f),
                            1f to base
                        ),
                        startY = 0f,
                        endY = size.height
                    ),
                    size = size
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(LiquidGlassColors.AccentPrimary.copy(alpha = 0.075f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.98f),
                        radius = size.width * 0.62f
                    ),
                    size = size
                )
            }

            FloatingCapsuleNavigationBar(
                selectedPage = if (selectedPage == 3) 0 else selectedPage,
                onSelectPage = { selectedPage = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            )
        }
    }
        if (downloadCandidate != null) {
            val model = downloadCandidate!!
            AlertDialog(
                onDismissRequest = { downloadCandidate = null },
                title = { Text("Download ${model.name}?") },
                text = {
                    Column {
                        Text(
                            buildString {
                                append("${model.downloadSizeMb} MB download. Inference runs on this device. ")
                                if (model.availability == org.bop.dictation.models.ModelAvailability.EXPERIMENTAL) {
                                    append("Experimental model: review its ${model.license ?: "unspecified"} license and expect unvalidated output. ")
                                }
                                append("Choose whether downloads may use mobile data.")
                            }
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
                            Text("Download on Wi-Fi only")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        downloadCandidate = null
                        viewModel.downloadModel(model, wifiOnly)
                    }) { Text("Download") }
                },
                dismissButton = {
                    TextButton(onClick = { downloadCandidate = null }) { Text("Cancel") }
                }
            )
        }
        if (modelToRemove != null) {
            val target = modelToRemove!!
            val isActiveTarget = target.id == state.activeModelId
            val alternatives = state.recommendations.map { it.model }
                .filter { it.id != target.id && it.id in state.installedModelIds }
            var replacementId by remember(target.id, alternatives) {
                mutableStateOf(alternatives.firstOrNull()?.id)
            }
            AlertDialog(
                onDismissRequest = { modelToRemove = null },
                title = { Text(if (isActiveTarget) "Choose another model first" else "Remove ${target.name}?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            when {
                                isActiveTarget && alternatives.isEmpty() -> "Install another model before removing the model used for dictation."
                                isActiveTarget -> "Choose an installed model to use before removing ${target.name}."
                                else -> "This removes the model files from this device."
                            }
                        )
                        if (isActiveTarget) alternatives.forEach { alternative ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { replacementId = alternative.id }
                            ) {
                                RadioButton(selected = replacementId == alternative.id, onClick = { replacementId = alternative.id })
                                Text(alternative.name)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !isActiveTarget || replacementId != null,
                        onClick = {
                            if (isActiveTarget) {
                                alternatives.firstOrNull { it.id == replacementId }?.let {
                                    viewModel.replaceActiveModelAndDelete(target, it)
                                }
                            } else {
                                viewModel.deleteModel(target)
                            }
                            modelToRemove = null
                        }
                    ) { Text(if (isActiveTarget) "Switch and remove" else "Remove") }
                },
                dismissButton = {
                    TextButton(onClick = { modelToRemove = null }) { Text("Cancel") }
                }
            )
        }
}

// ============================================================================
// FLOATING CAPSULE NAVIGATION BAR - Stadium Pill with Sliding Indicator
// ============================================================================

@Composable
fun FloatingCapsuleNavigationBar(
    selectedPage: Int,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = remember {
        listOf(
            Triple("Dictate", Icons.Filled.Mic, 0),
            Triple("Models", Icons.Filled.Storage, 1),
            Triple("Settings", Icons.Filled.Settings, 2)
        )
    }

    val activeIndex = selectedPage.coerceIn(0, 2)
    val haptic = LocalHapticFeedback.current

    val slotWidth = 76.dp
    val indicatorWidth = 72.dp
    val indicatorHeight = 42.dp
    val horizontalPadding = 6.dp

    val indicatorOffset by animateDpAsState(
        targetValue = horizontalPadding + 2.dp + (slotWidth * activeIndex),
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "navbar_indicator_offset"
    )

    val totalBarWidth = (slotWidth.value * items.size + horizontalPadding.value * 2).dp
    val darkSurface = LiquidGlassColors.SurfaceBase.red < 0.5f
    val barFill = if (darkSurface) {
        Brush.verticalGradient(listOf(Color(0xE52A2E39), Color(0xE0151822), Color(0xD90C0F17)))
    } else {
        Brush.verticalGradient(listOf(Color(0xF2FFFFFF), Color(0xE8F5F7FA), Color(0xDDE3E9F0)))
    }
    val rim = if (darkSurface) {
        Brush.verticalGradient(listOf(Color(0x88FFFFFF), Color(0x35FFFFFF), Color(0x12FFFFFF)))
    } else {
        Brush.verticalGradient(listOf(Color(0xF2FFFFFF), Color(0x70FFFFFF), Color(0x508C98A8)))
    }

    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        shadowElevation = 14.dp,
        modifier = modifier
            .width(totalBarWidth)
            .height(56.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(barFill)
                .border(BorderStroke(1.dp, rim), CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            // Narrow specular reflection across the inner upper rim.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 1.5.dp)
                    .fillMaxWidth(0.72f)
                    .height(1.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = if (darkSurface) 0.72f else 0.92f), Color.Transparent)
                        )
                    )
            )

            // The selected tab reads as a luminous glass lens, not a flat color fill.
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .size(width = indicatorWidth, height = indicatorHeight)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                LiquidGlassColors.AccentPrimary.copy(alpha = if (darkSurface) 0.40f else 0.24f),
                                LiquidGlassColors.AccentPrimary.copy(alpha = if (darkSurface) 0.25f else 0.12f),
                                LiquidGlassColors.AccentPrimary.copy(alpha = if (darkSurface) 0.17f else 0.08f)
                            )
                        )
                    )
                    .border(
                        BorderStroke(
                            1.dp,
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (darkSurface) 0.76f else 0.92f),
                                    LiquidGlassColors.AccentPrimary.copy(alpha = 0.48f),
                                    Color.White.copy(alpha = if (darkSurface) 0.16f else 0.36f)
                                )
                            )
                        ),
                        CircleShape
                    )
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp)
                        .width(34.dp)
                        .height(1.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = if (darkSurface) 0.82f else 0.95f), Color.Transparent)
                            )
                        )
                )
            }

            // Interactive Tab Slots
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalPadding),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEach { (label, icon, page) ->
                    val isSelected = activeIndex == page
                    val iconTint by animateColorAsState(
                        targetValue = if (isSelected) {
                            if (darkSurface) Color.White else LiquidGlassColors.AccentPrimary
                        } else LiquidGlassColors.OnGlassSecondary,
                        animationSpec = tween(durationMillis = 180),
                        label = "icon_tint_$page"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.08f else 1.0f,
                        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                        label = "icon_scale_$page"
                    )

                    Box(
                        modifier = Modifier
                            .width(slotWidth)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = {
                                    if (selectedPage != page) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectPage(page)
                                    }
                                }
                            )
                            .semantics {
                                this.selected = isSelected
                                this.contentDescription = label
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier
                                .size(24.dp)
                                .graphicsLayer(scaleX = iconScale, scaleY = iconScale)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceDetailsDisclosure(profile: DeviceProfile) {
    var expanded by remember { mutableStateOf(false) }
    val grouped = LocalGroupedGlassContent.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            onClick = { expanded = !expanded },
            shape = LiquidGlassShapes.Xxl,
            color = if (grouped) Color.Transparent else LiquidGlassColors.SurfaceCard,
            border = if (grouped) null else BorderStroke(1.dp, LiquidGlassColors.BorderPrimary),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(40.dp).clip(CircleShape)
                        .background(LiquidGlassColors.SurfaceGlass),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Memory, contentDescription = null, tint = LiquidGlassColors.OnGlassSecondary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Device details", style = LiquidGlassTypography.TitleMedium)
                    Text("View device and app information", style = LiquidGlassTypography.BodySmall)
                }
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Hide device details" else "Show device details",
                    tint = LiquidGlassColors.OnGlassSecondary
                )
            }
        }
        AnimatedVisibility(visible = expanded) {
            GlassDeviceHardwareCard(profile = profile)
        }
    }
}

@Composable
private fun AppearanceSettingsCard(context: Context) {
    val appearance = AppAppearanceSettings.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = LiquidGlassShapes.Xxl
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Appearance", style = LiquidGlassTypography.TitleMedium)
            Spacer(Modifier.height(4.dp))
            Text("Match your device or choose a look.", style = LiquidGlassTypography.BodySmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AppearanceMode.entries.forEach { mode ->
                    val selected = appearance.mode == mode
                    val icon = when (mode) {
                        AppearanceMode.SYSTEM -> Icons.Filled.SettingsBrightness
                        AppearanceMode.LIGHT -> Icons.Filled.LightMode
                        AppearanceMode.DARK -> Icons.Filled.DarkMode
                    }
                    Surface(
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp).selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { AppAppearanceSettings.update(context, appearance.copy(mode = mode)) }
                        ),
                        shape = LiquidGlassShapes.Lg,
                        color = if (selected) LiquidGlassColors.AccentPrimary.copy(alpha = 0.12f) else LiquidGlassColors.SurfaceGlassSubtle,
                        border = BorderStroke(1.dp, if (selected) LiquidGlassColors.AccentPrimary else LiquidGlassColors.BorderSecondary)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, contentDescription = null, tint = if (selected) LiquidGlassColors.AccentPrimary else LiquidGlassColors.OnGlassSecondary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.weight(1f))
                                if (selected) Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = LiquidGlassColors.AccentPrimary, modifier = Modifier.size(18.dp))
                            }
                            Text(mode.label, style = LiquidGlassTypography.LabelLarge, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Accent color", style = LiquidGlassTypography.LabelLarge)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AccentTheme.entries.forEach { accent ->
                    val selected = appearance.accent == accent
                    Surface(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { AppAppearanceSettings.update(context, appearance.copy(accent = accent)) }
                        ),
                        shape = LiquidGlassShapes.Lg,
                        color = if (selected) LiquidGlassColors.AccentPrimary.copy(alpha = 0.12f) else LiquidGlassColors.SurfaceGlassSubtle,
                        border = BorderStroke(1.dp, if (selected) LiquidGlassColors.AccentPrimary else LiquidGlassColors.BorderSecondary)
                    ) {
                        Box(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 8.dp)) {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(Modifier.size(14.dp).clip(CircleShape).background(accent.lightColor))
                                Text(accent.label, style = LiquidGlassTypography.LabelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (selected) Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "Selected",
                                tint = LiquidGlassColors.AccentPrimary,
                                modifier = Modifier.align(Alignment.TopEnd).size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupStatusRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    ready: Boolean,
    onClick: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick).padding(vertical = 4.dp, horizontal = 4.dp) else Modifier)
    ) {
        Icon(icon, contentDescription = null, tint = LiquidGlassColors.AccentPrimary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = LiquidGlassTypography.LabelSmall)
            Text(value, style = LiquidGlassTypography.BodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            if (ready) Icons.Filled.CheckCircle else Icons.Filled.ChevronRight,
            contentDescription = if (ready) "Ready" else "Needs setup",
            tint = if (ready) LiquidGlassColors.AccentSuccess else LiquidGlassColors.OnGlassTertiary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun UnifiedDictationStageCard(
    modifier: Modifier = Modifier,
    activeModelId: String?,
    activeModelName: String?,
    recommendedModel: ModelMetadata?,
    installedModel: ModelMetadata?,
    recommendedDownloadState: DownloadState,
    imeEnabled: Boolean,
    imeActive: Boolean,
    isRecording: Boolean,
    transcriptionText: String,
    statsText: String,
    amplitude: Float,
    onPrimaryAction: () -> Unit,
    onManageModels: () -> Unit,
    onKeyboardTest: () -> Unit,
    onSetupKeyboard: () -> Unit,
    onStartRecord: () -> Unit,
    onStopRecord: () -> Unit
) {
    val ready = activeModelId != null
    val visibleTranscript = transcriptionText.takeIf {
        it.isNotBlank() && it != "Ready to dictate" && it != "Listening..."
    }
    val voiceAction = if (isRecording) onStopRecord else onStartRecord
    val voiceActionDescription = if (isRecording) "Stop dictation" else "Start a test dictation"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 600.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = LiquidGlassShapes.Pill,
                color = LiquidGlassColors.SurfaceGlassStrong,
                border = BorderStroke(0.7.dp, LiquidGlassColors.SubtleSpecularBorderBrush)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(LiquidGlassColors.AccentPrimary))
                    Text(
                        "PRIVATE VOICE",
                        style = LiquidGlassTypography.LabelSmall.copy(
                            color = LiquidGlassColors.AccentPrimary,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.08.sp
                        )
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (ready) "ON DEVICE · READY" else "SETUP REQUIRED",
                style = LiquidGlassTypography.LabelSmall.copy(
                    color = if (ready) LiquidGlassColors.AccentSuccess else LiquidGlassColors.OnGlassTertiary,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.04.sp
                ),
                maxLines = 1
            )
        }

        Spacer(Modifier.height(22.dp))
        Text(
            when {
                isRecording -> "Listening to your voice."
                ready -> "Speak. It’s already on device."
                else -> "Your voice,\nready to go."
            },
            style = LiquidGlassTypography.HeadlineLarge.copy(lineHeight = 32.sp),
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Start
        )
        Spacer(Modifier.height(7.dp))
        Text(
            when {
                isRecording -> "Tap the microphone when you’re finished."
                ready -> "Private dictation, processed entirely on this device."
                else -> "Choose an on-device speech model to get started."
            },
            style = LiquidGlassTypography.BodyMedium.copy(color = LiquidGlassColors.OnGlassSecondary),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.weight(0.72f, fill = true))

        if (ready) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(196.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(LiquidGlassColors.AccentPrimary.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.minDimension * 0.49f
                        ),
                        radius = size.minDimension * 0.49f,
                        center = Offset(size.width / 2f, size.height / 2f)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(166.dp)
                        .clip(CircleShape)
                        .background(LiquidGlassColors.AccentPrimary.copy(alpha = if (isRecording) 0.16f else 0.08f))
                        .border(BorderStroke(1.dp, LiquidGlassColors.AccentPrimary.copy(alpha = 0.2f)), CircleShape)
                )
                Surface(
                    onClick = voiceAction,
                    shape = CircleShape,
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, LiquidGlassColors.SpecularBorderBrush),
                    shadowElevation = 14.dp,
                    modifier = Modifier
                        .size(116.dp)
                        .glassPressable()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        LiquidGlassColors.AccentPrimary.copy(alpha = 0.94f),
                                        LiquidGlassColors.AccentPrimary.copy(alpha = 0.78f),
                                        LiquidGlassColors.AccentPrimary.copy(alpha = 0.68f)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = voiceActionDescription,
                            tint = LiquidGlassColors.AccentPrimaryOn,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (isRecording) "TAP TO FINISH" else "TAP TO TRY YOUR VOICE",
                style = LiquidGlassTypography.LabelSmall.copy(
                    color = LiquidGlassColors.OnGlassTertiary,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.08.sp
                )
            )
            GlassWaveformBars(
                amplitude = if (isRecording) amplitude else 0.055f,
                modifier = Modifier.fillMaxWidth().height(30.dp),
                barCount = 31,
                barWidth = 2.5.dp,
                maxHeight = 26.dp
            )
        } else {
            val setupLabel = when {
                installedModel != null -> "Activate ${installedModel.name}"
                recommendedModel != null -> "Download ${recommendedModel.name} · ${recommendedModel.downloadSizeMb} MB"
                else -> "Choose a speech model"
            }
            Icon(
                Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = LiquidGlassColors.AccentPrimary.copy(alpha = 0.75f),
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.height(12.dp))
            if (recommendedDownloadState is DownloadState.Downloading) {
                GlassLinearProgress(
                    progress = recommendedDownloadState.progress,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(4.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Downloading · ${(recommendedDownloadState.progress * 100).toInt()}%",
                    style = LiquidGlassTypography.LabelMedium
                )
            }
            if (recommendedDownloadState is DownloadState.Failed) {
                Text(
                    recommendedDownloadState.error,
                    style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentError),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
            }
            GlassButton(
                onClick = onPrimaryAction,
                enabled = recommendedDownloadState !is DownloadState.Downloading,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) {
                Text(setupLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        if (visibleTranscript != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                visibleTranscript,
                style = LiquidGlassTypography.BodyMedium.copy(color = LiquidGlassColors.OnGlassPrimary),
                modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (statsText.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                statsText,
                style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.weight(0.58f, fill = true))
        Column(modifier = Modifier.fillMaxWidth()) {
            SetupStatusRow(
                icon = Icons.Filled.GraphicEq,
                label = "Speech model",
                value = activeModelName ?: installedModel?.name ?: recommendedModel?.name ?: "Choose a model",
                ready = ready,
                onClick = onManageModels
            )
            HorizontalDivider(color = LiquidGlassColors.BorderSecondary, modifier = Modifier.padding(vertical = 8.dp))
            SetupStatusRow(
                icon = Icons.Filled.Keyboard,
                label = "Voice keyboard",
                value = when {
                    imeActive -> "Selected and ready"
                    imeEnabled -> "Enabled · select Bop"
                    else -> "Enable in Android settings"
                },
                ready = imeActive,
                onClick = onSetupKeyboard
            )
        }

        Spacer(Modifier.height(18.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(
                onClick = onKeyboardTest,
                variant = GlassButtonVariant.Secondary,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text("Keyboard test", maxLines = 1)
            }
            GlassButton(
                onClick = onManageModels,
                variant = GlassButtonVariant.Secondary,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Filled.Storage, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text("Models", maxLines = 1)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun VoiceKeyboardTestCard(
    activeModelId: String?,
    imeActive: Boolean,
    hasMicrophonePermission: Boolean,
    microphonePermissionDenied: Boolean,
    onRequestMicrophone: () -> Unit,
    onChooseKeyboard: () -> Unit,
    onManageModels: () -> Unit,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf("") }
    GlassCard(modifier = modifier.fillMaxWidth(), shape = LiquidGlassShapes.Xxl) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Try the voice keyboard", style = LiquidGlassTypography.TitleLarge)
            Text(
                "Tap the field, then tap the microphone on the Bop keyboard. Recognition stays on this device.",
                style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                label = { Text("Test dictation") },
                placeholder = { Text("Your dictated words will appear here") },
                trailingIcon = if (text.isNotEmpty()) {
                    {
                        IconButton(onClick = { text = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear test text")
                        }
                    }
                } else null
            )
            if (text.isNotBlank()) {
                Text(
                    "Your text is here. When you leave this screen, the test text is cleared. In another app, tap a text field and then the keyboard microphone.",
                    style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentSuccess)
                )
            }
            when {
                activeModelId == null -> {
                    Text("Download and activate a speech model before dictating.", style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentSecondary))
                    OutlinedButton(onClick = onManageModels, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Choose a model")
                    }
                }
                !imeActive -> {
                    Text("Select Bop as your keyboard to test dictation here.", style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentSecondary))
                    OutlinedButton(onClick = onChooseKeyboard, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Choose Bop keyboard")
                    }
                }
                !hasMicrophonePermission -> {
                    Text(
                        if (microphonePermissionDenied) "Microphone access is off. Allow it in Bop’s app permissions to dictate."
                        else "Bop needs microphone access to capture speech.",
                        style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
                    )
                    Button(onClick = onRequestMicrophone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (microphonePermissionDenied) "Open app permissions" else "Allow microphone")
                    }
                }
            }
        }
    }
}

@Composable
private fun PreferredLanguagesCard(
    selectedLanguages: Set<String>,
    inferredFromDevice: Boolean,
    onLanguageToggle: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val choices = remember {
        org.bop.dictation.models.ModelCatalog.ALL_MODELS
            .flatMap { it.languages }
            .filterNot { it.contains("99+") }
            .distinct()
            .plus("Other languages")
    }
    GlassCard(modifier = modifier.fillMaxWidth(), shape = LiquidGlassShapes.Xxl) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Languages you dictate in", style = LiquidGlassTypography.TitleMedium)
            Text(
                if (inferredFromDevice && selectedLanguages.isNotEmpty()) "Preselected from your device language. Add or change any languages you dictate in."
                else "Select all that apply. We’ll favor models that support them.",
                style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
            )
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                choices.forEach { language ->
                    val isSelected = language in selectedLanguages
                    FilterChip(
                        selected = isSelected,
                        onClick = { onLanguageToggle(language) },
                        label = { Text(language) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LiquidGlassColors.AccentPrimary.copy(alpha = 0.2f),
                            selectedLabelColor = LiquidGlassColors.AccentPrimary,
                            selectedLeadingIconColor = LiquidGlassColors.AccentPrimary,
                            containerColor = LiquidGlassColors.SurfaceGlassSubtle,
                            labelColor = LiquidGlassColors.OnGlassPrimary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = LiquidGlassColors.GlassBorder,
                            selectedBorderColor = LiquidGlassColors.AccentPrimary.copy(alpha = 0.65f),
                            borderWidth = 1.dp,
                            selectedBorderWidth = 1.dp
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun NoCompatibleModelCard(modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier.fillMaxWidth(), shape = LiquidGlassShapes.Xxl) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("No model fits this device right now", style = LiquidGlassTypography.TitleMedium)
            Text(
                "The available models need more free memory than this device has. You can still review model requirements below.",
                style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
            )
        }
    }
}

// ============================================================================
// GLASS TOP APP BAR
// ============================================================================

@Composable
fun GlassTopAppBar(
    modifier: Modifier = Modifier,
    onRefresh: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(64.dp)
            .padding(horizontal = LiquidGlassSpacing.Lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(androidx.compose.ui.graphics.Color(0xFFFF5545))
                    .border(BorderStroke(0.85.dp, LiquidGlassColors.SpecularBorderBrush), RoundedCornerShape(14.dp))
            ) {
                androidx.compose.material3.Icon(
                    painter = androidx.compose.ui.res.painterResource(org.bop.dictation.R.drawable.ic_bop_mark),
                    contentDescription = null,
                    tint = androidx.compose.ui.graphics.Color(0xFFFFF8EE),
                    modifier = Modifier.size(34.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                androidx.compose.material3.Icon(
                    painter = androidx.compose.ui.res.painterResource(org.bop.dictation.R.drawable.bop_wordmark),
                    contentDescription = "Bop",
                    tint = LiquidGlassColors.OnGlassPrimary,
                    modifier = Modifier.width(76.dp).height(45.dp)
                )
                Text("TYPE WITH YOUR VOICE", style = LiquidGlassTypography.LabelSmall.copy(letterSpacing = 0.08.sp))
            }
        }

        if (onRefresh != null) {
            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(LiquidGlassColors.SurfaceElevated)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh setup and model status", tint = LiquidGlassColors.OnGlassSecondary)
            }
        }
    }
}

@Composable
private fun BopWelcomeCard(activeModelId: String?) {
    GlassCard(
        shape = RoundedCornerShape(26.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (activeModelId == null) "Voice,\nready when you are." else "Your voice.\nEverywhere you type.",
                    style = LiquidGlassTypography.HeadlineLarge.copy(
                        color = LiquidGlassColors.OnGlassPrimary,
                        fontSize = 25.sp,
                        lineHeight = 31.sp
                    )
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (activeModelId == null) "Choose an on-device model to begin." else "Private dictation, processed right here.",
                    style = LiquidGlassTypography.BodyMedium.copy(color = LiquidGlassColors.OnGlassSecondary)
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(LiquidGlassColors.SurfaceElevated)
                        .border(BorderStroke(0.85.dp, LiquidGlassColors.SubtleSpecularBorderBrush), RoundedCornerShape(50))
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(LiquidGlassColors.AccentSecondary))
                    Text("ON-DEVICE BY DESIGN", style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassPrimary))
                }
            }
            Icon(
                Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = LiquidGlassColors.AccentSecondary,
                modifier = Modifier.size(48.dp)
            )
        }
    }
}

// ============================================================================
// DEVICE HARDWARE CARD - Glass version
// ============================================================================

@Composable
fun GlassDeviceHardwareCard(profile: DeviceProfile) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = LiquidGlassShapes.Xxl
    ) {
        Column(modifier = Modifier.padding(LiquidGlassSpacing.Lg)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Md)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(LiquidGlassColors.SurfaceGlass)
                    ) {
                        Icon(
                            Icons.Filled.Memory,
                            contentDescription = null,
                            tint = LiquidGlassColors.AccentPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text("Hardware Engine", style = LiquidGlassTypography.TitleMedium)
                }

                GlassChip(
                    label = profile.deviceTier.name.replace("_", " "),
                    variant = when (profile.deviceTier) {
                        DeviceTier.FLAGSHIP -> GlassChipVariant.Success
                        DeviceTier.MID_RANGE -> GlassChipVariant.Default
                        DeviceTier.LOW_END -> GlassChipVariant.Warning
                    },
                    selected = true,
                    enabled = false
                )
            }

            Spacer(modifier = Modifier.height(LiquidGlassSpacing.Lg))

            // Specs Grid
            Row(
                horizontalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Md),
                modifier = Modifier.fillMaxWidth()
            ) {
                GlassSpecChip(label = "Processor", value = profile.socModel, modifier = Modifier.weight(1f))
                GlassSpecChip(label = "Total RAM", value = "${profile.totalRamMb} MB", modifier = Modifier.weight(1f))
                GlassSpecChip(label = "Free RAM", value = "${profile.availableRamMb} MB", modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun GlassSpecChip(label: String, value: String, modifier: Modifier = Modifier) {
    GlassSurface(
        modifier = modifier.padding(horizontal = LiquidGlassSpacing.Xs, vertical = LiquidGlassSpacing.Sm),
        shape = LiquidGlassShapes.Lg,
        tint = LiquidGlassColors.SurfaceGlassSubtle
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(label, style = LiquidGlassTypography.LabelSmall)
            Spacer(modifier = Modifier.height(LiquidGlassSpacing.Xxs))
            Text(
                value,
                style = LiquidGlassTypography.BodyMedium.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

// ============================================================================
// SERVICE CONTROL CARD - Glass version
// ============================================================================

@Composable
fun GlassServiceControlCard(
    context: Context,
    activeModelId: String?,
    onToggleOverlay: (Boolean) -> Unit
) {
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    val overlayGranted = Settings.canDrawOverlays(context)
    val accessibilityEnabled = DictationAccessibilityService.isRunning
    val floatingActive = FloatingDictationService.isRunning

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = LiquidGlassShapes.Xxl
    ) {
        Column(modifier = Modifier.padding(LiquidGlassSpacing.Lg)) {
            Text("Optional tools", style = LiquidGlassTypography.TitleMedium)
            Text("Enable these only if you use them.", style = LiquidGlassTypography.BodySmall)

            Spacer(modifier = Modifier.height(LiquidGlassSpacing.Md))

            // Floating Window Permission Row
            GlassServiceRow(
                icon = if (overlayGranted) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                iconTint = if (overlayGranted) LiquidGlassColors.AccentSuccess else LiquidGlassColors.AccentError,
                title = "Display over other apps",
                subtitle = if (overlayGranted) "Allowed" else "Needed for the floating mic",
                action = if (!overlayGranted) {
                    @Composable {
                        TextButton(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Grant", style = LiquidGlassTypography.LabelLarge, maxLines = 1)
                        }
                    }
                } else null
            )

            GlassDivider(modifier = Modifier.padding(vertical = LiquidGlassSpacing.Xs))

            // Accessibility Row
            GlassServiceRow(
                icon = if (accessibilityEnabled) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                iconTint = if (accessibilityEnabled) LiquidGlassColors.AccentSuccess else LiquidGlassColors.AccentSecondary,
                title = "Insert text automatically",
                subtitle = if (accessibilityEnabled) "Enabled" else "Adds dictation at the cursor · Accessibility access required",
                action = if (!accessibilityEnabled) {
                    @Composable {
                        TextButton(
                            onClick = { showAccessibilityDisclosure = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Text("Enable", style = LiquidGlassTypography.LabelLarge, maxLines = 1)
                        }
                    }
                } else null
            )

            if (showAccessibilityDisclosure) {
                AlertDialog(
                    onDismissRequest = { showAccessibilityDisclosure = false },
                    title = { Text("Allow text insertion") },
                    text = {
                        Text(
                            "When you dictate, Bop reads the focused text field so it can add your transcript at the cursor. Speech recognition runs on this device, and Bop does not upload field text. You can turn this service off anytime in Android Settings."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showAccessibilityDisclosure = false
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        ) { Text("Continue to Settings") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAccessibilityDisclosure = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            var showAccessibilityHelp by remember { mutableStateOf(false) }
            if (!accessibilityEnabled) {
                TextButton(
                    onClick = { showAccessibilityHelp = !showAccessibilityHelp },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Icon(
                        Icons.Filled.Help,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = LiquidGlassColors.OnGlassSecondary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (showAccessibilityHelp) "Hide setup help" else "Having trouble enabling it?",
                        style = LiquidGlassTypography.LabelMedium.copy(color = LiquidGlassColors.OnGlassSecondary)
                    )
                }
                AnimatedVisibility(visible = showAccessibilityHelp) {
                    Text(
                        "On Android 13+, open Settings → Apps → Bop → ⋮ → Allow restricted settings, then try again.",
                        style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassSecondary),
                        modifier = Modifier.padding(start = LiquidGlassSpacing.Md, bottom = LiquidGlassSpacing.Sm)
                    )
                }
            }

            GlassDivider(modifier = Modifier.padding(vertical = LiquidGlassSpacing.Md))

            // Floating Mic Switch
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text("Floating mic", style = LiquidGlassTypography.LabelLarge)
                    Spacer(modifier = Modifier.height(LiquidGlassSpacing.Xxs))
                    Text(
                        if (activeModelId != null) "Stays visible while you use other apps" else "Choose a speech model first",
                        style = LiquidGlassTypography.LabelSmall
                    )
                }
                GlassSwitch(
                    checked = floatingActive,
                    onCheckedChange = { isChecked ->
                        if (isChecked && !overlayGranted) {
                            Toast.makeText(context, "Please grant 'Appear on top' permission first", Toast.LENGTH_SHORT).show()
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        } else {
                            onToggleOverlay(isChecked)
                        }
                    },
                    enabled = activeModelId != null
                )
            }
        }
    }
}

@Composable
fun GlassServiceRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Md)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.14f))
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = LiquidGlassTypography.BodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = LiquidGlassTypography.BodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (action != null) action()
    }
}

// ============================================================================
// TEST DICTATION CARD - Glass version
// ============================================================================

@Composable
fun GlassTestDictationCard(
    activeModelId: String?,
    isRecording: Boolean,
    transcriptionText: String,
    statsText: String,
    amplitude: Float,
    onStartRecord: () -> Unit,
    onStopRecord: () -> Unit,
    imeActive: Boolean = true
) {
    val ctx = LocalContext.current

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = LiquidGlassShapes.Xxl
    ) {
        Column(modifier = Modifier.padding(LiquidGlassSpacing.Lg)) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Md)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (isRecording) LiquidGlassColors.AccentPrimary.copy(alpha = 0.2f) else LiquidGlassColors.AccentPrimary.copy(alpha = 0.15f))
                    ) {
                        Icon(
                            if (isRecording) Icons.Filled.GraphicEq else Icons.Filled.Mic,
                            contentDescription = null,
                            tint = if (isRecording) LiquidGlassColors.AccentPrimary else LiquidGlassColors.AccentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text("Live Speech Playground", style = LiquidGlassTypography.TitleMedium)
                }

                GlassBadge(
                    text = if (activeModelId != null) "READY" else "NO MODEL",
                    variant = if (activeModelId != null) GlassBadgeVariant.Success else GlassBadgeVariant.Error
                )
            }

            Spacer(modifier = Modifier.height(LiquidGlassSpacing.Lg))

            // Waveform visualization
            if (isRecording) {
                GlassWaveformBars(
                    amplitude = amplitude,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    barCount = 7,
                    maxHeight = 40.dp
                )
                Spacer(modifier = Modifier.height(LiquidGlassSpacing.Lg))
            }

            // Result container
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 90.dp)
                    .border(BorderStroke(1.dp, LiquidGlassColors.GlassBorder.copy(alpha = 0.55f)), LiquidGlassShapes.Xl),
                shape = LiquidGlassShapes.Xl,
                tint = LiquidGlassColors.SurfaceGlassSubtle
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(LiquidGlassSpacing.Lg),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = transcriptionText.ifBlank { "Tap the button below and speak to verify offline recognition..." },
                        style = if (transcriptionText.isBlank())
                            LiquidGlassTypography.BodyLarge.copy(color = LiquidGlassColors.OnGlassTertiary)
                        else
                            LiquidGlassTypography.BodyLarge,
                        lineHeight = 24.sp
                    )
                    if (statsText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(LiquidGlassSpacing.Md))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(statsText, style = LiquidGlassTypography.LabelMedium.copy(color = LiquidGlassColors.AccentPrimary, fontWeight = FontWeight.Medium))
                            GlassButton(
                                onClick = {
                                    val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Bop", transcriptionText))
                                    Toast.makeText(ctx, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                },
                                variant = GlassButtonVariant.Ghost,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy", tint = LiquidGlassColors.OnGlassSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(LiquidGlassSpacing.Lg))

            // Main CTA Button
            GlassButton(
                onClick = { if (isRecording) onStopRecord() else onStartRecord() },
                enabled = activeModelId != null,
                variant = if (isRecording) GlassButtonVariant.Destructive else GlassButtonVariant.Primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = null,
                        tint = if (isRecording) LiquidGlassColors.AccentErrorOn
                            else if (!imeActive) LiquidGlassColors.AccentPrimary
                            else LiquidGlassColors.AccentPrimaryOn,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(LiquidGlassSpacing.Sm))
                    Text(
                        text = when {
                            activeModelId == null -> "Select a Model First"
                            isRecording -> "Stop & Transcribe"
                            else -> "Test Speech Recognition"
                        },
                        style = LiquidGlassTypography.LabelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (isRecording) LiquidGlassColors.AccentErrorOn
                            else if (!imeActive) LiquidGlassColors.AccentPrimary
                            else LiquidGlassColors.AccentPrimaryOn
                    )
                }
            }
        }
    }
}

// ============================================================================
// SECTION HEADER
// ============================================================================

@Composable
fun GlassSectionHeader(
    title: String,
    subtitle: String
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = LiquidGlassSpacing.Sm)) {
        Text(title, style = LiquidGlassTypography.HeadlineSmall)
        Spacer(modifier = Modifier.height(LiquidGlassSpacing.Xxs))
        Text(subtitle, style = LiquidGlassTypography.LabelSmall)
    }
}

@Composable
private fun GroupedSettingsPanel(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            title.uppercase(),
            style = LiquidGlassTypography.LabelSmall.copy(
                color = LiquidGlassColors.OnGlassSecondary,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.08.sp
            ),
            modifier = Modifier.padding(start = 4.dp)
        )
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = LiquidGlassShapes.Xxl
        ) {
            CompositionLocalProvider(LocalGroupedGlassContent provides true) {
                Column(content = content)
            }
        }
    }
}

@Composable
private fun GroupedSettingsDivider() {
    HorizontalDivider(
        color = LiquidGlassColors.BorderSecondary,
        modifier = Modifier.padding(horizontal = 18.dp)
    )
}

// ============================================================================
// MODEL ITEM CARD - Glass version
// ============================================================================

@Composable
private fun ActiveModelSpotlightCard(
    activeModel: ModelMetadata?,
    recommendedModel: ModelMetadata?,
    installedModelIds: Set<String>,
    onManageModels: () -> Unit
) {
    val spotlight = activeModel ?: recommendedModel
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        tint = LiquidGlassColors.SurfaceHighlight,
        elevated = true
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (activeModel != null) "ACTIVE SPEECH MODEL" else "RECOMMENDED FOR THIS DEVICE",
                    style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.AccentPrimary, fontWeight = FontWeight.Bold, letterSpacing = 0.08.sp),
                    modifier = Modifier.weight(1f)
                )
                GlassBadge(
                    if (activeModel != null) "IN USE" else if (spotlight?.id in installedModelIds) "READY TO USE" else "BEST FIT",
                    variant = if (activeModel != null) GlassBadgeVariant.Success else GlassBadgeVariant.Info
                )
            }
            if (spotlight == null) {
                Text("No compatible speech model found for this device yet.", style = LiquidGlassTypography.BodyMedium)
                TextButton(onClick = onManageModels) { Text("Browse models") }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(LiquidGlassColors.AccentPrimary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = LiquidGlassColors.AccentPrimary, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(spotlight.name, style = LiquidGlassTypography.TitleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${spotlight.downloadSizeMb} MB · ~${spotlight.ramUsageMb} MB RAM · ${spotlight.relativeSpeed}",
                            style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    if (activeModel != null) "Speech recognition is loaded and ready to use."
                    else if (spotlight.id in installedModelIds) "Installed locally. Activate it from the model list below."
                    else "A balance of language coverage, speed, and memory selected for this device.",
                    style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
                )
            }
        }
    }
}

@Composable
private fun LanguageFilterBar(
    languages: List<String>,
    selectedLanguages: Set<String>,
    inferredFromDevice: Boolean,
    onClear: () -> Unit,
    onToggle: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (inferredFromDevice) "LANGUAGES · SUGGESTED FROM DEVICE" else "LANGUAGES · TAP TO SELECT",
            style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary, letterSpacing = 0.08.sp)
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val allSelected = selectedLanguages.isEmpty()
            Surface(
                onClick = onClear,
                shape = LiquidGlassShapes.Pill,
                color = if (allSelected) LiquidGlassColors.AccentPrimary.copy(alpha = 0.19f) else LiquidGlassColors.SurfaceGlassSubtle,
                border = BorderStroke(0.8.dp, if (allSelected) LiquidGlassColors.AccentPrimary.copy(alpha = 0.55f) else LiquidGlassColors.GlassBorder)
            ) {
                Text(
                    "All",
                    style = LiquidGlassTypography.LabelMedium.copy(
                        color = if (allSelected) LiquidGlassColors.AccentPrimary else LiquidGlassColors.OnGlassSecondary,
                        fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    maxLines = 1
                )
            }
            languages.forEach { language ->
                val selected = language in selectedLanguages
                Surface(
                    onClick = { onToggle(language) },
                    shape = LiquidGlassShapes.Pill,
                    color = if (selected) LiquidGlassColors.AccentPrimary.copy(alpha = 0.19f) else LiquidGlassColors.SurfaceGlassSubtle,
                    border = BorderStroke(0.8.dp, if (selected) LiquidGlassColors.AccentPrimary.copy(alpha = 0.55f) else LiquidGlassColors.GlassBorder)
                ) {
                    Text(
                        language,
                        style = LiquidGlassTypography.LabelMedium.copy(
                            color = if (selected) LiquidGlassColors.AccentPrimary else LiquidGlassColors.OnGlassSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupedModelSection(
    title: String,
    countLabel: String,
    emptyLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), shape = LiquidGlassShapes.Xxl) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = LiquidGlassTypography.TitleMedium, modifier = Modifier.weight(1f))
                Text(countLabel, style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary))
            }
            HorizontalDivider(color = LiquidGlassColors.BorderSecondary)
            if (emptyLabel != null) {
                Text(emptyLabel, style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary), modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
            } else {
                Column(content = content)
            }
        }
    }
}

@Composable
private fun ModelRowDivider() {
    HorizontalDivider(color = LiquidGlassColors.BorderSecondary.copy(alpha = 0.75f), modifier = Modifier.padding(start = 60.dp, end = 14.dp))
}

@Composable
private fun CompactModelRow(
    recommendation: ModelRecommendation,
    isInstalled: Boolean,
    isActive: Boolean,
    isDecisionModel: Boolean,
    isDecisionActive: Boolean,
    downloadState: DownloadState,
    preferredLanguages: Set<String>,
    languageCoverage: Int,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onDelete: () -> Unit
) {
    val model = recommendation.model
    var expanded by rememberSaveable(model.id) { mutableStateOf(false) }
    val active = if (isDecisionModel) isDecisionActive else isActive
    val latency = model.relativeSpeed.substringAfter("(", "").substringBefore(")").ifBlank { model.relativeSpeed }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(if (active) LiquidGlassColors.AccentSuccess.copy(alpha = 0.14f) else LiquidGlassColors.SurfaceGlassStrong), contentAlignment = Alignment.Center) {
                Icon(
                    if (isDecisionModel) Icons.Filled.AutoAwesome else Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = if (active) LiquidGlassColors.AccentSuccess else LiquidGlassColors.AccentPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(model.name, style = LiquidGlassTypography.LabelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${model.downloadSizeMb} MB · $latency · ~${model.ramUsageMb} MB RAM",
                    style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            when {
                downloadState is DownloadState.Downloading -> Text("${(downloadState.progress * 100).toInt()}%", style = LiquidGlassTypography.LabelMedium.copy(color = LiquidGlassColors.AccentPrimary))
                active -> GlassBadge("IN USE", variant = GlassBadgeVariant.Success)
                isInstalled -> GlassButton(onClick = onActivate, variant = GlassButtonVariant.Secondary, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)) {
                    Text("Use", maxLines = 1)
                }
                else -> GlassButton(onClick = onDownload, variant = GlassButtonVariant.Secondary, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 7.dp)) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${model.downloadSizeMb} MB", maxLines = 1)
                }
            }
            if (isInstalled) {
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove ${model.name}", tint = LiquidGlassColors.OnGlassTertiary, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (downloadState is DownloadState.Failed) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 62.dp, end = 14.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(downloadState.error, style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentError))
                TextButton(onClick = onDownload, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)) {
                    Text("Retry download", color = LiquidGlassColors.AccentPrimary)
                }
            }
        }
        if (downloadState is DownloadState.Downloading) {
            GlassLinearProgress(progress = downloadState.progress, modifier = Modifier.fillMaxWidth().padding(start = 60.dp, end = 14.dp, bottom = 8.dp).height(3.dp))
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 62.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(model.description, style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary))
                Text(
                    when (model.availability) {
                        org.bop.dictation.models.ModelAvailability.EXPERIMENTAL -> "Experimental · runtime compatible; quality, license, and device fit are not validated."
                        org.bop.dictation.models.ModelAvailability.RUNNABLE -> "Runnable · Bop has a compatible inference path; quality and device performance are not validated."
                        org.bop.dictation.models.ModelAvailability.VALIDATED -> "Validated · runtime, device performance, and model quality have been reviewed."
                    },
                    style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary)
                )
                if (model.huggingFaceRepo != null) {
                    Text(
                        "${model.huggingFaceRepo} · revision ${model.revision?.take(8)} · license ${model.license ?: "not specified"}",
                        style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary)
                    )
                }
                if (!isDecisionModel && preferredLanguages.isNotEmpty()) {
                    Text(
                        "Language coverage: $languageCoverage/${preferredLanguages.size} selected",
                        style = LiquidGlassTypography.LabelSmall.copy(color = if (languageCoverage == preferredLanguages.size) LiquidGlassColors.AccentSuccess else LiquidGlassColors.AccentWarning)
                    )
                }
                if (recommendation.reason.isNotBlank()) Text(recommendation.reason, style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HuggingFaceRegistryCard(
    query: String,
    onQueryChange: (String) -> Unit,
    purpose: ModelPurpose,
    onPurposeChange: (ModelPurpose) -> Unit,
    results: List<HuggingFaceModelCandidate>,
    searching: Boolean,
    error: String?,
    supportsGguf: Boolean,
    onSearch: () -> Unit,
    onDownload: (ModelMetadata) -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(modifier = modifier.fillMaxWidth(), shape = LiquidGlassShapes.Xxl) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Try a new model from Hugging Face", style = LiquidGlassTypography.TitleMedium)
            Text(
                "Search sends the model query to Hugging Face. Audio and transcript text stay on-device. Bop can try Sherpa-ONNX Whisper exports for speech, and Qwen 2 or Gemma 3 GGUF models for language tasks. Other model families need a runtime adapter first.",
                style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = purpose == ModelPurpose.SPEECH_RECOGNITION,
                    onClick = { onPurposeChange(ModelPurpose.SPEECH_RECOGNITION) },
                    label = { Text("Speech recognition") }
                )
                FilterChip(
                    selected = purpose == ModelPurpose.VOICE_COMMANDS,
                    onClick = { onPurposeChange(ModelPurpose.VOICE_COMMANDS) },
                    label = { Text("Voice commands") }
                )
                FilterChip(
                    selected = purpose == ModelPurpose.TRANSCRIPT_CLEANUP,
                    onClick = { onPurposeChange(ModelPurpose.TRANSCRIPT_CLEANUP) },
                    label = { Text("Transcript cleanup") }
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Search model name or topic") },
                placeholder = { Text("e.g. gemma 270m gguf") },
                singleLine = true,
                enabled = (purpose == ModelPurpose.SPEECH_RECOGNITION || supportsGguf) && !searching,
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = onSearch, enabled = (purpose == ModelPurpose.SPEECH_RECOGNITION || supportsGguf) && !searching && query.isNotBlank()) {
                if (searching) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (searching) "Searching Hugging Face…" else "Search Hugging Face")
            }
            if (!supportsGguf && purpose != ModelPurpose.SPEECH_RECOGNITION) {
                Text("GGUF experiments require a 64-bit ARM or x86 device.", style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentWarning))
            }
            if (error != null) {
                Text(error, style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentWarning))
            }
            results.forEach { candidate ->
                HorizontalDivider(color = LiquidGlassColors.BorderSecondary)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(candidate.model.name, style = LiquidGlassTypography.LabelLarge.copy(fontWeight = FontWeight.SemiBold))
                    Text(
                        "${candidate.model.downloadSizeMb} MB · license: ${candidate.license} · ${candidate.downloads} downloads",
                        style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.OnGlassTertiary)
                    )
                    Text("Experimental · ${candidate.model.huggingFaceRepo} · ${candidate.model.revision?.take(8)}", style = LiquidGlassTypography.LabelSmall.copy(color = LiquidGlassColors.AccentWarning))
                    OutlinedButton(onClick = { onDownload(candidate.model) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Download experimental model")
                    }
                }
            }
        }
    }
}

@Composable
private fun NoModelsForLanguageCard(languages: Set<String>, onClear: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (languages.isEmpty()) "No compatible speech models are available for this device."
                else "No models are listed for ${languages.joinToString() }.",
                style = LiquidGlassTypography.BodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClear) { Text("Show all") }
        }
    }
}

@Composable
fun GlassModelItemCard(
    recommendation: ModelRecommendation,
    isTopPick: Boolean,
    preferredLanguages: Set<String>,
    languageCoverage: Int,
    isInstalled: Boolean,
    isActive: Boolean,
    downloadState: DownloadState,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onDelete: () -> Unit
) {
    val model = recommendation.model
    val latency = model.relativeSpeed.substringAfter("(", "").substringBefore(")")

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = LiquidGlassShapes.Xxl,
        tint = if (isTopPick) LiquidGlassColors.SurfaceHighlight else LiquidGlassColors.SurfaceCard
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Sm)
                ) {
                    Text(
                        model.name,
                        style = LiquidGlassTypography.TitleLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    when {
                        isActive -> GlassBadge("IN USE", variant = GlassBadgeVariant.Success)
                        isTopPick -> GlassBadge("BEST FIT", variant = GlassBadgeVariant.Success)
                        recommendation.level == RecommendationLevel.RECOMMENDED ->
                            GlassBadge("ALSO RECOMMENDED", variant = GlassBadgeVariant.Info)
                        recommendation.level == RecommendationLevel.SUPPORTED ->
                            GlassBadge("SUPPORTED", variant = GlassBadgeVariant.Info)
                        else -> GlassBadge("MEMORY WARNING", variant = GlassBadgeVariant.Warning)
                    }
                }
                Text(
                    model.description,
                    style = LiquidGlassTypography.BodyMedium.copy(color = LiquidGlassColors.OnGlassSecondary),
                    maxLines = 3,
                    lineHeight = 20.sp,
                    overflow = TextOverflow.Ellipsis
                )
                if (preferredLanguages.isNotEmpty()) {
                    Text(
                        if (languageCoverage == preferredLanguages.size) "Supports all selected languages"
                        else "Supports $languageCoverage of ${preferredLanguages.size} selected languages",
                        style = LiquidGlassTypography.LabelSmall.copy(
                            color = if (languageCoverage == preferredLanguages.size) LiquidGlassColors.AccentSuccess else Color(0xFFFCD34D)
                        )
                    )
                }
            }

            if (recommendation.level == RecommendationLevel.NOT_RECOMMENDED) {
                Text(
                    recommendation.reason.removePrefix("Top recommendation: "),
                    style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.OnGlassSecondary),
                    maxLines = 1,
                    lineHeight = 18.sp,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ModelFact(label = "DOWNLOAD", value = "${model.downloadSizeMb} MB", modifier = Modifier.weight(1f))
                ModelFact(label = "MEMORY", value = "~${model.ramUsageMb} MB", modifier = Modifier.weight(1f))
                ModelFact(label = "SPEED", value = latency.ifBlank { model.relativeSpeed }, modifier = Modifier.weight(1f))
            }

            when (downloadState) {
                is DownloadState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassLinearProgress(
                            progress = downloadState.progress,
                            modifier = Modifier.fillMaxWidth().height(6.dp)
                        )
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Downloading model…", style = LiquidGlassTypography.LabelMedium)
                            Text("${(downloadState.progress * 100).toInt()}%", style = LiquidGlassTypography.LabelMedium.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }
                is DownloadState.Failed -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(downloadState.error, style = LiquidGlassTypography.BodySmall.copy(color = LiquidGlassColors.AccentError))
                        GlassButton(
                            onClick = onDownload,
                            variant = GlassButtonVariant.Primary,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) {
                            Text("Resume or retry download", style = LiquidGlassTypography.LabelLarge)
                        }
                    }
                }
                else -> {
                    when {
                        isActive -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = LiquidGlassColors.AccentSuccess.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, LiquidGlassColors.AccentSuccess.copy(alpha = 0.35f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = LiquidGlassColors.AccentSuccess)
                                    Spacer(Modifier.width(8.dp))
                                    Text("In use for dictation", style = LiquidGlassTypography.LabelLarge.copy(color = LiquidGlassColors.AccentSuccess, fontWeight = FontWeight.Bold))
                                }
                            }
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(LiquidGlassColors.SurfaceGlassSubtle)
                                    .border(BorderStroke(1.dp, LiquidGlassColors.GlassBorder), RoundedCornerShape(14.dp))
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove ${model.name}", tint = LiquidGlassColors.OnGlassSecondary)
                            }
                        }
                        !isInstalled -> GlassButton(
                            onClick = onDownload,
                            variant = GlassButtonVariant.Secondary,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, tint = LiquidGlassColors.AccentPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Download · ${model.downloadSizeMb} MB", style = LiquidGlassTypography.LabelLarge.copy(fontWeight = FontWeight.Bold))
                        }
                        else -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassButton(
                                onClick = onActivate,
                                variant = if (isTopPick) GlassButtonVariant.Primary else GlassButtonVariant.Secondary,
                                modifier = Modifier.weight(1f).heightIn(min = 50.dp)
                            ) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = if (isTopPick) LiquidGlassColors.AccentPrimaryOn else LiquidGlassColors.AccentPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (isTopPick) "Switch to recommended model" else "Use this model",
                                    style = LiquidGlassTypography.LabelLarge.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            IconButton(
                                onClick = onDelete,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(LiquidGlassColors.SurfaceGlassSubtle)
                                    .border(BorderStroke(1.dp, LiquidGlassColors.GlassBorder), RoundedCornerShape(14.dp))
                            ) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove ${model.name}", tint = LiquidGlassColors.OnGlassSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelFact(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = LiquidGlassColors.SurfaceGlassSubtle
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(label, style = LiquidGlassTypography.LabelSmall, maxLines = 1)
            Text(
                value,
                style = LiquidGlassTypography.LabelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ============================================================================
// VOICE IME SETUP CARD - Glass version
// ============================================================================

@Composable
fun GlassVoiceImeSetupCard(context: Context) {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    val enabledImeList = imm.enabledInputMethodList
    val isBopImeEnabled = enabledImeList.any { it.packageName == context.packageName }
    val currentIme = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.DEFAULT_INPUT_METHOD
    )
    val isBopImeActive = currentIme?.startsWith(context.packageName) == true

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = LiquidGlassShapes.Xxl
    ) {
        Column(modifier = Modifier.padding(LiquidGlassSpacing.Lg)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Md)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(LiquidGlassColors.AccentCyan.copy(alpha = 0.15f))
                    ) {
                        Icon(Icons.Filled.Security, contentDescription = null, tint = LiquidGlassColors.AccentCyan, modifier = Modifier.size(18.dp))
                    }
                    Text("Voice Keyboard", style = LiquidGlassTypography.TitleMedium)
                }

                GlassBadge(text = "ON-DEVICE", variant = GlassBadgeVariant.Success)
            }

            Spacer(modifier = Modifier.height(LiquidGlassSpacing.Md))

            Text(
                "Dictate directly into text fields. Speech recognition runs on your device, including in apps that limit accessibility access.",
                style = LiquidGlassTypography.BodySmall,
                lineHeight = 18.sp
            )

            Spacer(modifier = Modifier.height(LiquidGlassSpacing.Lg))

            Row(
                horizontalArrangement = Arrangement.spacedBy(LiquidGlassSpacing.Md),
                modifier = Modifier.fillMaxWidth()
            ) {
                GlassButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                        context.startActivity(intent)
                    },
                    variant = if (isBopImeEnabled) GlassButtonVariant.Secondary else GlassButtonVariant.Info,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (isBopImeEnabled) "1. Enabled ✓" else "1. Enable Keyboard",
                        style = LiquidGlassTypography.LabelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }

                GlassButton(
                    onClick = {
                        imm.showInputMethodPicker()
                    },
                    variant = if (isBopImeActive) GlassButtonVariant.Success else GlassButtonVariant.Outline,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (isBopImeActive) "2. Active ✓" else "2. Select Keyboard",
                        style = LiquidGlassTypography.LabelMedium.copy(fontWeight = FontWeight.Medium)
                    )
                }
            }
        }
    }
}
