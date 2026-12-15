package com.example.engine

import com.example.ui.keyboard.KeyAction
import com.example.ui.keyboard.KeyCell
import kotlin.math.abs
import kotlin.math.min

object SpatialHitboxResolver {

    data class HitboxCandidate(
        val logicalLeft: Float,
        val logicalTop: Float,
        val logicalRight: Float,
        val logicalBottom: Float,
        val visualLeft: Float,
        val visualTop: Float,
        val visualRight: Float,
        val visualBottom: Float,
        val isSpace: Boolean = false,
        val charValue: String? = null
    )

    fun resolveKey(
        x: Float,
        y: Float,
        keys: List<KeyCell>,
        validNextCharsMask: Int = 0,
        isAdaptiveEnabled: Boolean = true,
        protectSpaceFromPunctuation: Boolean = false
    ): KeyCell? {
        if (keys.isEmpty()) return null

        val specs = ArrayList<HitboxCandidate>(keys.size)
        for (k in keys) {
            val l = k.logicalRect
            val v = k.visualRect
            specs.add(
                HitboxCandidate(
                    logicalLeft = l.left,
                    logicalTop = l.top,
                    logicalRight = l.right,
                    logicalBottom = l.bottom,
                    visualLeft = v.left,
                    visualTop = v.top,
                    visualRight = v.right,
                    visualBottom = v.bottom,
                    isSpace = k.action is KeyAction.Space,
                    charValue = (k.action as? KeyAction.CharKey)?.char
                )
            )
        }

        val idx = resolveCandidateIndex(
            x = x,
            y = y,
            candidates = specs,
            validNextCharsMask = validNextCharsMask,
            isAdaptiveEnabled = isAdaptiveEnabled,
            protectSpaceFromPunctuation = protectSpaceFromPunctuation
        )
        return if (idx in keys.indices) keys[idx] else null
    }

    fun resolveCandidateIndex(
        x: Float,
        y: Float,
        candidates: List<HitboxCandidate>,
        validNextCharsMask: Int = 0,
        isAdaptiveEnabled: Boolean = true,
        protectSpaceFromPunctuation: Boolean = false
    ): Int {
        if (candidates.isEmpty()) return -1

        // 1. Direct hit on unambiguous inner core of any key.
        // Wide keys (especially Spacebar) cap horizontal core margin so their outer regions
        // are never pushed into Voronoi contention against narrow neighbors like '.' or ','.
        for (i in candidates.indices) {
            val c = candidates[i]
            val w = c.visualRight - c.visualLeft
            val h = c.visualBottom - c.visualTop
            if (w <= 0f || h <= 0f) continue

            if (x >= c.visualLeft && x <= c.visualRight && y >= c.visualTop && y <= c.visualBottom) {
                val leftMarginX: Float
                val rightMarginX: Float
                when {
                    c.isSpace -> {
                        // Entire visual surface of the Spacebar is an unambiguous Space hit
                        leftMarginX = 0f
                        rightMarginX = 0f
                    }
                    protectSpaceFromPunctuation && c.charValue == "." -> {
                        // Gboard-style mid-word guard: left 28% of '.' yields to boundary arbitration with Space
                        leftMarginX = w * 0.28f
                        rightMarginX = min(w * 0.15f, h * 0.15f)
                    }
                    protectSpaceFromPunctuation && c.charValue == "," -> {
                        leftMarginX = min(w * 0.15f, h * 0.15f)
                        rightMarginX = w * 0.24f
                    }
                    else -> {
                        val stdMarginX = min(w * 0.15f, h * 0.15f)
                        leftMarginX = stdMarginX
                        rightMarginX = stdMarginX
                    }
                }

                val coreMarginY = if (c.isSpace) h * 0.08f else h * 0.15f
                if (x >= c.visualLeft + leftMarginX && x <= c.visualRight - rightMarginX &&
                    y >= c.visualTop + coreMarginY && y <= c.visualBottom - coreMarginY
                ) {
                    return i
                }
            }
        }

        // 2. Boundary or Margin zone: resolve with Width-Fair Spine Distance + Trie/Space Bias.
        // Using a uniform edge inset (stdHalfInset) ensures wide keys (Space, Shift, Enter, Backspace)
        // tie fairly at their actual logical seam instead of pulling the boundary toward their far center.
        var minKeyWidth = Float.MAX_VALUE
        for (c in candidates) {
            val kw = c.logicalRight - c.logicalLeft
            if (kw > 1f && kw < minKeyWidth) {
                minKeyWidth = kw
            }
        }
        val stdHalfInset = if (minKeyWidth < Float.MAX_VALUE) minKeyWidth * 0.5f else 24f

        var bestIndex = -1
        var minEffectiveDistSq = Float.MAX_VALUE

        for (i in candidates.indices) {
            val c = candidates[i]
            val kw = (c.logicalRight - c.logicalLeft).coerceAtLeast(1f)
            val kh = (c.logicalBottom - c.logicalTop).coerceAtLeast(1f)
            val halfInset = min(kw * 0.5f, stdHalfInset)
            val anchorX = x.coerceIn(c.logicalLeft + halfInset, c.logicalRight - halfInset)
            val cy = (c.logicalTop + c.logicalBottom) * 0.5f

            val dx = x - anchorX
            val dy = y - cy
            val rawDistSq = dx * dx + dy * dy

            var weightFactor = 1.0f
            if (isAdaptiveEnabled && validNextCharsMask != 0 && c.charValue != null) {
                val ch = c.charValue.lowercase().firstOrNull()
                if (ch != null && ch in 'a'..'z') {
                    val bit = 1 shl (ch - 'a')
                    if ((validNextCharsMask and bit) != 0) {
                        // 16% distance reduction in Euclidean space = (0.84)^2 in squared space ~ 0.7056
                        weightFactor = 0.7056f
                    }
                }
            }

            // Mid-word Spacebar protection (active while composing a word in normal text fields):
            // favors Space over adjacent '.' and ',' in the seam and edge zone.
            if (protectSpaceFromPunctuation) {
                when {
                    c.isSpace -> weightFactor *= 0.52f
                    c.charValue == "." || c.charValue == "," -> weightFactor *= 1.90f
                }
            }

            // Clamping penalty: prevent vertical row jumps across far distances
            val verticalDistRatio = abs(dy) / kh
            val verticalPenalty = if (verticalDistRatio > 0.85f) 1.8f else 1.0f

            val effectiveDistSq = rawDistSq * weightFactor * verticalPenalty
            if (effectiveDistSq < minEffectiveDistSq) {
                minEffectiveDistSq = effectiveDistSq
                bestIndex = i
            }
        }

        return bestIndex
    }
}
