package org.bop.dictation.storage

import android.content.Context
import org.bop.dictation.models.ModelMetadata
import java.io.File

class ModelStorageManager(private val context: Context) {

    private val rootModelsDir: File
        get() = File(context.filesDir, "models").apply {
            if (!exists()) mkdirs()
        }

    fun getModelDir(modelId: String): File {
        return File(rootModelsDir, modelId).apply {
            if (!exists()) mkdirs()
        }
    }

    fun isModelInstalled(model: ModelMetadata): Boolean {
        val modelDir = File(rootModelsDir, model.id)
        if (!modelDir.exists() || !modelDir.isDirectory) return false

        // Verify every expected file exists and has non-zero size
        return model.files.all { fileInfo ->
            val file = File(modelDir, fileInfo.filename)
            file.exists() && file.length() > 0
        }
    }

    fun deleteModel(modelId: String): Boolean {
        val modelDir = File(rootModelsDir, modelId)
        return if (modelDir.exists()) {
            modelDir.deleteRecursively()
        } else {
            true
        }
    }

    fun getInstalledModelsSizeMb(): Long {
        var totalBytes = 0L
        rootModelsDir.walkTopDown().forEach { file ->
            if (file.isFile) totalBytes += file.length()
        }
        return totalBytes / (1024 * 1024)
    }
}
