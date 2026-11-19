package org.bop.dictation.engine

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import org.nehuatl.llamacpp.LlamaAndroid
import org.bop.dictation.models.GgufPromptFamily
import org.bop.dictation.models.ModelMetadata
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** Serial, memory-bounded GGUF inference shared by CDM and transcript cleanup. */
class GgufInferenceRuntime(private val resolver: ContentResolver) {
    private val mutex = Mutex()
    private var llama: LlamaAndroid? = null
    private var contextId: Int? = null
    private var loadedPath: String? = null
    private var activeOutput: StringBuilder? = null

    val isSupported: Boolean
        get() = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }

    suspend fun generate(
        model: ModelMetadata,
        modelFile: File,
        userPrompt: String,
        systemPrompt: String,
        maxTokens: Int,
        grammar: String = ""
    ): String = mutex.withLock {
        require(isSupported) { "GGUF inference requires a 64-bit ARM or x86 device." }
        require(model.ggufPromptFamily != null) { "This GGUF architecture has no supported prompt adapter yet." }
        withContext(Dispatchers.IO) {
            ensureLoaded(modelFile)
            val id = checkNotNull(contextId)
            val output = StringBuilder()
            activeOutput = output
            try {
                val prompt = formatPrompt(model.ggufPromptFamily, systemPrompt, userPrompt)
                llama!!.launchCompletion(
                    id,
                    mapOf(
                        "prompt" to prompt,
                        "grammar" to grammar,
                        "n_predict" to maxTokens,
                        "temperature" to 0.0,
                        "top_k" to 1,
                        "top_p" to 1.0,
                        "min_p" to 0.0,
                        "seed" to 42
                    )
                )
                output.toString().trim()
            } finally {
                activeOutput = null
            }
        }
    }

    suspend fun unload() = mutex.withLock {
        releaseLoaded()
    }

    fun requestUnload() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { unload() }
    }

    private fun ensureLoaded(file: File) {
        require(file.isFile && file.length() > 0L) { "GGUF model file is missing or empty." }
        val uri = Uri.fromFile(file)
        val runtime = llama ?: LlamaAndroid(resolver).also {
            it.setContextLimit(1)
            llama = it
        }
        if (loadedPath == file.absolutePath && contextId != null) return
        releaseLoaded()
        val params = mapOf<String, Any>(
            "model" to uri.toString(),
            "model_fd" to (resolver.openFileDescriptor(uri, "r")?.detachFd()
                ?: error("Could not open the model file.")),
            "use_mmap" to true,
            "use_mlock" to false,
            "n_ctx" to 2048,
            "n_batch" to 256,
            "n_threads" to Runtime.getRuntime().availableProcessors().coerceIn(2, 6),
            "n_gpu_layers" to 0,
            "embedding" to false,
            "vocab_only" to false,
            "lora" to "",
            "lora_scaled" to 1.0,
            "rope_freq_base" to 0.0,
            "rope_freq_scale" to 0.0
        )
        val result = runtime.startEngine(params) { token -> activeOutput?.append(token) }
            ?: error("The GGUF model could not be loaded by llama.cpp.")
        contextId = (result["contextId"] as? Number)?.toInt()
            ?: error("The GGUF runtime did not return a context.")
        loadedPath = file.absolutePath
    }

    private fun releaseLoaded() {
        val oldId = contextId
        contextId = null
        loadedPath = null
        if (oldId != null) runCatching { llama?.releaseContext(oldId) }
    }

    private fun formatPrompt(family: GgufPromptFamily, system: String, user: String): String = when (family) {
        GgufPromptFamily.QWEN2 -> "<|im_start|>system\n$system<|im_end|>\n<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
        GgufPromptFamily.GEMMA3 -> "<bos><start_of_turn>user\n$system\n\n$user<end_of_turn>\n<start_of_turn>model\n"
    }
}
