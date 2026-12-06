package com.example.manager

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ln
import kotlin.math.max

/**
 * Local-only evolutionary learning engine for Tessera Keyboard.
 * Learns personal vocabulary, bigrams/trigrams with recency decay,
 * rejected autocorrections, per-key touch centroid offsets, and high-level
 * writing style traits for ParticipativeAiEngine — strictly disabled in
 * password/incognito fields.
 */
class UserAdaptationManager(context: Context? = null) {

    data class WordStat(
        var count: Int = 1,
        var lastUsedMs: Long = System.currentTimeMillis()
    )

    data class AdaptationStats(
        val learnedWordsCount: Int,
        val bigramsCount: Int,
        val trigramsCount: Int,
        val suppressedCorrectionsCount: Int,
        val calibratedKeysCount: Int
    )

    private val prefs: SharedPreferences? =
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    var isEnabled: Boolean = true

    private val unigrams = ConcurrentHashMap<String, WordStat>()
    private val bigrams = ConcurrentHashMap<String, ConcurrentHashMap<String, WordStat>>()
    private val trigrams = ConcurrentHashMap<String, ConcurrentHashMap<String, WordStat>>()
    private val rejectedCorrections = ConcurrentHashMap<String, Int>()
    private val keyOffsets = ConcurrentHashMap<Char, FloatArray>() // [dxRatio, dyRatio]

    // Writing style counters for AI evolution
    private var observedSentences = 0
    private var totalSentenceWords = 0
    private var colloquialSignals = 0
    private var formalSignals = 0
    private var aiAcceptedCount = 0
    private var aiConcisePreference = 0

    private val dirty = AtomicBoolean(false)
    private var pendingMutationCount = 0

    init {
        load()
    }

    fun recordCommittedWord(
        word: String,
        isExplicitlyChosen: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (!isEnabled) return 0
        val clean = cleanWord(word) ?: return 0
        val existing = unigrams[clean]
        val newCount = if (existing != null) {
            existing.count = (existing.count + if (isExplicitlyChosen) 2 else 1).coerceAtMost(5000)
            existing.lastUsedMs = nowMs
            existing.count
        } else {
            val initCount = if (isExplicitlyChosen) 2 else 1
            unigrams[clean] = WordStat(initCount, nowMs)
            initCount
        }
        trimMapIfNeeded(unigrams, MAX_UNIGRAMS)
        markDirtyAndMaybePersist()
        return newCount
    }

    fun getPromotedWords(): Map<String, Int> {
        val result = HashMap<String, Int>()
        for ((word, stat) in unigrams) {
            if (stat.count >= 2) {
                // Maps to Trie frequency band [185..252]
                val freq = (180 + (ln((stat.count + 1).toDouble()) * 16.0).toInt()).coerceIn(185, 252)
                result[word] = freq
            }
        }
        return result
    }

    fun getUserWordBoost(word: String, nowMs: Long = System.currentTimeMillis()): Float {
        if (!isEnabled) return 0f
        val clean = cleanWord(word) ?: return 0f
        val stat = unigrams[clean] ?: return 0f
        if (stat.count < 2) return 0.15f
        val recencyDays = max(0f, (nowMs - stat.lastUsedMs) / 86_400_000f)
        val recencyWeight = 1f / (1f + recencyDays * 0.08f)
        return (ln((stat.count + 1).toFloat()) * 0.75f * recencyWeight).coerceIn(0f, 3.2f)
    }

