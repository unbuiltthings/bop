package org.bop.dictation

import android.app.Application
import org.bop.dictation.engine.AudioRecorder
import org.bop.dictation.engine.DecisionEngine
import org.bop.dictation.engine.LocalDecisionEngine
import org.bop.dictation.engine.SpeechEngine
import org.bop.dictation.engine.GgufInferenceRuntime
import org.bop.dictation.models.ModelAdvisor
import org.bop.dictation.models.ModelCatalog
import org.bop.dictation.models.ExperimentalModelStore
import org.bop.dictation.profiler.HardwareProfiler
import org.bop.dictation.storage.ModelDownloader
import org.bop.dictation.storage.ModelStorageManager
import org.bop.dictation.storage.EncryptedRecordingStore
import org.bop.dictation.storage.VocabularyRepository
import org.bop.dictation.storage.ManglishPreferences
import org.bop.dictation.storage.QuickPhrasesPreferences
import org.bop.dictation.storage.SmartReplyPreferences
import org.bop.dictation.storage.SmartVoiceCommandPreferences
import org.bop.dictation.ui.design.AppAppearanceSettings
import org.bop.dictation.update.UpdateManager
import org.bop.dictation.update.UpdateScheduler
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

class BopApplication : Application() {
    private val decisionLoadExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Bop-Decision-Model-Load").apply { isDaemon = true }
    }
    @Volatile private var decisionLoadFuture: Future<*>? = null

    lateinit var storageManager: ModelStorageManager
        private set
    lateinit var downloader: ModelDownloader
        private set
    lateinit var experimentalModelStore: ExperimentalModelStore
        private set
    lateinit var profiler: HardwareProfiler
        private set
    lateinit var advisor: ModelAdvisor
        private set
    lateinit var speechEngine: SpeechEngine
        private set
    lateinit var audioRecorder: AudioRecorder
        private set
    lateinit var recordingStore: EncryptedRecordingStore
        private set
    lateinit var vocabularyRepository: VocabularyRepository
        private set
    lateinit var quickPhrasesPreferences: QuickPhrasesPreferences
        private set
    lateinit var manglishPreferences: ManglishPreferences
        private set
    lateinit var smartReplyPreferences: SmartReplyPreferences
        private set
    lateinit var smartVoiceCommandPreferences: SmartVoiceCommandPreferences
        private set
    lateinit var decisionEngine: DecisionEngine
        private set
    lateinit var ggufRuntime: GgufInferenceRuntime
        private set
    lateinit var updateManager: UpdateManager
        private set

    @Volatile
    var pendingVoiceFinish: Boolean = false
    @Volatile
    var pendingVoiceTranscript: String? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppAppearanceSettings.initialize(this)

        // Preload native libraries safely
        try {
            System.loadLibrary("onnxruntime")
            System.loadLibrary("sherpa-onnx-c-api")
            System.loadLibrary("sherpa-onnx-cxx-api")
            System.loadLibrary("sherpa-onnx-jni")
        } catch (t: Throwable) {
            android.util.Log.e("Bop", "Error preloading native libraries: ${t.message}", t)
        }

        storageManager = ModelStorageManager(this)
        experimentalModelStore = ExperimentalModelStore(this)
        downloader = ModelDownloader(this, storageManager)
        ggufRuntime = GgufInferenceRuntime(contentResolver)
        profiler = HardwareProfiler(this)
        advisor = ModelAdvisor()
        speechEngine = SpeechEngine()
        audioRecorder = AudioRecorder()
        recordingStore = EncryptedRecordingStore(this)
        vocabularyRepository = VocabularyRepository(this)
        quickPhrasesPreferences = QuickPhrasesPreferences(this)
        manglishPreferences = ManglishPreferences(this)
        smartReplyPreferences = SmartReplyPreferences(this)
        smartVoiceCommandPreferences = SmartVoiceCommandPreferences(this)
        val decisionPreferences = getSharedPreferences("decision_model_preferences", MODE_PRIVATE)
        val initialDecisionId = decisionPreferences.getString("active_model_id", null) ?: ModelCatalog.LAYA_INT4.id
        val initialDecisionModel = ModelCatalog.findById(initialDecisionId)
            ?: experimentalModelStore.findById(initialDecisionId)
            ?: ModelCatalog.LAYA_INT4
        decisionEngine = LocalDecisionEngine(
            modelDirProvider = { storageManager.getModelDir(initialDecisionModel.id) },
            ggufRuntime = ggufRuntime
        )
        // Native model loading can take seconds and must never block Application.onCreate.
        decisionLoadFuture = decisionLoadExecutor.submit {
            val modelDir = storageManager.getModelDir(initialDecisionModel.id)
            if (storageManager.isModelInstalled(initialDecisionModel)) {
                decisionEngine.loadModel(initialDecisionModel, modelDir)
            } else {
                val legacyDir = storageManager.getModelDir(ModelCatalog.LAYA_INT4.id)
                if (storageManager.isModelInstalled(ModelCatalog.LAYA_INT4)) decisionEngine.loadModel(ModelCatalog.LAYA_INT4, legacyDir)
            }
            val cleanupId = getSharedPreferences("cleanup_model_preferences", MODE_PRIVATE)
                .getString("active_model_id", null)
            val cleanupModel = ModelCatalog.findById(cleanupId ?: "")
                ?: experimentalModelStore.findById(cleanupId ?: "")
            if (cleanupModel != null && storageManager.isModelInstalled(cleanupModel)) {
                org.bop.dictation.engine.TranscriptCleanupEngine.loadModel(
                    cleanupModel,
                    storageManager.getModelDir(cleanupModel.id),
                    ggufRuntime
                )
            }
        }

        updateManager = UpdateManager(this)
        if (updateManager.autoCheckEnabled && updateManager.isConfigured) {
            UpdateScheduler.ensurePeriodic(this)
            if (updateManager.shouldCheckOnLaunch()) {
                UpdateScheduler.checkSoon(this)
            }
        }
    }

    fun awaitInitialDecisionLoad() {
        decisionLoadFuture?.get()
    }

    companion object {
        lateinit var instance: BopApplication
            private set
    }
}
