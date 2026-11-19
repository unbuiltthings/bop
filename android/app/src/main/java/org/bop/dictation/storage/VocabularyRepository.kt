package org.bop.dictation.storage

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class VocabularyTerm(
    val canonical: String,
    val variants: List<String> = emptyList(),
    val source: String = "personal"
)

data class VocabularyPackStatus(
    val isInstalled: Boolean = false,
    val termCount: Int = 0,
    val updatedAtMillis: Long = 0L,
    val isUpdating: Boolean = false,
    val error: String? = null,
    val autoUpdate: Boolean = true
)

/** Personal terms and an optional, locally cached developer-name pack. */
class VocabularyRepository(context: Context) {
    companion object {
        private const val PREFS = "bop_vocabulary"
        private const val PERSONAL_KEY = "personal_terms"
        private const val AUTO_UPDATE_KEY = "developer_pack_auto_update"
        private const val PACK_FILE = "developer-vocabulary.json"
        private const val PACK_REFRESH_MS = 7 * 24 * 60 * 60 * 1000L
        private const val PACK_SOURCE = "Wikidata Query Service"
        private const val PACK_LICENSE = "CC0"

        private const val DEVELOPER_QUERY = """
            SELECT DISTINCT ?label ?alias WHERE {
              VALUES ?type { wd:Q7397 wd:Q166142 wd:Q9143 wd:Q1130645 }
              ?item wdt:P31 ?type ; rdfs:label ?label .
              FILTER(LANG(?label) = "en")
              OPTIONAL { ?item skos:altLabel ?alias . FILTER(LANG(?alias) = "en") }
            }
            LIMIT 6000
        """
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val packFile = appContext.noBackupFilesDir.resolve(PACK_FILE)
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    fun personalTerms(): List<VocabularyTerm> = decodeTerms(prefs.getString(PERSONAL_KEY, null))

    @Synchronized
    fun addPersonalTerm(canonical: String, variants: List<String> = emptyList()) {
        val cleanCanonical = canonical.trim().take(80)
        if (cleanCanonical.isBlank()) return
        val terms = personalTerms().filterNot { it.canonical.equals(cleanCanonical, ignoreCase = true) }
            .toMutableList()
        val cleanVariants = variants.map { it.trim().take(80) }
            .filter { it.isNotBlank() && !it.equals(cleanCanonical, ignoreCase = true) }
            .distinctBy { it.lowercase() }
        terms += VocabularyTerm(cleanCanonical, cleanVariants)
        prefs.edit().putString(PERSONAL_KEY, encodeTerms(terms)).apply()
    }

    @Synchronized
    fun removePersonalTerm(canonical: String) {
        val terms = personalTerms().filterNot { it.canonical == canonical }
        prefs.edit().putString(PERSONAL_KEY, encodeTerms(terms)).apply()
    }

    fun allTerms(): List<VocabularyTerm> = personalTerms() + readPackTerms()

    fun packStatus(): VocabularyPackStatus {
        val root = runCatching { JSONObject(packFile.readText()) }.getOrNull()
        return VocabularyPackStatus(
            isInstalled = root != null,
            termCount = root?.optJSONArray("terms")?.length() ?: 0,
            updatedAtMillis = root?.optLong("updatedAt", 0L) ?: 0L,
            autoUpdate = prefs.getBoolean(AUTO_UPDATE_KEY, true)
        )
    }

    fun setAutoUpdate(enabled: Boolean) {
        prefs.edit().putBoolean(AUTO_UPDATE_KEY, enabled).apply()
        if (enabled && packStatus().isInstalled) VocabularyPackScheduler.schedule(appContext)
        else VocabularyPackScheduler.cancel(appContext)
    }

    suspend fun refreshDeveloperPack(force: Boolean = false, wifiOnly: Boolean = true): VocabularyPackStatus =
        withContext(Dispatchers.IO) {
            val previous = packStatus()
            if (!force && previous.isInstalled &&
                System.currentTimeMillis() - previous.updatedAtMillis < PACK_REFRESH_MS
            ) return@withContext previous
            if (wifiOnly && !isOnWifi()) return@withContext previous.copy(error = "Connect to Wi-Fi to update this pack")

            runCatching {
                val encodedQuery = URLEncoder.encode(DEVELOPER_QUERY, Charsets.UTF_8.name())
                val request = Request.Builder()
                    .url("https://query.wikidata.org/sparql?query=$encodedQuery&format=json")
                    .header("Accept", "application/sparql-results+json")
                    .header("User-Agent", "Bop/0.1 (developer vocabulary pack)")
                    .build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Vocabulary source returned HTTP ${response.code}")
                    val body = response.body?.string() ?: error("Vocabulary source returned no data")
                    val bindings = JSONObject(body).getJSONObject("results").getJSONArray("bindings")
                    val byCanonical = linkedMapOf<String, MutableSet<String>>()
                    for (index in 0 until bindings.length()) {
                        val row = bindings.getJSONObject(index)
                        val label = row.optJSONObject("label")?.optString("value")?.trim().orEmpty()
                        if (!isUsefulTerm(label)) continue
                        val aliases = byCanonical.getOrPut(label) { linkedSetOf() }
                        row.optJSONObject("alias")?.optString("value")?.trim()?.let { alias ->
                            if (isUsefulTerm(alias) && !alias.equals(label, ignoreCase = true)) aliases += alias
                        }
                    }
                    val terms = byCanonical.map { (canonical, variants) ->
                        VocabularyTerm(canonical, variants.take(6), source = PACK_SOURCE)
                    }
                    if (terms.size < 100) error("Vocabulary source returned too few useful terms")
                    val root = JSONObject()
                        .put("version", 1)
                        .put("source", PACK_SOURCE)
                        .put("sourceUrl", "https://query.wikidata.org/sparql")
                        .put("license", PACK_LICENSE)
                        .put("updatedAt", System.currentTimeMillis())
                        .put("terms", JSONArray().also { array ->
                            terms.forEach { term -> array.put(term.toJson()) }
                        })
                    val temp = File(packFile.parentFile, "$PACK_FILE.tmp")
                    packFile.parentFile?.mkdirs()
                    temp.writeText(root.toString())
                    if (!temp.renameTo(packFile)) {
                        temp.copyTo(packFile, overwrite = true)
                        temp.delete()
                    }
                    VocabularyPackStatus(
                        isInstalled = true,
                        termCount = terms.size,
                        updatedAtMillis = System.currentTimeMillis(),
                        autoUpdate = prefs.getBoolean(AUTO_UPDATE_KEY, true)
                    ).also { if (it.autoUpdate) VocabularyPackScheduler.schedule(appContext) }
                }
            }.getOrElse { failure ->
                previous.copy(error = failure.message ?: "Couldn't update vocabulary pack")
            }
        }

