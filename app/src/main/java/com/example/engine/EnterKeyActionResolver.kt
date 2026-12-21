package com.example.engine

import android.view.inputmethod.EditorInfo

enum class EnterBehaviorMode(val prefValue: String) {
    AUTO("auto"),
    SEND_FIRST("send_first"),
    NEWLINE_FIRST("newline_first");

    companion object {
        fun fromPref(value: String?, legacyEnterNewline: Boolean = false): EnterBehaviorMode {
            return when (value) {
                AUTO.prefValue -> AUTO
                SEND_FIRST.prefValue -> SEND_FIRST
                NEWLINE_FIRST.prefValue -> NEWLINE_FIRST
                else -> if (legacyEnterNewline) NEWLINE_FIRST else AUTO
            }
        }
    }
}

data class EnterResolution(
    val tapIsNewline: Boolean,
    val longPressIsNewline: Boolean,
    val effectiveAction: Int,
    val hasExplicitAction: Boolean
)

object EnterKeyActionResolver {

    fun resolve(info: EditorInfo?, mode: EnterBehaviorMode): EnterResolution {
        if (info == null) {
            return EnterResolution(
                tapIsNewline = mode == EnterBehaviorMode.NEWLINE_FIRST,
                longPressIsNewline = mode != EnterBehaviorMode.NEWLINE_FIRST,
                effectiveAction = EditorInfo.IME_ACTION_NONE,
                hasExplicitAction = false
            )
        }
        return resolve(
            inputType = info.inputType,
            imeOptions = info.imeOptions,
            actionId = info.actionId,
            mode = mode
        )
    }

    fun resolve(
        inputType: Int,
        imeOptions: Int,
        actionId: Int,
        mode: EnterBehaviorMode
    ): EnterResolution {
        val actionMasked = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val hasExplicitAction = actionId != 0 ||
            (actionMasked != EditorInfo.IME_ACTION_NONE && actionMasked != EditorInfo.IME_ACTION_UNSPECIFIED)

        val isTextClass = (inputType and EditorInfo.TYPE_MASK_CLASS) == EditorInfo.TYPE_CLASS_TEXT
        val variation = inputType and EditorInfo.TYPE_MASK_VARIATION
        val isMultiLine = isTextClass && (
            (inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) != 0 ||
                (inputType and EditorInfo.TYPE_TEXT_FLAG_IME_MULTI_LINE) != 0 ||
                variation == EditorInfo.TYPE_TEXT_VARIATION_LONG_MESSAGE
            )

        val tapIsNewline = when (mode) {
            EnterBehaviorMode.NEWLINE_FIRST -> true
            EnterBehaviorMode.SEND_FIRST -> noEnterAction && !hasExplicitAction
            EnterBehaviorMode.AUTO -> when {
                noEnterAction -> true
                !isMultiLine -> false
                hasExplicitAction -> false
                else -> true
            }
        }

        val longPressIsNewline = !tapIsNewline

        return EnterResolution(
            tapIsNewline = tapIsNewline,
            longPressIsNewline = longPressIsNewline,
            effectiveAction = actionMasked,
            hasExplicitAction = hasExplicitAction
        )
    }
}
