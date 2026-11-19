package org.bop.dictation.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import org.bop.dictation.BopApplication
import org.bop.dictation.models.ModelCatalog
import org.bop.dictation.models.ModelMetadata
import org.bop.dictation.models.ModelRecommendation
import org.bop.dictation.models.HuggingFaceModelRepository
import org.bop.dictation.models.HuggingFaceModelCandidate
import org.bop.dictation.models.ModelPurpose
import org.bop.dictation.profiler.DeviceProfile
import org.bop.dictation.storage.DownloadState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class DashboardUiState(
    val deviceProfile: DeviceProfile,
    val recommendations: List<ModelRecommendation> = emptyList(),
    val decisionRecommendations: List<ModelRecommendation> = emptyList(),
    val cleanupRecommendations: List<ModelRecommendation> = emptyList(),
    val experimentalModels: List<ModelMetadata> = emptyList(),
    val huggingFaceResults: List<HuggingFaceModelCandidate> = emptyList(),
    val isSearchingHuggingFace: Boolean = false,
    val huggingFaceError: String? = null,
    val installedModelIds: Set<String> = emptySet(),
    val activeModelId: String? = null,
    val activeDecisionModelId: String? = null,
    val isDecisionModelActive: Boolean = false,
    val isCleanupModelActive: Boolean = false,
    val supportsGgufModels: Boolean = false,
    val downloadStates: Map<String, DownloadState> = emptyMap(),
    val isOverlayServiceRunning: Boolean = false,
    val testTranscriptionText: String = "",
    val testInferenceStats: String = "",
    val isTestingRecording: Boolean = false,
    val audioAmplitude: Float = 0f,
    val preferredLanguages: Set<String> = emptySet(),
    val preferredLanguagesInferred: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BopApplication
    private val huggingFaceRepository = HuggingFaceModelRepository()
    private val languagePreferences = application.getSharedPreferences("model_preferences", Application.MODE_PRIVATE)
    private val languageOptions = ModelCatalog.ALL_MODELS
        .flatMap { it.languages }
        .filterNot { it.contains("99+") }
        .toSet()
    private fun loadPreferredLanguages(): Set<String> {
        if (languagePreferences.contains("preferred_languages")) {
            return languagePreferences.getStringSet("preferred_languages", emptySet())?.toSet().orEmpty()
        }
        val deviceLanguage = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH)
        return setOf(if (deviceLanguage in languageOptions) deviceLanguage else "Other languages")
    }

    private val _uiState = MutableStateFlow(
        DashboardUiState(
            deviceProfile = app.profiler.profile(),
            preferredLanguages = loadPreferredLanguages(),
            preferredLanguagesInferred = !languagePreferences.contains("preferred_languages")
        )
    )
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        refreshState()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { app.awaitInitialDecisionLoad() }
            withContext(Dispatchers.Main) { refreshState() }
        }
        viewModelScope.launch {
            app.audioRecorder.amplitudeFlow.collect { amplitude ->
                _uiState.value = _uiState.value.copy(audioAmplitude = amplitude)
            }
        }
    }

    fun refreshState() {
        val profile = app.profiler.profile()
        val recs = app.advisor.recommendAll(profile)
        val decisionRecs = app.advisor.recommendDecisionModels(profile)
        val cleanupRecs = app.advisor.recommendCleanupModels(profile)
        val experimentalModels = app.experimentalModelStore.all()
        val installed = (ModelCatalog.ALL_DOWNLOADABLE_MODELS + experimentalModels).filter {
            app.storageManager.isModelInstalled(it)
        }.map { it.id }.toSet()

        val speechPreferences = getApplication<Application>()
            .getSharedPreferences("speech_model_preferences", Application.MODE_PRIVATE)
        val active = app.speechEngine.getLoadedModelId()
            ?: speechPreferences.getString("active_model_id", null)
        val isDecisionActive = app.decisionEngine.isModelLoaded
        val activeDecisionId = getApplication<Application>()
            .getSharedPreferences("decision_model_preferences", Application.MODE_PRIVATE)
            .getString("active_model_id", null)
        val isCleanupActive = org.bop.dictation.engine.TranscriptCleanupEngine.isModelLoaded

        _uiState.value = _uiState.value.copy(
            deviceProfile = profile,
            recommendations = recs,
            decisionRecommendations = decisionRecs,
            cleanupRecommendations = cleanupRecs,
            experimentalModels = experimentalModels,
            installedModelIds = installed,
            activeModelId = active,
            activeDecisionModelId = activeDecisionId,
            isDecisionModelActive = isDecisionActive,
            isCleanupModelActive = isCleanupActive,
            supportsGgufModels = app.ggufRuntime.isSupported
        )
    }

    fun searchHuggingFaceModels(query: String, purpose: ModelPurpose) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            _uiState.value = _uiState.value.copy(huggingFaceResults = emptyList(), huggingFaceError = null)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSearchingHuggingFace = true, huggingFaceError = null)
            runCatching { huggingFaceRepository.search(cleanQuery, purpose) }
                .onSuccess { results ->
                    _uiState.value = _uiState.value.copy(
                        huggingFaceResults = results,
                        huggingFaceError = if (results.isEmpty()) {
                            if (purpose == ModelPurpose.SPEECH_RECOGNITION) {
                                "No public Sherpa-ONNX Whisper model with a compatible encoder, decoder, and tokens set was found."
                            } else {
                                "No public GGUF models matched Bop's supported Qwen 2 or Gemma 3 adapters."
                            }
                        } else null,
                        isSearchingHuggingFace = false
                    )
                }
                .onFailure { error ->
                    _uiState.value = _uiState.value.copy(
                        huggingFaceResults = emptyList(),
                        huggingFaceError = error.message ?: "Couldn't search Hugging Face.",
                        isSearchingHuggingFace = false
                    )
                }
        }
    }

    fun downloadHuggingFaceModel(candidate: HuggingFaceModelCandidate, wifiOnly: Boolean = false) {
        app.experimentalModelStore.save(candidate.model)
        _uiState.value = _uiState.value.copy(experimentalModels = app.experimentalModelStore.all())
        downloadModel(candidate.model, wifiOnly)
    }

    fun setPreferredLanguages(languages: Set<String>) {
        val normalized = languages.toSet()
        languagePreferences.edit().putStringSet("preferred_languages", normalized).apply()
        _uiState.value = _uiState.value.copy(preferredLanguages = normalized, preferredLanguagesInferred = false)
    }

    fun clearTestResults() {
        _uiState.value = _uiState.value.copy(testTranscriptionText = "", testInferenceStats = "")
    }

    fun bestFit(recommendations: List<ModelRecommendation>, preferredLanguages: Set<String>) =
        app.advisor.bestFit(recommendations, preferredLanguages)

    fun languageCoverage(model: ModelMetadata, preferredLanguages: Set<String>) =
        app.advisor.languageCoverage(model, preferredLanguages)

    fun supportsAllLanguages(model: ModelMetadata, preferredLanguages: Set<String>) =
        app.advisor.supportsAllLanguages(model, preferredLanguages)

    fun downloadModel(model: ModelMetadata, wifiOnly: Boolean = false) {
        val requiresGguf = model.architecture == org.bop.dictation.models.ModelArchitecture.LIGHTWEIGHT_SLM ||
            model.architecture == org.bop.dictation.models.ModelArchitecture.CLEANUP_SLM
        if (requiresGguf && !app.ggufRuntime.isSupported) {
            val failedDownloads = _uiState.value.downloadStates.toMutableMap()
            failedDownloads[model.id] = DownloadState.Failed("GGUF inference requires a 64-bit ARM or x86 device.")
            _uiState.value = _uiState.value.copy(downloadStates = failedDownloads)
            return
        }
        if (model.availability == org.bop.dictation.models.ModelAvailability.EXPERIMENTAL) {
            app.experimentalModelStore.save(model)
        }
        viewModelScope.launch {
            app.downloader.downloadModel(model, wifiOnly).collect { state ->
                val currentDownloads = _uiState.value.downloadStates.toMutableMap()
                currentDownloads[model.id] = state
                _uiState.value = _uiState.value.copy(downloadStates = currentDownloads)

                if (state is DownloadState.Completed) {
                    if (model.purpose == org.bop.dictation.models.ModelPurpose.VOICE_COMMANDS) {
                        val modelDir = app.storageManager.getModelDir(model.id)
                        val loaded = withContext(Dispatchers.IO) {
                            app.decisionEngine.loadModel(model, modelDir)
                        }
                        if (!loaded) {
                            val failedDownloads = _uiState.value.downloadStates.toMutableMap()
                            failedDownloads[model.id] = DownloadState.Failed(
                                "The files downloaded, but the decision model could not be initialized. Voice commands will keep using the fallback."
                            )
                            _uiState.value = _uiState.value.copy(downloadStates = failedDownloads)
                        }
                        if (loaded) getApplication<Application>()
                            .getSharedPreferences("decision_model_preferences", Application.MODE_PRIVATE)
                            .edit().putString("active_model_id", model.id).apply()
                    }
                    if (model.purpose == org.bop.dictation.models.ModelPurpose.TRANSCRIPT_CLEANUP) {
                        val loaded = withContext(Dispatchers.IO) {
                            org.bop.dictation.engine.TranscriptCleanupEngine.loadModel(
                                model,
                                app.storageManager.getModelDir(model.id),
                                app.ggufRuntime
                            )
                        }
                        if (!loaded) {
                            val failedDownloads = _uiState.value.downloadStates.toMutableMap()
                            failedDownloads[model.id] = DownloadState.Failed(
                                "The files downloaded, but the cleanup model could not be initialized on this device."
                            )
                            _uiState.value = _uiState.value.copy(downloadStates = failedDownloads)
                        } else {
                            getApplication<Application>()
                                .getSharedPreferences("cleanup_model_preferences", Application.MODE_PRIVATE)
                                .edit().putString("active_model_id", model.id).apply()
                        }
                    }
                    refreshState()
                    // Auto-activate speech model if no model is loaded yet
                    if (model.purpose == org.bop.dictation.models.ModelPurpose.SPEECH_RECOGNITION && _uiState.value.activeModelId == null) {
                        activateModel(model)
                    }
                }
            }
        }
    }

    fun activateModel(model: ModelMetadata) {
        viewModelScope.launch {
            val previousId = _uiState.value.activeModelId
            val wasLoaded = app.speechEngine.isModelLoaded
            try {
                _uiState.value = _uiState.value.copy(
                    testTranscriptionText = "Activating ${model.name} into memory..."
                )
                val modelDir = app.storageManager.getModelDir(model.id)
                app.speechEngine.loadModel(model, modelDir)
                getApplication<Application>()
                    .getSharedPreferences("speech_model_preferences", Application.MODE_PRIVATE)
                    .edit().putString("active_model_id", model.id).apply()
                _uiState.value = _uiState.value.copy(
                    activeModelId = model.id,
                    testTranscriptionText = "",
                    testInferenceStats = ""
                )
            } catch (t: Throwable) {
                // Restore the previously loaded model so selection doesn't silently revert.
                if (wasLoaded && previousId != null && previousId != model.id) {
                    val previousModel = (ModelCatalog.ALL_MODELS + app.experimentalModelStore.all())
                        .firstOrNull { it.id == previousId }
                    if (previousModel != null) {
                        runCatching {
                            val prevDir = app.storageManager.getModelDir(previousModel.id)
                            app.speechEngine.loadModel(previousModel, prevDir)
                            getApplication<Application>()
                                .getSharedPreferences("speech_model_preferences", Application.MODE_PRIVATE)
                                .edit().putString("active_model_id", previousModel.id).apply()
                            _uiState.value = _uiState.value.copy(
                                activeModelId = previousModel.id,
                                testTranscriptionText = "Couldn't activate ${model.name}: ${t.message ?: "unknown error"}. Restored ${previousModel.name}."
                            )
                            return@launch
                        }
                    }
                }
                _uiState.value = _uiState.value.copy(
                    activeModelId = app.speechEngine.getLoadedModelId() ?: _uiState.value.activeModelId,
                    testTranscriptionText = "Failed to activate ${model.name}: ${t.message ?: "unknown error"}"
                )
            }
        }
    }

    fun activateDecisionModel(model: ModelMetadata) {
        viewModelScope.launch(Dispatchers.IO) {
            val modelDir = app.storageManager.getModelDir(model.id)
            val success = runCatching { app.decisionEngine.loadModel(model, modelDir) }.getOrDefault(false)
            if (success) getApplication<Application>()
                .getSharedPreferences("decision_model_preferences", Application.MODE_PRIVATE)
                .edit().putString("active_model_id", model.id).apply()
            refreshState()
            if (!success) {
                _uiState.value = _uiState.value.copy(
                    testTranscriptionText = "Could not load ${model.name}. Check that its files are installed."
                )
            }
        }
    }

    fun activateCleanupModel(model: ModelMetadata) {
        viewModelScope.launch(Dispatchers.IO) {
            val success = runCatching {
                org.bop.dictation.engine.TranscriptCleanupEngine.loadModel(
                    model,
                    app.storageManager.getModelDir(model.id),
                    app.ggufRuntime
                )
            }.getOrDefault(false)
            if (success) getApplication<Application>()
                .getSharedPreferences("cleanup_model_preferences", Application.MODE_PRIVATE)
                .edit().putString("active_model_id", model.id).apply()
            refreshState()
            if (!success) _uiState.value = _uiState.value.copy(
                testTranscriptionText = "Could not load ${model.name}. Check that the GGUF model is installed and supported."
            )
        }
    }

    fun deleteModel(model: ModelMetadata) {
        val appContext = getApplication<Application>()
        if (model.purpose == org.bop.dictation.models.ModelPurpose.VOICE_COMMANDS) {
            val prefs = appContext.getSharedPreferences("decision_model_preferences", Application.MODE_PRIVATE)
            if (prefs.getString("active_model_id", null) == model.id) {
                app.decisionEngine.unloadModel()
                prefs.edit().remove("active_model_id").apply()
            }
        } else if (model.purpose == org.bop.dictation.models.ModelPurpose.TRANSCRIPT_CLEANUP) {
            val prefs = appContext.getSharedPreferences("cleanup_model_preferences", Application.MODE_PRIVATE)
            if (prefs.getString("active_model_id", null) == model.id) {
                org.bop.dictation.engine.TranscriptCleanupEngine.unloadModel()
                prefs.edit().remove("active_model_id").apply()
            }
        } else {
            if (_uiState.value.activeModelId == model.id) app.speechEngine.unloadModel()
            val prefs = appContext.getSharedPreferences("speech_model_preferences", Application.MODE_PRIVATE)
            if (prefs.getString("active_model_id", null) == model.id) {
                prefs.edit().remove("active_model_id").apply()
            }
        }
        app.storageManager.deleteModel(model.id)
        app.experimentalModelStore.remove(model.id)
        refreshState()
    }

    fun replaceActiveModelAndDelete(current: ModelMetadata, replacement: ModelMetadata) {
        viewModelScope.launch {
            val replacementDir = app.storageManager.getModelDir(replacement.id)
            val currentDir = app.storageManager.getModelDir(current.id)
            val loaded = runCatching { app.speechEngine.loadModel(replacement, replacementDir) }.getOrDefault(false)
            if (loaded) {
                getApplication<Application>()
                    .getSharedPreferences("speech_model_preferences", Application.MODE_PRIVATE)
                    .edit().putString("active_model_id", replacement.id).apply()
                app.storageManager.deleteModel(current.id)
                refreshState()
            } else {
                // Loading a model unloads the previous recognizer first; restore it if the switch fails.
                val restored = runCatching { app.speechEngine.loadModel(current, currentDir) }.getOrDefault(false)
                if (restored) {
                    getApplication<Application>()
                        .getSharedPreferences("speech_model_preferences", Application.MODE_PRIVATE)
                        .edit().putString("active_model_id", current.id).apply()
                }
                refreshState()
                _uiState.value = _uiState.value.copy(
                    testTranscriptionText = "Could not switch models. ${current.name} was kept in place."
                )
            }
        }
    }

    fun startTestRecording() {
        if (!app.speechEngine.isModelLoaded) {
            _uiState.value = _uiState.value.copy(
                testTranscriptionText = "Please download and activate a model first!"
            )
            return
        }

        _uiState.value = _uiState.value.copy(
            isTestingRecording = true,
            testTranscriptionText = "Listening...",
            testInferenceStats = ""
        )
        try {
            app.audioRecorder.startRecording()
        } catch (t: Throwable) {
            _uiState.value = _uiState.value.copy(
                isTestingRecording = false,
                testTranscriptionText = "Could not start microphone: ${t.message}"
            )
        }
    }

    fun stopTestRecording() {
        _uiState.value = _uiState.value.copy(
            isTestingRecording = false,
            testTranscriptionText = "Transcribing on-device..."
        )

        viewModelScope.launch {
            val samples = app.audioRecorder.stopRecording()
            if (samples.isEmpty()) {
                _uiState.value = _uiState.value.copy(testTranscriptionText = "No audio captured.")
                return@launch
            }

            try {
                val result = app.speechEngine.transcribe(samples)
                _uiState.value = _uiState.value.copy(
                    testTranscriptionText = result.text.ifBlank { "(No words recognized)" },
                    testInferenceStats = "Latency: ${result.inferenceTimeMs}ms | Audio: ${String.format("%.1f", result.durationSeconds)}s"
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    testTranscriptionText = "Transcription error: ${e.message}"
                )
            }
        }
    }
}
