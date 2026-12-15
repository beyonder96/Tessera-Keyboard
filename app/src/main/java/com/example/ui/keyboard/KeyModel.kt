package com.example.ui.keyboard

import android.graphics.RectF

sealed class KeyAction {
    data class CharKey(val char: String) : KeyAction()
    object Shift : KeyAction()
    object Backspace : KeyAction()
    object ModeSymbol : KeyAction()
    object ModeExtendedSymbol : KeyAction()
    object Space : KeyAction()
    object Enter : KeyAction()
}

enum class KeyboardLayoutMode {
    ALPHA,
    SYMBOLS,
    EXTENDED_SYMBOLS
}

data class KeyCell(
    val action: KeyAction,
    var primaryLabel: String,
    val secondaryHint: String? = null,
    val accents: List<String> = emptyList(),
    val logicalRect: RectF = RectF(),
    val visualRect: RectF = RectF(),
    val isActionKey: Boolean = false,
    var isPressed: Boolean = false,
    var pressProgress: Float = 0f,
    val isSpecialCommaKey: Boolean = false
) {
    val centerX: Float get() = (logicalRect.left + logicalRect.right) * 0.5f
    val centerY: Float get() = (logicalRect.top + logicalRect.bottom) * 0.5f
    val width: Float get() = logicalRect.right - logicalRect.left
    val height: Float get() = logicalRect.bottom - logicalRect.top
}

data class KeyboardPalette(
    val bgColor: Int,
    val keyBgColor: Int,
    val actionKeyBgColor: Int,
    val specularBorderColor: Int,
    val shadowColor: Int,
    val textColor: Int,
    val inactiveTextColor: Int,
    val glowColor: Int,
    val calloutBgColor: Int,
    val calloutTextColor: Int,
    val calloutAccentColor: Int
)
