package org.bop.dictation.models

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persists user-selected Hugging Face experiments so installed files remain identifiable. */
class ExperimentalModelStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("experimental_models", Context.MODE_PRIVATE)

    @Synchronized
    fun all(): List<ModelMetadata> = runCatching {
        val array = JSONArray(preferences.getString(KEY, "[]"))
        List(array.length()) { index -> decode(array.getJSONObject(index)) }
    }.getOrDefault(emptyList())

    fun findById(id: String): ModelMetadata? = all().firstOrNull { it.id == id }

    @Synchronized
    fun save(model: ModelMetadata) {
        val models = (all().filterNot { it.id == model.id } + model)
        val array = JSONArray()
        models.forEach { array.put(encode(it)) }
        preferences.edit().putString(KEY, array.toString()).apply()
    }

    @Synchronized
    fun remove(id: String) {
        val array = JSONArray()
        all().filterNot { it.id == id }.forEach { array.put(encode(it)) }
        preferences.edit().putString(KEY, array.toString()).apply()
    }

    private fun encode(model: ModelMetadata) = JSONObject().apply {
        put("id", model.id); put("name", model.name); put("architecture", model.architecture.name)
        put("version", model.version); put("languages", JSONArray(model.languages))
        put("minRamMb", model.minRamMb); put("recommendedRamMb", model.recommendedRamMb)
        put("downloadSizeMb", model.downloadSizeMb); put("ramUsageMb", model.ramUsageMb)
        put("relativeSpeed", model.relativeSpeed); put("description", model.description)
        put("purpose", model.purpose.name); put("availability", model.availability.name)
        put("promptFamily", model.ggufPromptFamily?.name ?: JSONObject.NULL)
        put("repo", model.huggingFaceRepo ?: JSONObject.NULL); put("revision", model.revision ?: JSONObject.NULL)
        put("license", model.license ?: JSONObject.NULL)
        put("files", JSONArray().apply { model.files.forEach { file ->
            put(JSONObject().apply {
                put("filename", file.filename); put("downloadUrl", file.downloadUrl); put("sizeBytes", file.sizeBytes)
                put("sha256", file.sha256 ?: JSONObject.NULL)
            })
        } })
    }

    private fun decode(json: JSONObject) = ModelMetadata(
        id = json.getString("id"), name = json.getString("name"),
        architecture = ModelArchitecture.valueOf(json.getString("architecture")),
        version = json.getString("version"),
        languages = json.getJSONArray("languages").let { a -> List(a.length()) { a.getString(it) } },
        minRamMb = json.getLong("minRamMb"), recommendedRamMb = json.getLong("recommendedRamMb"),
        downloadSizeMb = json.getInt("downloadSizeMb"), ramUsageMb = json.getInt("ramUsageMb"),
        relativeSpeed = json.getString("relativeSpeed"), description = json.getString("description"),
        files = json.getJSONArray("files").let { a -> List(a.length()) { i ->
            val f = a.getJSONObject(i)
            ModelFileInfo(f.getString("filename"), f.getString("downloadUrl"), f.getLong("sizeBytes"), f.optString("sha256").takeIf(String::isNotBlank)
                ?.takeUnless { it == "null" })
        } },
        purpose = ModelPurpose.valueOf(json.getString("purpose")),
        availability = ModelAvailability.valueOf(json.getString("availability")),
        ggufPromptFamily = json.optString("promptFamily").takeIf(String::isNotBlank)?.let(GgufPromptFamily::valueOf),
        huggingFaceRepo = json.optString("repo").takeIf(String::isNotBlank)?.takeUnless { it == "null" },
        revision = json.optString("revision").takeIf(String::isNotBlank)?.takeUnless { it == "null" },
        license = json.optString("license").takeIf(String::isNotBlank)?.takeUnless { it == "null" }
    )

    companion object { private const val KEY = "models" }
}