    fun recordTransition(
        prevPrevWord: String?,
        prevWord: String?,
        currentWord: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (!isEnabled) return
        val w0 = cleanWord(currentWord) ?: return
        val w1 = prevWord?.let { cleanWord(it) } ?: return
        if (w1 == w0) return

        val biMap = bigrams.getOrPut(w1) { ConcurrentHashMap() }
        val biStat = biMap[w0]
        if (biStat != null) {
            biStat.count = (biStat.count + 1).coerceAtMost(1000)
            biStat.lastUsedMs = nowMs
        } else {
            biMap[w0] = WordStat(1, nowMs)
        }
        trimNestedMap(bigrams, MAX_BIGRAM_KEYS, MAX_NEXT_PER_KEY)

        val w2 = prevPrevWord?.let { cleanWord(it) }
        if (w2 != null) {
            val triKey = "$w2|$w1"
            val triMap = trigrams.getOrPut(triKey) { ConcurrentHashMap() }
            val triStat = triMap[w0]
            if (triStat != null) {
                triStat.count = (triStat.count + 1).coerceAtMost(1000)
                triStat.lastUsedMs = nowMs
            } else {
                triMap[w0] = WordStat(1, nowMs)
            }
            trimNestedMap(trigrams, MAX_TRIGRAM_KEYS, MAX_NEXT_PER_KEY)
        }

        markDirtyAndMaybePersist()
    }

    fun getContextualNextWords(
        prevWord: String?,
        prevPrevWord: String? = null,
        maxCount: Int = 4,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        if (!isEnabled || prevWord.isNullOrBlank()) return emptyList()
        val w1 = cleanWord(prevWord) ?: return emptyList()
        val w2 = prevPrevWord?.let { cleanWord(it) }

        val scored = HashMap<String, Float>()

        if (w2 != null) {
            trigrams["$w2|$w1"]?.forEach { (next, stat) ->
                val score = scoreStat(stat, nowMs) * 2.2f
                scored[next] = (scored[next] ?: 0f) + score
            }
        }

        bigrams[w1]?.forEach { (next, stat) ->
            val score = scoreStat(stat, nowMs)
            scored[next] = (scored[next] ?: 0f) + score
        }

        return scored.entries
            .sortedByDescending { it.value }
            .take(maxCount)
            .map { it.key }
    }

    fun getContextTransitionBoost(
        word: String,
        prevWord: String?,
        prevPrevWord: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Float {
        if (!isEnabled || prevWord.isNullOrBlank()) return 0f
        val w0 = cleanWord(word) ?: return 0f
        val w1 = cleanWord(prevWord) ?: return 0f
        val w2 = prevPrevWord?.let { cleanWord(it) }

        var boost = 0f
        if (w2 != null) {
            trigrams["$w2|$w1"]?.get(w0)?.let { stat ->
                boost += (scoreStat(stat, nowMs) * 1.4f).coerceAtMost(3.5f)
            }
        }
        bigrams[w1]?.get(w0)?.let { stat ->
            boost += (scoreStat(stat, nowMs) * 0.85f).coerceAtMost(2.4f)
        }
        return boost
    }

    fun recordRejectedCorrection(original: String, rejectedCandidate: String) {
        if (!isEnabled) return
        val orig = cleanWord(original) ?: return
        val cand = cleanWord(rejectedCandidate) ?: return
        if (orig == cand) return
        val key = "$orig->$cand"
        val updated = (rejectedCorrections[key] ?: 0) + 1
        rejectedCorrections[key] = updated.coerceAtMost(20)
        // Strongly reinforce the user's intended word
        recordCommittedWord(orig, isExplicitlyChosen = true)
        if (rejectedCorrections.size > MAX_REJECTIONS) {
            val firstKey = rejectedCorrections.keys.firstOrNull()
            if (firstKey != null) rejectedCorrections.remove(firstKey)
        }
        markDirtyAndMaybePersist(force = true)
    }

    fun isAutocorrectSuppressed(original: String, candidate: String): Boolean {
        if (!isEnabled) return false
        val orig = original.trim().lowercase()
        val cand = candidate.trim().lowercase()
        if (orig.isEmpty() || cand.isEmpty()) return false
        return (rejectedCorrections["$orig->$cand"] ?: 0) >= 2
    }

    fun getCorrectionPenalty(original: String, candidate: String): Float {
        if (!isEnabled) return 0f
        val count = rejectedCorrections["${original.trim().lowercase()}->${candidate.trim().lowercase()}"] ?: 0
        return when {
            count >= 2 -> 6.0f
            count == 1 -> 1.8f
            else -> 0f
        }
    }

    fun recordTapOffset(char: Char, dxRatio: Float, dyRatio: Float) {
        if (!isEnabled) return
        val lower = char.lowercaseChar()
        if (lower !in 'a'..'z' && lower != 'ç') return
        if (dxRatio.isNaN() || dyRatio.isNaN()) return
        val clampedDx = dxRatio.coerceIn(-0.45f, 0.45f)
        val clampedDy = dyRatio.coerceIn(-0.45f, 0.45f)

        val current = keyOffsets[lower]
        if (current == null) {
            keyOffsets[lower] = floatArrayOf(
                (clampedDx * 0.12f).coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO),
                (clampedDy * 0.12f).coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
            )
        } else {
            val alpha = 0.08f
            current[0] = ((1f - alpha) * current[0] + alpha * clampedDx).coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
            current[1] = ((1f - alpha) * current[1] + alpha * clampedDy).coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
        }
        markDirtyAndMaybePersist()
    }

