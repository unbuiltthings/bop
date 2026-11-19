package org.bop.dictation.models

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class HuggingFaceModelCandidate(
    val model: ModelMetadata,
    val downloads: Long,
    val likes: Long,
    val license: String
)

/** Finds Hub models whose files match a speech or language runtime adapter in Bop. */
class HuggingFaceModelRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    suspend fun search(query: String, purpose: ModelPurpose): List<HuggingFaceModelCandidate> = withContext(Dispatchers.IO) {
        require(purpose in setOf(ModelPurpose.SPEECH_RECOGNITION, ModelPurpose.VOICE_COMMANDS, ModelPurpose.TRANSCRIPT_CLEANUP))
        val encodedQuery = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        val filter = if (purpose == ModelPurpose.SPEECH_RECOGNITION) "sherpa-onnx" else "gguf"
        val sort = if (purpose == ModelPurpose.SPEECH_RECOGNITION) "lastModified" else "downloads"
        val searchJson = getJsonArray("https://huggingface.co/api/models?search=$encodedQuery&filter=$filter&sort=$sort&direction=-1&limit=12")
        coroutineScope {
            (0 until searchJson.length()).mapNotNull { index ->
                val id = searchJson.optJSONObject(index)?.optString("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                async {
                    runCatching {
                        if (purpose == ModelPurpose.SPEECH_RECOGNITION) loadWhisperCandidate(id)
                        else loadGgufCandidate(id, purpose)
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun loadGgufCandidate(repo: String, purpose: ModelPurpose): HuggingFaceModelCandidate? {
        val info = getJsonObject("https://huggingface.co/api/models/${repoPath(repo)}")
        if (info.optBoolean("private") || info.optBoolean("disabled") || info.optBoolean("gated")) return null
        if (info.optString("pipeline_tag") != "text-generation") return null
        val gguf = info.optJSONObject("gguf") ?: return null
        val architecture = gguf.optString("architecture")
        val family = when (architecture.lowercase()) {
            "qwen2" -> GgufPromptFamily.QWEN2
            "gemma3" -> GgufPromptFamily.GEMMA3
            else -> return null
        }
        val tags = info.optJSONArray("tags")?.let { array ->
            List(array.length()) { index -> array.optString(index).lowercase() }
        }.orEmpty()
        val looksInstructionTuned = repo.contains("instruct", true) || repo.contains("chat", true) ||
            tags.any { it.contains("instruct") || it == "conversational" }
        if (!looksInstructionTuned) return null
        val license = info.optJSONObject("cardData")?.optString("license")?.takeIf { it.isNotBlank() } ?: "not specified"
        val revision = info.optString("sha").takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) } ?: return null
        val files = getJsonArray("https://huggingface.co/api/models/${repoPath(repo)}/tree/$revision?recursive=true&expand=true")
        val candidates = (0 until files.length()).mapNotNull { index ->
            val file = files.optJSONObject(index) ?: return@mapNotNull null
            val name = file.optString("path")
            val size = file.optLong("size", 0L)
            // Sharded GGUFs require every numbered part, but the runtime installs a single file.
            // Never expose one shard as though it were a complete model.
            if (!name.endsWith(".gguf", true) || SHARDED_GGUF_PATTERN.containsMatchIn(name) ||
                size <= 0L || size > MAX_MODEL_BYTES
            ) return@mapNotNull null
            val quantRank = quantRank(name)
            if (quantRank == Int.MAX_VALUE) return@mapNotNull null
            Triple(file, size, quantRank)
        }
        val selected = candidates.minWithOrNull(compareBy<Triple<JSONObject, Long, Int>> { it.third }.thenBy { it.second }) ?: return null
        val file = selected.first
        val filename = file.optString("path").substringAfterLast('/')
        if (filename.isBlank() || filename in setOf(".", "..")) return null
        val sizeBytes = selected.second
        val fileSha = file.optJSONObject("lfs")?.optString("oid")
            ?.takeIf { it.matches(Regex("[a-fA-F0-9]{64}")) }
        val stableId = "hf-${sha256("$purpose:$repo/$filename").take(20)}"
        val displayName = "$repo · ${filename.substringAfterLast('-').removeSuffix(".gguf")}"
        val metadata = ModelMetadata(
            id = stableId,
            name = displayName.take(72),
            architecture = if (purpose == ModelPurpose.VOICE_COMMANDS) ModelArchitecture.LIGHTWEIGHT_SLM else ModelArchitecture.CLEANUP_SLM,
            version = revision.take(8),
            languages = listOf("English"),
            minRamMb = ((sizeBytes * 2.0) / (1024 * 1024)).toLong().coerceAtLeast(1000L),
            recommendedRamMb = ((sizeBytes * 2.8) / (1024 * 1024)).toLong().coerceAtLeast(2000L),
            downloadSizeMb = (sizeBytes / 1_048_576L).toInt().coerceAtLeast(1),
            ramUsageMb = ((sizeBytes * 1.35) / (1024 * 1024)).toInt().coerceAtLeast(512),
            relativeSpeed = "Experimental",
            description = "Hugging Face community model. GGUF architecture '$architecture' has a Bop prompt adapter; output quality, license, latency, and device fit are not validated.",
            files = listOf(
                ModelFileInfo(
                    filename = filename,
                    downloadUrl = "https://huggingface.co/${repoPath(repo)}/resolve/$revision/${file.optString("path").split('/').joinToString("/") { URLEncoder.encode(it, Charsets.UTF_8.name()).replace("+", "%20") }}",
                    sizeBytes = sizeBytes,
                    sha256 = fileSha
                )
            ),
            purpose = purpose,
            availability = ModelAvailability.EXPERIMENTAL,
            ggufPromptFamily = family,
            huggingFaceRepo = repo,
            revision = revision,
            license = license
        )
        return HuggingFaceModelCandidate(
            model = metadata,
            downloads = info.optLong("downloads"),
            likes = info.optLong("likes"),
            license = license
        )
    }

    /** Offers only offline Whisper exports that match Sherpa-ONNX's encoder/decoder/token contract. */
    private fun loadWhisperCandidate(repo: String): HuggingFaceModelCandidate? {
        val info = getJsonObject("https://huggingface.co/api/models/${repoPath(repo)}")
        if (info.optBoolean("private") || info.optBoolean("disabled") || info.optBoolean("gated")) return null
        val tags = info.optJSONArray("tags")?.let { array ->
            List(array.length()) { index -> array.optString(index).lowercase() }
        }.orEmpty()
        val pipeline = info.optString("pipeline_tag")
        if (pipeline.isNotBlank() && pipeline != "automatic-speech-recognition" &&
            tags.none { it in setOf("asr", "speech-recognition", "speech-to-text") }
        ) return null
        if (info.optString("library_name") != "sherpa-onnx" && "sherpa-onnx" !in tags) return null
        if (tags.none { it == "whisper" || it.startsWith("whisper_") } && !repo.contains("whisper", true)) return null
        val revision = info.optString("sha").takeIf { it.matches(Regex("[a-fA-F0-9]{40}")) } ?: return null
        val tree = getJsonArray("https://huggingface.co/api/models/${repoPath(repo)}/tree/$revision?recursive=true&expand=true")
        val files = (0 until tree.length()).mapNotNull { index ->
            tree.optJSONObject(index)?.takeIf { it.optLong("size", 0L) > 0L }
        }
        val onnxFiles = files.filter { it.optString("path").endsWith(".onnx", true) }
        val commonParents = onnxFiles.map { parentPath(it.optString("path")) }.toSet()
        val completeWhisperExports = commonParents.mapNotNull { parent ->
            val inDirectory = onnxFiles.filter { parentPath(it.optString("path")) == parent }
            val encoder = inDirectory.filter { it.optString("path").substringAfterLast('/').contains("encoder", true) }
                .minByOrNull { whisperQuantRank(it.optString("path")) }
            val decoder = inDirectory.filter { it.optString("path").substringAfterLast('/').contains("decoder", true) }
                .minByOrNull { whisperQuantRank(it.optString("path")) }
            val tokens = files.filter { file ->
                val path = file.optString("path")
                path.substringAfterLast('/').contains("tokens", true) && path.endsWith(".txt", true) &&
                    (parentPath(path) == parent || parent.isEmpty() || parentPath(path).isEmpty())
            }.minByOrNull { it.optString("path").length }
            if (encoder != null && decoder != null && tokens != null) Triple(encoder, decoder, tokens) else null
        }
        val selected = completeWhisperExports.minByOrNull { export ->
            whisperQuantRank(export.first.optString("path")) + whisperQuantRank(export.second.optString("path"))
        } ?: return null
        val selectedFiles = listOf(selected.first, selected.second, selected.third)
            .distinctBy { it.optString("path") }
            .map { file ->
                val path = file.optString("path")
                val filename = path.substringAfterLast('/')
                if (filename.isBlank() || filename in setOf(".", "..")) return null
                val sha = file.optJSONObject("lfs")?.optString("oid")
                    ?.takeIf { it.matches(Regex("[a-fA-F0-9]{64}")) }
                ModelFileInfo(
                    filename = filename,
                    downloadUrl = "https://huggingface.co/${repoPath(repo)}/resolve/$revision/${path.split('/').joinToString("/") { URLEncoder.encode(it, Charsets.UTF_8.name()).replace("+", "%20") }}",
                    sizeBytes = file.optLong("size"),
                    sha256 = sha
                )
            }
        val totalBytes = selectedFiles.sumOf { it.sizeBytes }
        if (totalBytes <= 0L || totalBytes > MAX_MODEL_BYTES || selectedFiles.size != 3) return null
        val license = info.optJSONObject("cardData")?.optString("license")?.takeIf { it.isNotBlank() } ?: "not specified"
        val stableId = "hf-stt-${sha256("$repo/${selectedFiles.joinToString { it.filename }}").take(20)}"
        val languageTags = tags.filter { it.startsWith("language:") }.map { it.substringAfter(':').uppercase() }.distinct()
        val metadata = ModelMetadata(
            id = stableId,
            name = "$repo · Whisper".take(72),
            architecture = ModelArchitecture.WHISPER,
            version = revision.take(8),
            languages = languageTags.ifEmpty { listOf("Model card languages") },
            minRamMb = ((totalBytes * 2.0) / (1024 * 1024)).toLong().coerceAtLeast(1000L),
            recommendedRamMb = ((totalBytes * 3.0) / (1024 * 1024)).toLong().coerceAtLeast(2000L),
            downloadSizeMb = (totalBytes / 1_048_576L).toInt().coerceAtLeast(1),
            ramUsageMb = ((totalBytes * 1.35) / (1024 * 1024)).toInt().coerceAtLeast(512),
            relativeSpeed = "Experimental",
            description = "Hugging Face Sherpa-ONNX Whisper export. Runtime file compatibility is checked; quality, language coverage, license, latency, and device fit are not validated.",
            files = selectedFiles,
            purpose = ModelPurpose.SPEECH_RECOGNITION,
            availability = ModelAvailability.EXPERIMENTAL,
            huggingFaceRepo = repo,
            revision = revision,
            license = license
        )
        return HuggingFaceModelCandidate(metadata, info.optLong("downloads"), info.optLong("likes"), license)
    }

    private fun parentPath(path: String): String = path.substringBeforeLast('/', "")

    private fun whisperQuantRank(path: String): Int {
        val name = path.substringAfterLast('/').lowercase()
        return when {
            "int8" in name -> 0
            "int4" in name -> 1
            "fp16" in name -> 2
            else -> 3
        }
    }

    private fun getJsonObject(url: String): JSONObject = request(url).use { response ->
        if (!response.isSuccessful) throw IOException("Hugging Face returned HTTP ${response.code}")
        JSONObject(response.body?.string() ?: throw IOException("Empty response from Hugging Face"))
    }

    private fun getJsonArray(url: String): org.json.JSONArray = request(url).use { response ->
        if (!response.isSuccessful) throw IOException("Hugging Face returned HTTP ${response.code}")
        org.json.JSONArray(response.body?.string() ?: throw IOException("Empty response from Hugging Face"))
    }

    private fun request(url: String) = client.newCall(
        Request.Builder().url(url).header("User-Agent", "Bop-Android/0.1").build()
    ).execute()

    private fun quantRank(name: String): Int = when {
        Regex("(?i)(^|[-_.])Q4_0([-. _]|$)").containsMatchIn(name) -> 0
        Regex("(?i)(^|[-_.])Q4_K_M([-. _]|$)").containsMatchIn(name) -> 1
        Regex("(?i)(^|[-_.])Q4_K_S([-. _]|$)").containsMatchIn(name) -> 2
        Regex("(?i)(^|[-_.])Q5_K_M([-. _]|$)").containsMatchIn(name) -> 3
        else -> Int.MAX_VALUE
    }

    private fun repoPath(repo: String): String = repo.split('/').joinToString("/") {
        URLEncoder.encode(it, Charsets.UTF_8.name()).replace("+", "%20")
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }

    companion object {
        private const val MAX_MODEL_BYTES = 1_500_000_000L
        private val SHARDED_GGUF_PATTERN = Regex("-\\d{5}-of-\\d{5}(?=\\.gguf$)", RegexOption.IGNORE_CASE)
    }
}