    suspend fun refreshIfNeededOnWifi(): VocabularyPackStatus = withContext(Dispatchers.IO) {
        val current = packStatus()
        if (current.isInstalled && current.autoUpdate && isOnWifi() &&
            System.currentTimeMillis() - current.updatedAtMillis >= PACK_REFRESH_MS
        ) refreshDeveloperPack(force = true, wifiOnly = true) else current
    }

    private fun readPackTerms(): List<VocabularyTerm> = runCatching {
        val items = JSONObject(packFile.readText()).getJSONArray("terms")
        buildList {
            for (index in 0 until items.length()) add(items.getJSONObject(index).toTerm())
        }
    }.getOrDefault(emptyList())

    private fun isOnWifi(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        return manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun isUsefulTerm(value: String): Boolean {
        if (value.length !in 2..80 || value.any(Char::isISOControl)) return false
        return value.any(Char::isLetter) && value.split(Regex("\\s+")).size <= 8
    }

    private fun encodeTerms(terms: List<VocabularyTerm>): String = JSONArray().also { array ->
        terms.forEach { array.put(it.toJson()) }
    }.toString()

    private fun decodeTerms(raw: String?): List<VocabularyTerm> = runCatching {
        val items = JSONArray(raw ?: "[]")
        buildList {
            for (index in 0 until items.length()) add(items.getJSONObject(index).toTerm())
        }
    }.getOrDefault(emptyList())

    private fun VocabularyTerm.toJson() = JSONObject()
        .put("canonical", canonical)
        .put("variants", JSONArray(variants))
        .put("source", source)

    private fun JSONObject.toTerm() = VocabularyTerm(
        canonical = optString("canonical"),
        variants = optJSONArray("variants")?.let { values ->
            buildList { for (index in 0 until values.length()) add(values.optString(index)) }
        } ?: emptyList(),
        source = optString("source", "pack")
    )
}