    fun getKeyOffset(char: Char): Pair<Float, Float> {
        if (!isEnabled) return 0f to 0f
        val arr = keyOffsets[char.lowercaseChar()] ?: return 0f to 0f
        return arr[0] to arr[1]
    }

    fun getAllKeyOffsets(): Map<Char, Pair<Float, Float>> {
        if (!isEnabled || keyOffsets.isEmpty()) return emptyMap()
        val copy = HashMap<Char, Pair<Float, Float>>(keyOffsets.size)
        for ((k, v) in keyOffsets) {
            copy[k] = v[0] to v[1]
        }
        return copy
    }

    fun recordObservedSentence(text: String) {
        if (!isEnabled) return
        val trimmed = text.trim()
        if (trimmed.length < 4) return
        val words = trimmed.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        if (words.isEmpty()) return

        observedSentences++
        totalSentenceWords += words.size

        for (raw in words) {
            val w = raw.lowercase().trim(',', '.', '!', '?', ';', ':')
            if (w in COLLOQUIAL_MARKERS) colloquialSignals++
            if (w in FORMAL_MARKERS) formalSignals++
        }
        markDirtyAndMaybePersist()
    }

    fun recordAiOutcome(accepted: Boolean, originalLen: Int, suggestedLen: Int) {
        if (!isEnabled) return
        if (accepted) {
            aiAcceptedCount++
            if (suggestedLen <= originalLen + 4) {
                aiConcisePreference++
            }
        }
        markDirtyAndMaybePersist()
    }

    fun buildAiStyleDirective(): String? {
        if (!isEnabled || observedSentences < 3) return null
        val avgWords = totalSentenceWords.toFloat() / max(1, observedSentences)
        val parts = mutableListOf<String>()

        when {
            colloquialSignals > formalSignals * 2 && colloquialSignals >= 3 ->
                parts.add("O usuário prefere tom natural e direto em português brasileiro, preservando fluidez coloquial sem formalidade excessiva.")
            formalSignals > colloquialSignals ->
                parts.add("O usuário prefere linguagem cuidada e tom profissional/formal claro.")
        }

        if (avgWords <= 7f || aiConcisePreference >= 3) {
            parts.add("Mantenha as respostas e revisões concisas e objetivas.")
        }

        val customTerms = unigrams.entries
            .filter { it.value.count >= 4 && it.key.length >= 4 }
            .sortedByDescending { it.value.count }
            .take(6)
            .map { it.key }
        if (customTerms.isNotEmpty()) {
            parts.add("Preserve termos frequentes do vocabulário do usuário quando aplicável (${customTerms.joinToString(", ")}).")
        }

        return if (parts.isEmpty()) null else parts.joinToString(" ")
    }

    fun getStatsSummary(): AdaptationStats {
        var biCount = 0
        bigrams.values.forEach { biCount += it.size }
        var triCount = 0
        trigrams.values.forEach { triCount += it.size }
        val learnedCount = unigrams.count { it.value.count >= 2 }
        return AdaptationStats(
            learnedWordsCount = learnedCount,
            bigramsCount = biCount,
            trigramsCount = triCount,
            suppressedCorrectionsCount = rejectedCorrections.count { it.value >= 2 },
            calibratedKeysCount = keyOffsets.size
        )
    }

