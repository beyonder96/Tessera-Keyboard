package com.example.engine

import com.example.manager.UserAdaptationManager
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class TrajectoryPoint(
    val x: Float,
    val y: Float,
    val time: Long
)

data class KeyRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val cx: Float get() = (left + right) / 2f
    val cy: Float get() = (top + bottom) / 2f
    val width: Float get() = (right - left).toFloat()
    val height: Float get() = (bottom - top).toFloat()
}

/**
 * High-precision hybrid swipe decoder combining:
 * 1) Noise smoothing + uniform arc-length resampling (SHARK2-style)
 * 2) Gaussian start/end & ordered corner/dwell anchor extraction
 * 3) Depth-synchronous Beam Search over TrieDictionary guided by maxSubtreeFreq
 *    (eliminates alphabetical cutoffs on large Portuguese dictionaries)
 * 4) Multi-channel reranker: Location DTW, Normalized Shape (SHARK2),
 *    Ordered Anchor Coverage, Path-Length Ratio, and N-Gram/User Adaptation LM.
 */
class GestureTypingEngine(
    private val trie: TrieDictionary,
    private val staticDictionary: List<String>,
    private val accentRestorationMap: Map<String, String>,
    private val abbreviationsMap: Map<String, String>,
    private val bigramNextWordMap: Map<String, List<String>>
) {

    data class KeyCenter(val char: Char, val cx: Float, val cy: Float)

    private data class AnchorFeature(
        val progress: Float,
        val x: Float,
        val y: Float,
        val isCorner: Boolean,
        val isDwell: Boolean,
        val strength: Float,
        val nearbyChars: Map<Char, Float>
    )

    private data class BeamState(
        val node: TrieDictionary.TrieNode,
        val currentChar: Char,
        val depth: Int,
        val trajIdx: Int,
        val accumDist: Float,
        val startScore: Float,
        val priority: Float
    )

    private data class CandidateMatch(
        val word: String,
        val normWord: String,
        val freq: Int,
        val beamDist: Float
    )

    private val staticPool: List<String> by lazy {
        (staticDictionary + accentRestorationMap.values + abbreviationsMap.values).distinct()
    }

    fun recognize(
        rawTrajectory: List<TrajectoryPoint>,
        keyBounds: Map<Char, KeyRect>,
        previousWord: String? = null,
        prevPrevWord: String? = null,
        adaptationManager: UserAdaptationManager? = null
    ): List<String> {
        return try {
            recognizeInternal(rawTrajectory, keyBounds, previousWord, prevPrevWord, adaptationManager)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun recognize(
        rawTrajectory: List<TrajectoryPoint>,
        keyBounds: Map<Char, KeyRect>,
        previousWord: String? = null
    ): List<String> = recognize(rawTrajectory, keyBounds, previousWord, null, null)

    private fun recognizeInternal(
        rawTrajectory: List<TrajectoryPoint>,
        keyBounds: Map<Char, KeyRect>,
        previousWord: String?,
        prevPrevWord: String?,
        adaptationManager: UserAdaptationManager?
    ): List<String> {
        if (rawTrajectory.size < 3 || keyBounds.isEmpty()) return emptyList()

        // 1. Key geometry + optional per-key personal offset calibration
        val keyCenters = HashMap<Char, KeyCenter>(keyBounds.size)
        var totalWidth = 0f
        var totalHeight = 0f
        var count = 0
        val personalOffsets = adaptationManager?.getAllKeyOffsets() ?: emptyMap()

        for ((char, rect) in keyBounds) {
            val lower = char.lowercaseChar()
            val off = personalOffsets[lower]
            val adjX = if (off != null) off.first * rect.width else 0f
            val adjY = if (off != null) off.second * rect.height else 0f
            keyCenters[lower] = KeyCenter(lower, rect.cx + adjX, rect.cy + adjY)
            totalWidth += rect.width
            totalHeight += rect.height
            count++
        }
        val avgKeyWidth = if (count > 0) (totalWidth / count).coerceAtLeast(24f) else 40f
        val avgKeyHeight = if (count > 0) (totalHeight / count).coerceAtLeast(24f) else 48f

        // 2. Smooth capacitive jitter and compute arc-length path
        val smoothed = smoothTrajectory(rawTrajectory)
        val arcSpacing = (avgKeyWidth * 0.24f).coerceIn(5f, 16f)
        val arcPath = resampleBySpacing(smoothed, spacing = arcSpacing, maxPoints = 72)
        if (arcPath.size < 3) return emptyList()

        var totalPathLength = 0f
        for (i in 0 until arcPath.size - 1) {
            totalPathLength += hypot(arcPath[i + 1].x - arcPath[i].x, arcPath[i + 1].y - arcPath[i].y)
        }
        if (totalPathLength < avgKeyWidth * 0.65f) {
            return emptyList()
        }

        // Fixed-count K=32 resampled trajectory for SHARK2 location & shape matching
        val resampledUser = resampleFixedCount(arcPath, TEMPLATE_SAMPLE_COUNT)
        val normalizedUserShape = normalizeShape(resampledUser)

        val startPt = arcPath.first()
        val endPt = arcPath.last()
        val sigmaStart = avgKeyWidth * 0.72f
        val sigmaEnd = avgKeyWidth * 0.80f
        val startMaxDistSq = (avgKeyWidth * 1.75f).let { it * it }
        val endMaxDistSq = (avgKeyWidth * 1.95f).let { it * it }

        // 3. Gaussian start & end key candidates
        val startScores = HashMap<Char, Float>()
        val startCandidates = keyCenters.values
            .mapNotNull { center ->
                val dSq = distSq(startPt.x, startPt.y, center.cx, center.cy)
                if (dSq <= startMaxDistSq) {
                    val g = gaussianScore(dSq, sigmaStart)
                    startScores[center.char] = g
                    center.char to dSq
                } else null
            }
            .sortedBy { it.second }
            .take(4)
            .map { it.first }

        val endScores = HashMap<Char, Float>()
        val endCandidates = keyCenters.values
            .mapNotNull { center ->
                val dSq = distSq(endPt.x, endPt.y, center.cx, center.cy)
                if (dSq <= endMaxDistSq) {
                    val g = gaussianScore(dSq, sigmaEnd)
                    endScores[center.char] = g
                    center.char to dSq
                } else null
            }
            .sortedBy { it.second }
            .take(5)
            .map { it.first }
            .toSet()

        if (startCandidates.isEmpty() || endCandidates.isEmpty()) return emptyList()

        // 4. Extract ordered corner & dwell anchor features
        val anchors = extractAnchors(arcPath, keyCenters, avgKeyWidth, avgKeyHeight)

        // 5. Depth-Synchronous Beam Search over TrieDictionary (no alphabetical cutoff)
        val candidatePool = HashMap<String, CandidateMatch>(128)
        runTrieBeamSearch(
            arcPath = arcPath,
            startCandidates = startCandidates,
            startScores = startScores,
            endCandidates = endCandidates,
            keyCenters = keyCenters,
            avgKeyWidth = avgKeyWidth,
            anchors = anchors,
            candidatePool = candidatePool
        )

        // 6. Supplement with high-priority static words & promoted user words (guarantees instant readiness)
        evaluatePoolAligned(
            words = staticPool,
            baseFreq = 242,
            arcPath = arcPath,
            startCandidates = startCandidates,
            endCandidates = endCandidates,
            keyCenters = keyCenters,
            avgKeyWidth = avgKeyWidth,
            candidatePool = candidatePool
        )

        adaptationManager?.getPromotedWords()?.let { promoted ->
            if (promoted.isNotEmpty()) {
                evaluatePoolAligned(
                    words = promoted.keys,
                    baseFreq = 238,
                    arcPath = arcPath,
                    startCandidates = startCandidates,
                    endCandidates = endCandidates,
                    keyCenters = keyCenters,
                    avgKeyWidth = avgKeyWidth,
                    candidatePool = candidatePool,
                    freqMap = promoted
                )
            }
        }

        if (candidatePool.isEmpty()) return emptyList()

        // 7. Multi-channel SHARK2 + DTW + Anchor + Language Model reranking
        val scored = ArrayList<Pair<String, Float>>(candidatePool.size)
        for (cand in candidatePool.values) {
            val s = scoreCandidateMultiChannel(
                cand = cand,
                resampledUser = resampledUser,
                normalizedUserShape = normalizedUserShape,
                totalUserLength = totalPathLength,
                startPt = startPt,
                endPt = endPt,
                anchors = anchors,
                keyCenters = keyCenters,
                avgKeyWidth = avgKeyWidth,
                previousWord = previousWord,
                prevPrevWord = prevPrevWord,
                adaptationManager = adaptationManager
            )
            scored.add(cand.word to s)
        }

        scored.sortByDescending { it.second }

        val finalResults = ArrayList<String>(4)
        for ((word, _) in scored) {
            if (!finalResults.any { it.equals(word, ignoreCase = true) }) {
                finalResults.add(word)
                if (finalResults.size >= 4) break
            }
        }
        return finalResults
    }

    private fun runTrieBeamSearch(
        arcPath: List<TrajectoryPoint>,
        startCandidates: List<Char>,
        startScores: Map<Char, Float>,
        endCandidates: Set<Char>,
        keyCenters: Map<Char, KeyCenter>,
        avgKeyWidth: Float,
        anchors: List<AnchorFeature>,
        candidatePool: MutableMap<String, CandidateMatch>
    ) {
        var beam = ArrayList<BeamState>(BEAM_WIDTH)
        val rootNode = trie.root

        for (startChar in startCandidates) {
            val idx = startChar - 'a'
            if (idx !in 0..25) continue
            val node = rootNode.children[idx] ?: continue
            val key = keyCenters[startChar] ?: continue
            val initDist = hypot(arcPath.first().x - key.cx, arcPath.first().y - key.cy)
            val sScore = startScores[startChar] ?: 0f
            val prio = -initDist / avgKeyWidth + ln((node.maxSubtreeFreq + 2).toFloat()) * 0.42f + sScore * 1.2f
            beam.add(
                BeamState(
                    node = node,
                    currentChar = startChar,
                    depth = 1,
                    trajIdx = 0,
                    accumDist = initDist,
                    startScore = sScore,
                    priority = prio
                )
            )
        }

        val maxReachDist = avgKeyWidth * 1.65f
        val maxReachDistSq = maxReachDist * maxReachDist
        val pathLastIdx = arcPath.size - 1
        val minEndTrajIdx = (pathLastIdx * 0.48f).toInt()
        val hasDwellNear = BooleanArray(arcPath.size)
        for (a in anchors) {
            if (a.isDwell) {
                val centerIdx = (a.progress * pathLastIdx).toInt().coerceIn(0, pathLastIdx)
                for (k in max(0, centerIdx - 2)..min(pathLastIdx, centerIdx + 2)) {
                    hasDwellNear[k] = true
                }
            }
        }

        for (depth in 1..MAX_WORD_LEN) {
            if (beam.isEmpty()) break

            val nextBeam = ArrayList<BeamState>(BEAM_WIDTH * 2)

            for (state in beam) {
                // Collect completed dictionary words at this state if end position matches
                if (depth >= 2 && state.currentChar in endCandidates && state.trajIdx >= minEndTrajIdx) {
                    val nodeWords = synchronized(trie) { state.node.words?.toList() }
                    if (!nodeWords.isNullOrEmpty()) {
                        val endKey = keyCenters[state.currentChar]
                        val endDist = if (endKey != null) {
                            hypot(arcPath.last().x - endKey.cx, arcPath.last().y - endKey.cy)
                        } else 0f
                        val totalBeamDist = state.accumDist + endDist
                        for (entry in nodeWords) {
                            val existing = candidatePool[entry.word]
                            if (existing == null || entry.frequency > existing.freq || totalBeamDist < existing.beamDist) {
                                candidatePool[entry.word] = CandidateMatch(
                                    word = entry.word,
                                    normWord = TrieDictionary.normalizeFast(entry.word),
                                    freq = entry.frequency,
                                    beamDist = totalBeamDist
                                )
                            }
                        }
                    }
                }

                if (depth == MAX_WORD_LEN) continue

                // Expand children
                for (cIdx in 0..25) {
                    val child = state.node.children[cIdx] ?: continue
                    if (child.maxSubtreeFreq <= 0) continue
                    val nextChar = ('a' + cIdx)
                    val nextKey = keyCenters[nextChar] ?: continue

                    if (nextChar == state.currentChar) {
                        // Consecutive double letters (e.g., "carro", "isso", "passo")
                        val dwellDiscount = if (hasDwellNear[state.trajIdx]) 0.05f else 0.35f
                        val nextDepth = depth + 1
                        val nextAccum = state.accumDist + avgKeyWidth * dwellDiscount
                        val avgErr = nextAccum / (nextDepth * avgKeyWidth)
                        val prio = -avgErr * 1.45f + ln((child.maxSubtreeFreq + 2).toFloat()) * 0.42f + state.startScore
                        nextBeam.add(
                            BeamState(
                                node = child,
                                currentChar = nextChar,
                                depth = nextDepth,
                                trajIdx = state.trajIdx,
                                accumDist = nextAccum,
                                startScore = state.startScore,
                                priority = prio
                            )
                        )
                        continue
                    }

                    // Monotonic forward search with mild jump regularization so early letters don't skip to the tail
                    var bestIdx = -1
                    var bestStepCost = Float.MAX_VALUE
                    var bestDistSq = Float.MAX_VALUE

                    for (t in state.trajIdx..pathLastIdx) {
                        val pt = arcPath[t]
                        val dSq = distSq(pt.x, pt.y, nextKey.cx, nextKey.cy)
                        val skipFraction = (t - state.trajIdx).toFloat() / max(1, pathLastIdx)
                        // Mild penalty for jumping across >35% of the gesture in one character transition
                        val skipPenalty = if (skipFraction > 0.35f) (skipFraction - 0.35f) * avgKeyWidth * avgKeyWidth * 1.4f else 0f
                        val cost = dSq + skipPenalty
                        if (cost < bestStepCost) {
                            bestStepCost = cost
                            bestDistSq = dSq
                            bestIdx = t
                        }
                    }

                    if (bestIdx >= state.trajIdx && bestDistSq <= maxReachDistSq) {
                        val nextDepth = depth + 1
                        val stepDist = sqrt(bestDistSq)
                        val nextAccum = state.accumDist + stepDist
                        val avgErr = nextAccum / (nextDepth * avgKeyWidth)
                        val prio = -avgErr * 1.45f + ln((child.maxSubtreeFreq + 2).toFloat()) * 0.42f + state.startScore
                        nextBeam.add(
                            BeamState(
                                node = child,
                                currentChar = nextChar,
                                depth = nextDepth,
                                trajIdx = bestIdx,
                                accumDist = nextAccum,
                                startScore = state.startScore,
                                priority = prio
                            )
                        )
                    }
                }
            }

            if (nextBeam.size > BEAM_WIDTH) {
                nextBeam.sortByDescending { it.priority }
                beam = ArrayList(nextBeam.subList(0, BEAM_WIDTH))
            } else {
                beam = nextBeam
            }
        }
    }

    private fun evaluatePoolAligned(
        words: Iterable<String>,
        baseFreq: Int,
        arcPath: List<TrajectoryPoint>,
        startCandidates: List<Char>,
        endCandidates: Set<Char>,
        keyCenters: Map<Char, KeyCenter>,
        avgKeyWidth: Float,
        candidatePool: MutableMap<String, CandidateMatch>,
        freqMap: Map<String, Int>? = null
    ) {
        val maxReachDistSq = (avgKeyWidth * 1.75f).let { it * it }
        val minEndIdx = (arcPath.size * 0.45f).toInt()

        for (word in words) {
            val norm = TrieDictionary.normalizeFast(word)
            if (norm.length !in 2..MAX_WORD_LEN) continue
            if (norm.first() !in startCandidates || norm.last() !in endCandidates) continue

            var curIdx = 0
            var accumDist = 0f
            var valid = true

            for (i in 0 until norm.length) {
                val c = norm[i]
                val key = keyCenters[c]
                if (key == null) {
                    valid = false
                    break
                }
                if (i > 0 && c == norm[i - 1]) continue

                var bestIdx = -1
                var minDistSq = Float.MAX_VALUE
                for (t in curIdx until arcPath.size) {
                    val pt = arcPath[t]
                    val dSq = distSq(pt.x, pt.y, key.cx, key.cy)
                    if (dSq < minDistSq) {
                        minDistSq = dSq
                        bestIdx = t
                    }
                }
                if (bestIdx < curIdx || minDistSq > maxReachDistSq) {
                    valid = false
                    break
                }
                curIdx = bestIdx
                accumDist += sqrt(minDistSq)
            }

            if (valid && curIdx >= minEndIdx) {
                val freq = freqMap?.get(word) ?: baseFreq
                val existing = candidatePool[word]
                if (existing == null || accumDist < existing.beamDist) {
                    candidatePool[word] = CandidateMatch(
                        word = word,
                        normWord = norm,
                        freq = max(freq, existing?.freq ?: 0),
                        beamDist = accumDist
                    )
                }
            }
        }
    }

    private fun scoreCandidateMultiChannel(
        cand: CandidateMatch,
        resampledUser: List<TrajectoryPoint>,
        normalizedUserShape: FloatArray,
        totalUserLength: Float,
        startPt: TrajectoryPoint,
        endPt: TrajectoryPoint,
        anchors: List<AnchorFeature>,
        keyCenters: Map<Char, KeyCenter>,
        avgKeyWidth: Float,
        previousWord: String?,
        prevPrevWord: String?,
        adaptationManager: UserAdaptationManager?
    ): Float {
        val norm = cand.normWord
        if (norm.isEmpty()) return -100f

        // Build ideal polygonal template for candidate word
        val templateControlPts = ArrayList<TrajectoryPoint>(norm.length)
        var idealLength = 0f
        var prevKey: KeyCenter? = null
        var hasRepeatedLetter = false

        for (i in 0 until norm.length) {
            val c = norm[i]
            val k = keyCenters[c] ?: return -100f
            if (i > 0 && c == norm[i - 1]) {
                hasRepeatedLetter = true
            }
            if (prevKey != null && k.char != prevKey.char) {
                idealLength += hypot(k.cx - prevKey.cx, k.cy - prevKey.cy)
            }
            if (templateControlPts.isEmpty() || templateControlPts.last().x != k.cx || templateControlPts.last().y != k.cy) {
                templateControlPts.add(TrajectoryPoint(k.cx, k.cy, 0L))
            }
            prevKey = k
        }

        val resampledTemplate = resampleFixedCount(templateControlPts, TEMPLATE_SAMPLE_COUNT)
        val normalizedTemplateShape = normalizeShape(resampledTemplate)

        // 1. Location Channel: normalized RMS error along K=32 aligned points
        var locSumSq = 0f
        for (i in 0 until TEMPLATE_SAMPLE_COUNT) {
            val u = resampledUser[i]
            val t = resampledTemplate[i]
            locSumSq += distSq(u.x, u.y, t.x, t.y)
        }
        val rmsLocationErr = sqrt(locSumSq / TEMPLATE_SAMPLE_COUNT) / avgKeyWidth

        // Start & End Gaussian precision
        val startKey = keyCenters[norm.first()]!!
        val endKey = keyCenters[norm.last()]!!
        val startDist = hypot(startPt.x - startKey.cx, startPt.y - startKey.cy) / avgKeyWidth
        val endDist = hypot(endPt.x - endKey.cx, endPt.y - endKey.cy) / avgKeyWidth

        // 2. Shape Channel (SHARK2): scale & translation-invariant shape similarity
        var shapeSumSq = 0f
        for (i in 0 until normalizedUserShape.size) {
            val diff = normalizedUserShape[i] - normalizedTemplateShape[i]
            shapeSumSq += diff * diff
        }
        val rmsShapeErr = sqrt(shapeSumSq / TEMPLATE_SAMPLE_COUNT)

        // 3. Ordered Anchor Coverage (Corners & Dwells matched monotonically by progress)
        var anchorScore = 0f
        if (anchors.isNotEmpty()) {
            // Map each distinct letter occurrence to normalized progress along ideal path
            val letterProgresses = computeLetterProgresses(norm, keyCenters)
            var matchedDwellForRepeat = false

            for (anchor in anchors) {
                var bestMatchWeight = 0f
                for ((idx, lp) in letterProgresses.withIndex()) {
                    val c = norm[idx]
                    val proxWeight = anchor.nearbyChars[c] ?: 0f
                    if (proxWeight <= 0f) continue
                    val progressDelta = abs(anchor.progress - lp)
                    if (progressDelta <= 0.34f) {
                        val timeWeight = 1f - (progressDelta / 0.34f) * 0.55f
                        val w = proxWeight * timeWeight
                        if (w > bestMatchWeight) bestMatchWeight = w
                    }
                    if (anchor.isDwell && idx > 0 && norm[idx] == norm[idx - 1] && proxWeight >= 0.45f) {
                        matchedDwellForRepeat = true
                    }
                }

                if (anchor.isCorner) {
                    if (bestMatchWeight > 0.25f) {
                        anchorScore += 1.35f * bestMatchWeight * anchor.strength
                    } else {
                        anchorScore -= 0.95f * anchor.strength
                    }
                } else if (anchor.isDwell && bestMatchWeight > 0.30f) {
                    anchorScore += 0.90f * bestMatchWeight
                }
            }

            if (hasRepeatedLetter) {
                anchorScore += if (matchedDwellForRepeat) 0.85f else -0.22f
            }
        }

        // 4. Path Length Ratio Penalty (guards short words on long paths & vice-versa)
        var lengthPenalty = 0f
        if (idealLength > avgKeyWidth * 0.4f) {
            val ratio = idealLength / totalUserLength
            if (ratio < 0.55f) {
                lengthPenalty = (0.55f - ratio) * 2.8f
            } else if (ratio > 1.55f) {
                lengthPenalty = (ratio - 1.55f) * 2.4f
            }
        } else if (totalUserLength > avgKeyWidth * 2.8f && norm.length <= 3) {
            lengthPenalty = 1.6f
        }

        // 5. Language Model + Evolutionary User Adaptation
        val freqBonus = ln((cand.freq + 2).toFloat()) * 0.72f
        val rareNoisePenalty = if (cand.freq <= 15) -1.35f else 0f

        var contextBonus = 0f
        if (!previousWord.isNullOrEmpty()) {
            val prevLower = previousWord.lowercase()
            val expected = bigramNextWordMap[prevLower]
            if (expected != null && expected.any { it.equals(cand.word, ignoreCase = true) }) {
                contextBonus += 1.75f
            }
            if (adaptationManager != null) {
                contextBonus += adaptationManager.getContextTransitionBoost(cand.word, prevLower, prevPrevWord?.lowercase())
            }
        }

        val personalWordBonus = adaptationManager?.getUserWordBoost(cand.word) ?: 0f

        // Prefer natural accented Portuguese word over unaccented homograph when both exist
        val accentBonus = if (TrieDictionary.hasAccents(cand.word)) 0.35f else 0f

        return -rmsLocationErr * 3.10f -
            rmsShapeErr * 1.45f -
            (startDist * 1.35f + endDist * 1.45f) -
            lengthPenalty +
            anchorScore +
            freqBonus +
            rareNoisePenalty +
            contextBonus +
            personalWordBonus +
            accentBonus
    }

    private fun computeLetterProgresses(norm: String, keyCenters: Map<Char, KeyCenter>): FloatArray {
        val result = FloatArray(norm.length)
        if (norm.length <= 1) return result

        val cumDist = FloatArray(norm.length)
        var total = 0f
        var prev = keyCenters[norm[0]]
        for (i in 1 until norm.length) {
            val cur = keyCenters[norm[i]]
            if (prev != null && cur != null && cur.char != prev.char) {
                total += hypot(cur.cx - prev.cx, cur.cy - prev.cy)
            }
            cumDist[i] = total
            if (cur != null) prev = cur
        }

        if (total <= 1f) {
            for (i in norm.indices) result[i] = i.toFloat() / max(1, norm.length - 1)
        } else {
            for (i in norm.indices) result[i] = cumDist[i] / total
        }
        return result
    }

    private fun extractAnchors(
        arcPath: List<TrajectoryPoint>,
        keyCenters: Map<Char, KeyCenter>,
        avgKeyWidth: Float,
        avgKeyHeight: Float
    ): List<AnchorFeature> {
        val features = mutableListOf<AnchorFeature>()
        if (arcPath.size < 5) return features

        val step = max(1, arcPath.size / 20)
        val radiusSq = (avgKeyWidth * 1.25f).let { it * it }
        val sigma = max(avgKeyWidth, avgKeyHeight) * 0.68f
        val lastIdx = arcPath.size - 1

        // Compute average velocity
        val totalDt = max(1L, arcPath.last().time - arcPath.first().time)
        var totalDist = 0f
        for (i in 0 until lastIdx) {
            totalDist += hypot(arcPath[i + 1].x - arcPath[i].x, arcPath[i + 1].y - arcPath[i].y)
        }
        val avgSpeed = totalDist / totalDt

        var lastAnchorIdx = -10
        for (i in step until arcPath.size - step) {
            val pPrev = arcPath[i - step]
            val pCurr = arcPath[i]
            val pNext = arcPath[i + step]

            val v1x = pCurr.x - pPrev.x
            val v1y = pCurr.y - pPrev.y
            val v2x = pNext.x - pCurr.x
            val v2y = pNext.y - pCurr.y
            val len1 = hypot(v1x, v1y)
            val len2 = hypot(v2x, v2y)
            if (len1 < 3f || len2 < 3f) continue

            val dt = max(1L, pNext.time - pPrev.time)
            val localSpeed = (len1 + len2) / dt
            val isDwell = (localSpeed < 0.38f || (avgSpeed > 0.25f && localSpeed < avgSpeed * 0.42f)) &&
                (len1 + len2) < avgKeyWidth * 1.15f

            val dot = ((v1x * v2x + v1y * v2y) / (len1 * len2)).coerceIn(-1f, 1f)
            val angle = acos(dot)
            val isCorner = angle > 0.66f // ~38 degrees

            if (!isCorner && !isDwell) continue
            if (i - lastAnchorIdx < max(2, step)) continue

            val nearby = HashMap<Char, Float>(4)
            for ((char, center) in keyCenters) {
                val dSq = distSq(pCurr.x, pCurr.y, center.cx, center.cy)
                if (dSq <= radiusSq) {
                    val g = gaussianScore(dSq, sigma)
                    if (g > 0.15f) nearby[char] = g
                }
            }
            if (nearby.isEmpty()) continue

            lastAnchorIdx = i
            val strength = if (isCorner) (angle / 2.2f).coerceIn(0.6f, 1.5f) else 0.9f
            features.add(
                AnchorFeature(
                    progress = i.toFloat() / lastIdx,
                    x = pCurr.x,
                    y = pCurr.y,
                    isCorner = isCorner,
                    isDwell = isDwell,
                    strength = strength,
                    nearbyChars = nearby
                )
            )
        }
        return features
    }

    private fun smoothTrajectory(raw: List<TrajectoryPoint>): List<TrajectoryPoint> {
        if (raw.size <= 3) return raw
        val out = ArrayList<TrajectoryPoint>(raw.size)
        out.add(raw.first())
        for (i in 1 until raw.size - 1) {
            val p = raw[i - 1]
            val c = raw[i]
            val n = raw[i + 1]
            out.add(
                TrajectoryPoint(
                    x = p.x * 0.22f + c.x * 0.56f + n.x * 0.22f,
                    y = p.y * 0.22f + c.y * 0.56f + n.y * 0.22f,
                    time = c.time
                )
            )
        }
        out.add(raw.last())
        return out
    }

    private fun resampleBySpacing(
        raw: List<TrajectoryPoint>,
        spacing: Float,
        maxPoints: Int
    ): List<TrajectoryPoint> {
        if (raw.isEmpty()) return emptyList()
        val result = ArrayList<TrajectoryPoint>(min(raw.size, maxPoints))
        result.add(raw.first())
        val spacingSq = spacing * spacing
        var lastPt = raw.first()

        for (i in 1 until raw.size - 1) {
            if (result.size >= maxPoints - 1) break
            val pt = raw[i]
            if (distSq(pt.x, pt.y, lastPt.x, lastPt.y) >= spacingSq) {
                result.add(pt)
                lastPt = pt
            }
        }
        result.add(raw.last())
        return result
    }

    private fun resampleFixedCount(points: List<TrajectoryPoint>, count: Int): List<TrajectoryPoint> {
        if (points.isEmpty()) return emptyList()
        if (points.size == 1) return List(count) { points[0] }

        val cumLen = FloatArray(points.size)
        var total = 0f
        for (i in 1 until points.size) {
            total += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
            cumLen[i] = total
        }

        if (total <= 0.001f) {
            return List(count) { points[0] }
        }

        val out = ArrayList<TrajectoryPoint>(count)
        var segIdx = 0
        for (k in 0 until count) {
            val target = (total * k) / (count - 1)
            while (segIdx < points.size - 2 && cumLen[segIdx + 1] < target) {
                segIdx++
            }
            val segStart = cumLen[segIdx]
            val segEnd = cumLen[segIdx + 1]
            val segSpan = (segEnd - segStart).coerceAtLeast(0.0001f)
            val t = ((target - segStart) / segSpan).coerceIn(0f, 1f)
            val a = points[segIdx]
            val b = points[segIdx + 1]
            out.add(
                TrajectoryPoint(
                    x = a.x + (b.x - a.x) * t,
                    y = a.y + (b.y - a.y) * t,
                    time = a.time + ((b.time - a.time) * t).toLong()
                )
            )
        }
        return out
    }

    private fun normalizeShape(points: List<TrajectoryPoint>): FloatArray {
        val n = points.size
        val out = FloatArray(n * 2)
        if (n == 0) return out

        var meanX = 0f
        var meanY = 0f
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE

        for (p in points) {
            meanX += p.x
            meanY += p.y
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        meanX /= n
        meanY /= n

        val scale = max(maxX - minX, maxY - minY).coerceAtLeast(1f)
        for (i in 0 until n) {
            out[i * 2] = (points[i].x - meanX) / scale
            out[i * 2 + 1] = (points[i].y - meanY) / scale
        }
        return out
    }

    private fun gaussianScore(distSq: Float, sigma: Float): Float {
        val denom = 2f * sigma * sigma
        return exp(-distSq / denom)
    }

    private fun distSq(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x1 - x2
        val dy = y1 - y2
        return dx * dx + dy * dy
    }

    companion object {
        private const val TEMPLATE_SAMPLE_COUNT = 32
        private const val BEAM_WIDTH = 90
        private const val MAX_WORD_LEN = 18
    }
}
