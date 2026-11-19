package org.bop.dictation.engine

import java.io.File
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.regex.Pattern
import org.json.JSONObject

/** Byte-level BPE tokenizer for the ModernBERT/Laya tokenizer.json package. */
internal class LayaTokenizer(tokenizerFile: File) {
    private val vocab: Map<String, Int>
    private val mergeRanks: Map<PairKey, Int>
    private val byteEncoder: CharArray = createByteEncoder()

    val clsId: Int
    val sepId: Int
    val maskId: Int
    val padId: Int
    private val unknownId: Int

    init {
        val root = JSONObject(tokenizerFile.readText())
        val model = root.getJSONObject("model")
        val vocabJson = model.getJSONObject("vocab")
        val parsedVocab = HashMap<String, Int>(vocabJson.length())
        val vocabKeys = vocabJson.keys()
        while (vocabKeys.hasNext()) {
            val token = vocabKeys.next()
            parsedVocab[token] = vocabJson.getInt(token)
        }
        vocab = parsedVocab

        val mergesJson = model.getJSONArray("merges")
        val parsedMerges = HashMap<PairKey, Int>(mergesJson.length())
        for (rank in 0 until mergesJson.length()) {
            val merge = mergesJson.getJSONArray(rank)
            parsedMerges[PairKey(merge.getString(0), merge.getString(1))] = rank
        }
        mergeRanks = parsedMerges

        val processorSpecials = root.getJSONObject("post_processor")
            .getJSONObject("special_tokens")
        clsId = processorSpecials.getJSONObject("[CLS]").getJSONArray("ids").getInt(0)
        sepId = processorSpecials.getJSONObject("[SEP]").getJSONArray("ids").getInt(0)
        maskId = processorSpecials.getJSONObject("[MASK]").getJSONArray("ids").getInt(0)
        padId = processorSpecials.getJSONObject("[PAD]").getJSONArray("ids").getInt(0)
        unknownId = vocab[model.optString("unk_token", "[UNK]")] ?: 50280
    }

    fun encode(text: String): List<Int> {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        val result = ArrayList<Int>()
        val matcher = GPT2_PRETOKENIZER.matcher(normalized)
        while (matcher.find()) {
            val bytes = matcher.group().toByteArray(StandardCharsets.UTF_8)
            val encoded = buildString(bytes.size) {
                bytes.forEach { byte -> append(byteEncoder[byte.toInt() and 0xff]) }
            }
            bpe(encoded).forEach { token -> result += vocab[token] ?: unknownId }
        }
        return result
    }

    private fun bpe(token: String): List<String> {
        if (token.length <= 1) return listOf(token)
        val pieces = token.map(Char::toString).toMutableList()
        while (pieces.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestPair: PairKey? = null
            for (index in 0 until pieces.lastIndex) {
                val pair = PairKey(pieces[index], pieces[index + 1])
                val rank = mergeRanks[pair] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestPair = pair
                }
            }
            val selected = bestPair ?: break
            var index = 0
            while (index < pieces.lastIndex) {
                if (pieces[index] == selected.left && pieces[index + 1] == selected.right) {
                    pieces[index] = pieces[index] + pieces[index + 1]
                    pieces.removeAt(index + 1)
                } else {
                    index++
                }
            }
        }
        return pieces
    }

    private data class PairKey(val left: String, val right: String)

    companion object {
        private val GPT2_PRETOKENIZER = Pattern.compile(
            "'(?i:s|t|re|ve|m|ll|d)| ?\\p{L}+| ?\\p{N}+| ?[^\\s\\p{L}\\p{N}]+[\\r\\n]*|\\s*[\\r\\n]+|\\s+(?!\\S)|\\s+"
        )

        private fun createByteEncoder(): CharArray {
            val bytes = ArrayList<Int>(256)
            val chars = ArrayList<Int>(256)
            for (value in 33..126) { bytes += value; chars += value }
            for (value in 161..172) { bytes += value; chars += value }
            for (value in 174..255) { bytes += value; chars += value }
            var extra = 0
            for (value in 0..255) {
                if (value !in bytes) {
                    bytes += value
                    chars += 256 + extra
                    extra++
                }
            }
            return CharArray(256).also { output ->
                bytes.indices.forEach { index -> output[bytes[index]] = chars[index].toChar() }
            }
        }
    }
}