    fun flush() {
        if (dirty.getAndSet(false)) {
            persistNow()
        }
    }

    fun clearAll() {
        unigrams.clear()
        bigrams.clear()
        trigrams.clear()
        rejectedCorrections.clear()
        keyOffsets.clear()
        observedSentences = 0
        totalSentenceWords = 0
        colloquialSignals = 0
        formalSignals = 0
        aiAcceptedCount = 0
        aiConcisePreference = 0
        pendingMutationCount = 0
        dirty.set(false)
        prefs?.edit()?.clear()?.apply()
    }

    private fun scoreStat(stat: WordStat, nowMs: Long): Float {
        val days = max(0f, (nowMs - stat.lastUsedMs) / 86_400_000f)
        val recency = 1f / (1f + days * 0.1f)
        return (ln((stat.count + 1).toFloat()) + 0.35f) * recency
    }

    private fun cleanWord(word: String): String? {
        val clean = word.trim().lowercase()
        if (clean.length !in 1..30) return null
        if (!clean.all { it.isLetter() || it == '-' || it == '\'' }) return null
        if (clean.all { !it.isLetter() }) return null
        return clean
    }

    private fun trimMapIfNeeded(map: ConcurrentHashMap<String, WordStat>, maxEntries: Int) {
        if (map.size <= maxEntries) return
        val victims = map.entries
            .sortedWith(compareBy<Map.Entry<String, WordStat>> { it.value.count }.thenBy { it.value.lastUsedMs })
            .take(map.size - maxEntries + 32)
        for (v in victims) {
            map.remove(v.key)
        }
    }

    private fun trimNestedMap(
        outer: ConcurrentHashMap<String, ConcurrentHashMap<String, WordStat>>,
        maxKeys: Int,
        maxPerKey: Int
    ) {
        for ((_, inner) in outer) {
            if (inner.size > maxPerKey) {
                trimMapIfNeeded(inner, maxPerKey)
            }
        }
        if (outer.size > maxKeys) {
            val toDrop = outer.keys.take(outer.size - maxKeys + 16)
            for (k in toDrop) outer.remove(k)
        }
    }

    private fun markDirtyAndMaybePersist(force: Boolean = false) {
        dirty.set(true)
        pendingMutationCount++
        if (force || pendingMutationCount >= 5) {
            pendingMutationCount = 0
            dirty.set(false)
            persistNow()
        }
    }

