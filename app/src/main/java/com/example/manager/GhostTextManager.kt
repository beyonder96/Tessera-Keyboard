package com.example.manager

import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

data class AcceptedGhostResult(
    val fullWord: String,
    val suffix: String,
    val typedPrefix: String
)

/**
 * Manages optional inline Ghost Typing predictions.
 * Renders the predicted continuation in subtle translucent gray right after the cursor
 * and cleans it atomically before any regular edit, space, backspace, enter, or selection move.
 */
class GhostTextManager {

    @Volatile
    var isEnabled: Boolean = false

    var currentGhostText: String? = null
        private set

    var activeFullWord: String? = null
        private set

    private var activeTypedPrefix: String? = null
    private var isInlineInjected: Boolean = false
    private var isRestrictedContext: Boolean = false

    fun hasActiveGhost(): Boolean = isEnabled && !isRestrictedContext && !currentGhostText.isNullOrEmpty()

    fun onStartInput(editorInfo: EditorInfo?) {
        if (editorInfo == null) {
            isRestrictedContext = false
            resetState()
            return
        }
        val inputClass = editorInfo.inputType and EditorInfo.TYPE_MASK_CLASS
        val variation = editorInfo.inputType and EditorInfo.TYPE_MASK_VARIATION
        val noPersonalized = (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

        isRestrictedContext = noPersonalized ||
            inputClass == EditorInfo.TYPE_CLASS_NUMBER ||
            inputClass == EditorInfo.TYPE_CLASS_PHONE ||
            inputClass == EditorInfo.TYPE_CLASS_DATETIME ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_URI
        resetState()
    }

    fun updateGhostText(
        ic: InputConnection?,
        lastWord: String,
        topPrediction: String,
        onLocalEdit: (Int) -> Unit = {}
    ) {
        if (!isEnabled || isRestrictedContext) {
            stripInlineGhost(ic, onLocalEdit)
            return
        }

        if (lastWord.length >= 2 &&
            topPrediction.startsWith(lastWord, ignoreCase = true) &&
            topPrediction.length - lastWord.length >= 2
        ) {
            val suffix = topPrediction.substring(lastWord.length)
            if (currentGhostText == suffix && activeFullWord.equals(topPrediction, ignoreCase = true) && isInlineInjected) {
                return
            }

            stripInlineGhost(ic, onLocalEdit)
            currentGhostText = suffix
            activeFullWord = topPrediction
            activeTypedPrefix = lastWord

            if (ic != null) {
                injectInlineGhost(ic, suffix, onLocalEdit)
            }
        } else {
            stripInlineGhost(ic, onLocalEdit)
        }
    }

    private fun injectInlineGhost(ic: InputConnection, suffix: String, onLocalEdit: (Int) -> Unit) {
        try {
            val selected = ic.getSelectedText(0)
            if (!selected.isNullOrEmpty()) return

            val after = ic.getTextAfterCursor(4, 0)?.toString() ?: ""
            if (after.isNotEmpty() && !after[0].isWhitespace() && after[0] !in charArrayOf('\n', '.', ',', '!', '?', ';', ':')) {
                return
            }

            val cursorPos = resolveAbsoluteCursorPos(ic) ?: return
            val spannable = SpannableString(suffix).apply {
                setSpan(
                    ForegroundColorSpan(GHOST_GRAY_COLOR),
                    0,
                    suffix.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }

            ic.beginBatchEdit()
            onLocalEdit(2)
            ic.commitText(spannable, 1)
            ic.setSelection(cursorPos, cursorPos)
            ic.endBatchEdit()
            isInlineInjected = true
        } catch (_: Throwable) {
            isInlineInjected = false
        }
    }

    private fun resolveAbsoluteCursorPos(ic: InputConnection): Int? {
        val extracted = try {
            ic.getExtractedText(ExtractedTextRequest(), 0)
        } catch (_: Throwable) {
            null
        }
        if (extracted != null && extracted.selectionStart >= 0 && extracted.selectionStart == extracted.selectionEnd) {
            return extracted.selectionStart
        }
        val before = ic.getTextBeforeCursor(4000, 0) ?: return null
        if (before.length >= 4000) return null
        return before.length
    }

    fun stripInlineGhost(ic: InputConnection?, onLocalEdit: (Int) -> Unit = {}) {
        val suffix = currentGhostText
        val wasInjected = isInlineInjected
        resetState()

        if (ic == null || !wasInjected || suffix.isNullOrEmpty()) return
        try {
            val after = ic.getTextAfterCursor(suffix.length + 2, 0)?.toString() ?: ""
            if (after.startsWith(suffix)) {
                onLocalEdit(1)
                ic.deleteSurroundingText(0, suffix.length)
            }
        } catch (_: Throwable) {}
    }

    fun acceptGhostText(ic: InputConnection?, onLocalEdit: (Int) -> Unit = {}): AcceptedGhostResult? {
        val suffix = currentGhostText ?: return null
        val fullWord = activeFullWord ?: return null
        val typed = activeTypedPrefix ?: ""
        if (!isEnabled || isRestrictedContext || suffix.isEmpty()) return null

        val wasInjected = isInlineInjected
        resetState()

        if (ic != null) {
            ic.beginBatchEdit()
            if (wasInjected) {
                val after = ic.getTextAfterCursor(suffix.length + 2, 0)?.toString() ?: ""
                if (after.startsWith(suffix)) {
                    onLocalEdit(1)
                    ic.deleteSurroundingText(0, suffix.length)
                }
            }
            onLocalEdit(1)
            ic.commitText("$suffix ", 1)
            ic.endBatchEdit()
        }

        return AcceptedGhostResult(
            fullWord = fullWord,
            suffix = suffix,
            typedPrefix = typed
        )
    }

    fun onSpaceClicked(ic: InputConnection?): Boolean {
        stripInlineGhost(ic)
        return false
    }

    fun clearGhostText(ic: InputConnection?, onLocalEdit: (Int) -> Unit = {}) {
        stripInlineGhost(ic, onLocalEdit)
    }

    private fun resetState() {
        currentGhostText = null
        activeFullWord = null
        activeTypedPrefix = null
        isInlineInjected = false
    }

    companion object {
        private const val GHOST_GRAY_COLOR = 0x8794A3B8.toInt()
    }
}