    @Synchronized
    private fun persistNow() {
        val sp = prefs ?: return
        try {
            val root = JSONObject()

            val uniObj = JSONObject()
            for ((k, v) in unigrams) {
                uniObj.put(k, JSONArray().put(v.count).put(v.lastUsedMs))
            }
            root.put("u", uniObj)

            val biObj = JSONObject()
            for ((w1, inner) in bigrams) {
                val innerObj = JSONObject()
                for ((w2, v) in inner) {
                    innerObj.put(w2, JSONArray().put(v.count).put(v.lastUsedMs))
                }
                biObj.put(w1, innerObj)
            }
            root.put("b", biObj)

            val triObj = JSONObject()
            for ((key, inner) in trigrams) {
                val innerObj = JSONObject()
                for ((w0, v) in inner) {
                    innerObj.put(w0, JSONArray().put(v.count).put(v.lastUsedMs))
                }
                triObj.put(key, innerObj)
            }
            root.put("t", triObj)

            val rejObj = JSONObject()
            for ((k, v) in rejectedCorrections) {
                rejObj.put(k, v)
            }
            root.put("r", rejObj)

            val offObj = JSONObject()
            for ((ch, arr) in keyOffsets) {
                offObj.put(ch.toString(), JSONArray().put(arr[0].toDouble()).put(arr[1].toDouble()))
            }
            root.put("o", offObj)

            val styleObj = JSONObject().apply {
                put("s", observedSentences)
                put("w", totalSentenceWords)
                put("c", colloquialSignals)
                put("f", formalSignals)
                put("a", aiAcceptedCount)
                put("p", aiConcisePreference)
            }
            root.put("st", styleObj)

            sp.edit().putString(KEY_STATE, root.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun load() {
        val raw = prefs?.getString(KEY_STATE, null) ?: return
        try {
            val root = JSONObject(raw)

            root.optJSONObject("u")?.let { uniObj ->
                val keys = uniObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = uniObj.optJSONArray(k) ?: continue
                    unigrams[k] = WordStat(arr.optInt(0, 1), arr.optLong(1, System.currentTimeMillis()))
                }
            }

            root.optJSONObject("b")?.let { biObj ->
                val keys = biObj.keys()
                while (keys.hasNext()) {
                    val w1 = keys.next()
                    val innerObj = biObj.optJSONObject(w1) ?: continue
                    val innerMap = ConcurrentHashMap<String, WordStat>()
                    val innerKeys = innerObj.keys()
                    while (innerKeys.hasNext()) {
                        val w2 = innerKeys.next()
                        val arr = innerObj.optJSONArray(w2) ?: continue
                        innerMap[w2] = WordStat(arr.optInt(0, 1), arr.optLong(1, System.currentTimeMillis()))
                    }
                    if (innerMap.isNotEmpty()) bigrams[w1] = innerMap
                }
            }

            root.optJSONObject("t")?.let { triObj ->
                val keys = triObj.keys()
                while (keys.hasNext()) {
                    val triKey = keys.next()
                    val innerObj = triObj.optJSONObject(triKey) ?: continue
                    val innerMap = ConcurrentHashMap<String, WordStat>()
                    val innerKeys = innerObj.keys()
                    while (innerKeys.hasNext()) {
                        val w0 = innerKeys.next()
                        val arr = innerObj.optJSONArray(w0) ?: continue
                        innerMap[w0] = WordStat(arr.optInt(0, 1), arr.optLong(1, System.currentTimeMillis()))
                    }
                    if (innerMap.isNotEmpty()) trigrams[triKey] = innerMap
                }
            }

            root.optJSONObject("r")?.let { rejObj ->
                val keys = rejObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    rejectedCorrections[k] = rejObj.optInt(k, 0)
                }
            }

            root.optJSONObject("o")?.let { offObj ->
                val keys = offObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val ch = k.firstOrNull() ?: continue
                    val arr = offObj.optJSONArray(k) ?: continue
                    keyOffsets[ch] = floatArrayOf(
                        arr.optDouble(0, 0.0).toFloat().coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO),
                        arr.optDouble(1, 0.0).toFloat().coerceIn(-MAX_OFFSET_RATIO, MAX_OFFSET_RATIO)
                    )
                }
            }

            root.optJSONObject("st")?.let { st ->
                observedSentences = st.optInt("s", 0)
                totalSentenceWords = st.optInt("w", 0)
                colloquialSignals = st.optInt("c", 0)
                formalSignals = st.optInt("f", 0)
                aiAcceptedCount = st.optInt("a", 0)
                aiConcisePreference = st.optInt("p", 0)
            }
        } catch (_: Exception) {}
    }

    companion object {
        private const val PREFS_NAME = "TesseraAdaptiveModel"
        private const val KEY_STATE = "adaptive_model_v1"
        private const val MAX_UNIGRAMS = 600
        private const val MAX_BIGRAM_KEYS = 250
        private const val MAX_TRIGRAM_KEYS = 250
        private const val MAX_NEXT_PER_KEY = 10
        private const val MAX_REJECTIONS = 200
        private const val MAX_OFFSET_RATIO = 0.14f
        private val WHITESPACE_REGEX = Regex("""\s+""")

        private val COLLOQUIAL_MARKERS = setOf(
            "vc", "vcs", "tbm", "tb", "pq", "blz", "vlw", "cara", "mano", "bora", "né", "ta", "tá", "kk", "kkk", "rs"
        )
        private val FORMAL_MARKERS = setOf(
            "prezado", "prezada", "atenciosamente", "cordialmente", "outrossim", "portanto", "todavia", "conforme", "solicito", "agradeço"
        )
    }
}
