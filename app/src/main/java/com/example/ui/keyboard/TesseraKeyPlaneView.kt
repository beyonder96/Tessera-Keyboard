package com.example.ui.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.content.ContextCompat
import com.example.R
import com.example.engine.SpatialHitboxResolver
import com.example.engine.TrajectoryPoint
import kotlin.math.abs
import kotlin.math.hypot

class TesseraKeyPlaneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface KeyPlaneListener {
        fun onChar(char: String)
        fun onBackspace()
        fun onBackspaceWordDelete()
        fun onBackspaceSwipeRestore()
        fun onBackspaceSwipeCommit()
        fun onSpace()
        fun onEnter()
        fun onEnterLongPress() {}
        fun onShiftClick(isDoubleClick: Boolean)
        fun onModeToggle()
        fun onExtendedModeToggle()
        fun onFlickUp(char: String)
        fun onSpaceTrackpad(deltaSteps: Int, isSelecting: Boolean)
        fun onAcceptGhostText() {}
        fun onGlideStart(x: Float, y: Float)
        fun onGlideStartPath(points: List<TrajectoryPoint>) {
            if (points.isNotEmpty()) {
                onGlideStart(points[0].x, points[0].y)
                for (i in 1 until points.size) {
                    onGlideMove(points[i].x, points[i].y, points[i].time)
                }
            }
        }
        fun onGlideMove(x: Float, y: Float, time: Long)
        fun onGlideEnd()
        fun onKeyTouchDown(isSpecialKey: Boolean)
        fun onCharTapOffset(char: Char, dxRatio: Float, dyRatio: Float) {}
        fun onAccentSelectedTick()
        fun onOpenEmoji()
        fun onSwipeDownHide()
        fun onKeyPreviewShow(label: String, visualRect: RectF)
        fun onKeyPreviewHide()
    }

    var listener: KeyPlaneListener? = null

    var layoutMode = KeyboardLayoutMode.ALPHA
        set(value) {
            if (field != value) {
                field = value
                rebuildLayout()
                invalidate()
            }
        }

    var isShifted = false
        set(value) {
            if (field != value) {
                field = value
                updateLabels()
                invalidate()
            }
        }

    var isCapsLock = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var showNumberRow = false
        set(value) {
            if (field != value) {
                field = value
                rebuildLayout()
                requestLayout()
            }
        }

    var useAbnt2Layout = false
        set(value) {
            if (field != value) {
                field = value
                rebuildLayout()
                invalidate()
            }
        }

    var commaOverrideChar: String? = null
        set(value) {
            if (field != value) {
                field = value
                rebuildLayout()
                invalidate()
            }
        }

    var showKeyHints = true
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var keyShape = "squircle" // "squircle", "pill", "borderless"
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var keyboardScale = 1.0f
        set(value) {
            val safe = if (value.isNaN() || value.isInfinite()) 1.0f else value.coerceIn(0.6f, 1.4f)
            if (field != safe) {
                field = safe
                rebuildLayout()
                requestLayout()
            }
        }

    var isGlideEnabled = true
    var isFlickAccentsEnabled = true
    var isSwipeDownHideEnabled = true
    var isAdaptiveHitboxesEnabled = true
    var showKeyPopup = true
    var validNextCharsMask = 0
    var isComposingWord = false

    var showPeriodKey: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                rebuildLayout()
                invalidate()
            }
        }

    var preferEnterNewline: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var hasActiveGhostText: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                spaceKeyCell?.primaryLabel = if (value) "$spaceLabel  →" else spaceLabel
                invalidate()
            }
        }

    var enterActionType: Int = EditorInfo.IME_ACTION_NONE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var spaceLabel: String = "Tessera"
        set(value) {
            if (field != value) {
                field = value
                spaceKeyCell?.primaryLabel = if (hasActiveGhostText) "$value  →" else value
                invalidate()
            }
        }

    private var palette: KeyboardPalette = DynamicThemeResolver.resolve(context, "Dark")

    fun setPalette(newPalette: KeyboardPalette) {
        this.palette = newPalette
        updatePaintColors()
        invalidate()
    }

    private var cachedKeyBoundsMap: Map<Char, android.graphics.Rect> = emptyMap()

    fun getKeyBoundsMap(): Map<Char, android.graphics.Rect> {
        if (cachedKeyBoundsMap.isNotEmpty()) return cachedKeyBoundsMap
        val map = mutableMapOf<Char, android.graphics.Rect>()
        for (k in allKeys) {
            val charStr = (k.action as? KeyAction.CharKey)?.char ?: continue
            if (charStr.isNotEmpty() && charStr.length == 1 && charStr[0].isLetter()) {
                val c = charStr[0].lowercaseChar()
                map[c] = android.graphics.Rect(
                    k.visualRect.left.toInt(),
                    k.visualRect.top.toInt(),
                    k.visualRect.right.toInt(),
                    k.visualRect.bottom.toInt()
                )
            }
        }
        cachedKeyBoundsMap = map
        return map
    }

    private val allKeys = mutableListOf<KeyCell>()
    private val rowKeys = mutableListOf<MutableList<KeyCell>>()
    private var enterKeyCell: KeyCell? = null
    private var spaceKeyCell: KeyCell? = null

    // Vector drawables for organic action keys (pre-loaded, zero allocations in onDraw)
    private val shiftDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_shift)?.mutate()
    private val backspaceDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_backspace_line)?.mutate()
        ?: ContextCompat.getDrawable(context, R.drawable.ic_backspace)?.mutate()
    private val enterDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_enter_line)?.mutate()
    private val searchDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_search_line)?.mutate()
    private val sendDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_send_line)?.mutate()
    private val nextDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_next_line)?.mutate()
    private val doneDrawable: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_done_line)?.mutate()

    // Drawing paints (pre-allocated)
    private val keyBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val keyPressedBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val actionKeyBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val enterAccentBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val specularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val actionTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val spaceLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val calloutBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val calloutBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val calloutHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val calloutTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val capsIndicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val tempRect = RectF()
    private val tempPath = Path()
    private val fontMetrics = Paint.FontMetrics()
    private val density = resources.displayMetrics.density
    private val mainHandler = Handler(Looper.getMainLooper())

    // Accent / Domain Callout State
    private var activeCalloutKey: KeyCell? = null
    private val calloutAccents = mutableListOf<String>()
    private var activeAccentIndex = -1
    private val calloutRect = RectF()
    private val calloutItemRects = mutableListOf<RectF>()

    private class PointerSession(
        val pointerId: Int,
        var downX: Float,
        var downY: Float,
        var currentX: Float,
        var currentY: Float,
        var downTime: Long,
        var currentKey: KeyCell?,
        var isGlide: Boolean = false,
        var isSpaceSlide: Boolean = false,
        var isSpaceTrackpadEngaged: Boolean = false,
        var isSpaceGhostCandidate: Boolean = false,
        var lastSpaceX: Float = 0f,
        var isBackspaceSwipe: Boolean = false,
        var lastBackspaceX: Float = 0f,
        var isLongPressActive: Boolean = false,
        var isDismissed: Boolean = false,
        var longPressRunnable: Runnable? = null,
        var repeatRunnable: Runnable? = null,
        val preGlidePoints: ArrayList<TrajectoryPoint> = ArrayList(16)
    )

    private val activeSessions = SparseArray<PointerSession>()
    private var lastShiftPressTime = 0L

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        updatePaintColors()
    }

    fun setTheme(themeName: String) {
        palette = DynamicThemeResolver.resolve(context, themeName)
        updatePaintColors()
        invalidate()
    }

    private fun updatePaintColors() {
        keyBgPaint.color = palette.keyBgColor
        keyPressedBgPaint.color = blendColor(palette.keyBgColor, palette.calloutAccentColor, 0.22f)
        actionKeyBgPaint.color = palette.actionKeyBgColor
        enterAccentBgPaint.color = blendColor(palette.actionKeyBgColor, palette.calloutAccentColor, 0.28f)
        specularPaint.color = palette.specularBorderColor
        shadowPaint.color = palette.shadowColor
        textPaint.color = palette.textColor
        actionTextPaint.color = palette.textColor
        hintPaint.color = palette.inactiveTextColor
        spaceLabelPaint.color = palette.inactiveTextColor
        calloutBgPaint.color = palette.calloutBgColor
        calloutBorderPaint.color = palette.specularBorderColor
        calloutBorderPaint.strokeWidth = 1f * density
        calloutHighlightPaint.color = palette.calloutAccentColor
        calloutTextPaint.color = palette.calloutTextColor
        capsIndicatorPaint.color = palette.calloutAccentColor
    }

    private fun blendColor(base: Int, overlay: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val a = (Color.alpha(base) * inv + Color.alpha(overlay) * ratio).toInt().coerceIn(0, 255)
        val r = (Color.red(base) * inv + Color.red(overlay) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(base) * inv + Color.green(overlay) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(base) * inv + Color.blue(overlay) * ratio).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val rowCount = if (showNumberRow) 5 else 4
        val baseRowDp = if (showNumberRow) 46f else 51f
        val rowHeight = (baseRowDp * density * keyboardScale).toInt()
        val totalHeight = rowHeight * rowCount + (6 * density).toInt()
        setMeasuredDimension(width, resolveSize(totalHeight, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildLayout()
    }

    private fun rebuildLayout() {
        if (width <= 0 || height <= 0) return
        allKeys.clear()
        rowKeys.clear()
        cachedKeyBoundsMap = emptyMap()
        enterKeyCell = null
        spaceKeyCell = null

        val rowCount = if (showNumberRow) 5 else 4
        val availableHeight = height.toFloat()
        val rowHeight = availableHeight / rowCount
        val totalWidth = width.toFloat()
        val keyMarginX = 2.6f * density
        val keyMarginY = 3.2f * density

        var currentRowIdx = 0

        // 1. Optional Number Row
        if (showNumberRow) {
            val numRow = mutableListOf<KeyCell>()
            val numCols = 10
            val keyWidth = totalWidth / numCols
            val top = currentRowIdx * rowHeight
            val bottom = top + rowHeight

            val numKeys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
            for (i in 0 until numCols) {
                val left = i * keyWidth
                val right = left + keyWidth
                val logical = RectF(left, top, right, bottom)
                val visual = RectF(left + keyMarginX, top + keyMarginY, right - keyMarginX, bottom - keyMarginY)
                val cell = KeyCell(
                    action = KeyAction.CharKey(numKeys[i]),
                    primaryLabel = numKeys[i],
                    logicalRect = logical,
                    visualRect = visual,
                    isActionKey = false
                )
                numRow.add(cell)
                allKeys.add(cell)
            }
            rowKeys.add(numRow)
            currentRowIdx++
        }

        // 2. Row 1
        val r1 = mutableListOf<KeyCell>()
        val (row1Chars, row1Hints) = when (layoutMode) {
            KeyboardLayoutMode.ALPHA -> Pair(
                listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
            )
            KeyboardLayoutMode.SYMBOLS -> Pair(
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
                null
            )
            KeyboardLayoutMode.EXTENDED_SYMBOLS -> Pair(
                listOf("~", "\\", "|", "^", "=", "{", "}", "[", "]", "°"),
                null
            )
        }

        val r1Width = totalWidth / row1Chars.size
        var rTop = currentRowIdx * rowHeight
        var rBottom = rTop + rowHeight

        for (i in row1Chars.indices) {
            val left = i * r1Width
            val right = left + r1Width
            val logical = RectF(left, rTop, right, rBottom)
            val visual = RectF(left + keyMarginX, rTop + keyMarginY, right - keyMarginX, rBottom - keyMarginY)
            val char = row1Chars[i]
            val cell = KeyCell(
                action = KeyAction.CharKey(char),
                primaryLabel = if (isShifted && layoutMode == KeyboardLayoutMode.ALPHA) char.uppercase() else char,
                secondaryHint = if (layoutMode == KeyboardLayoutMode.ALPHA && !showNumberRow) row1Hints?.getOrNull(i) else null,
                accents = getAccentsForChar(char, row1Hints?.getOrNull(i)),
                logicalRect = logical,
                visualRect = visual,
                isActionKey = false
            )
            r1.add(cell)
            allKeys.add(cell)
        }
        rowKeys.add(r1)
        currentRowIdx++

        // 3. Row 2 (Clean QWERTY 9 keys by default, or ABNT2 10 keys with Ç)
        val r2 = mutableListOf<KeyCell>()
        val (row2Chars, row2Hints) = when (layoutMode) {
            KeyboardLayoutMode.ALPHA -> if (useAbnt2Layout) {
                Pair(
                    listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ç"),
                    listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "=")
                )
            } else {
                Pair(
                    listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
                    listOf("@", "#", "$", "%", "&", "*", "-", "+", "=")
                )
            }
            KeyboardLayoutMode.SYMBOLS -> Pair(
                listOf("@", "#", "$", "%", "&", "-", "+", "(", ")"),
                null
            )
            KeyboardLayoutMode.EXTENDED_SYMBOLS -> Pair(
                listOf("<", ">", "_", "€", "£", "¥", "•", "©", "®"),
                null
            )
        }

        rTop = currentRowIdx * rowHeight
        rBottom = rTop + rowHeight
        val r2Count = row2Chars.size
        val r2KeyWidth = totalWidth / 10f
        val r2StartOffset = if (r2Count == 9) (totalWidth - (r2KeyWidth * 9f)) / 2f else 0f

        for (i in row2Chars.indices) {
            val left = r2StartOffset + i * r2KeyWidth
            val right = left + r2KeyWidth
            val logicalLeft = if (i == 0) 0f else left
            val logicalRight = if (i == row2Chars.size - 1) totalWidth else right
            val logical = RectF(logicalLeft, rTop, logicalRight, rBottom)
            val visual = RectF(left + keyMarginX, rTop + keyMarginY, right - keyMarginX, rBottom - keyMarginY)
            val char = row2Chars[i]
            val hint = if (layoutMode == KeyboardLayoutMode.ALPHA) row2Hints?.getOrNull(i) else null
            val cell = KeyCell(
                action = KeyAction.CharKey(char),
                primaryLabel = if (isShifted && layoutMode == KeyboardLayoutMode.ALPHA) char.uppercase() else char,
                secondaryHint = hint,
                accents = getAccentsForChar(char, hint),
                logicalRect = logical,
                visualRect = visual,
                isActionKey = false
            )
            r2.add(cell)
            allKeys.add(cell)
        }
        rowKeys.add(r2)
        currentRowIdx++

        // 4. Row 3: Shift, Chars, Backspace
        val r3 = mutableListOf<KeyCell>()
        val (row3Chars, row3Hints) = when (layoutMode) {
            KeyboardLayoutMode.ALPHA -> Pair(
                listOf("z", "x", "c", "v", "b", "n", "m"),
                listOf("(", ")", "/", "\\", "'", "\"", "?")
            )
            KeyboardLayoutMode.SYMBOLS -> Pair(
                listOf("/", "*", "\"", "'", ":", ";", "!"),
                null
            )
            KeyboardLayoutMode.EXTENDED_SYMBOLS -> Pair(
                listOf("«", "»", "§", "`", "~", "™", "¿"),
                null
            )
        }

        rTop = currentRowIdx * rowHeight
        rBottom = rTop + rowHeight

        val sideWidth = totalWidth * 0.145f
        val midCols = row3Chars.size
        val midWidth = (totalWidth - sideWidth * 2f) / midCols

        val shiftLogical = RectF(0f, rTop, sideWidth, rBottom)
        val shiftVisual = RectF(keyMarginX, rTop + keyMarginY, sideWidth - keyMarginX, rBottom - keyMarginY)
        val shiftAction = when (layoutMode) {
            KeyboardLayoutMode.ALPHA -> KeyAction.Shift
            KeyboardLayoutMode.SYMBOLS -> KeyAction.ModeExtendedSymbol
            KeyboardLayoutMode.EXTENDED_SYMBOLS -> KeyAction.ModeSymbol
        }
        val shiftLabel = when (layoutMode) {
            KeyboardLayoutMode.ALPHA -> ""
            KeyboardLayoutMode.SYMBOLS -> "=\\<"
            KeyboardLayoutMode.EXTENDED_SYMBOLS -> "?123"
        }
        val shiftCell = KeyCell(
            action = shiftAction,
            primaryLabel = shiftLabel,
            logicalRect = shiftLogical,
            visualRect = shiftVisual,
            isActionKey = true
        )
        r3.add(shiftCell)
        allKeys.add(shiftCell)

        for (i in row3Chars.indices) {
            val left = sideWidth + i * midWidth
            val right = left + midWidth
            val logical = RectF(left, rTop, right, rBottom)
            val visual = RectF(left + keyMarginX, rTop + keyMarginY, right - keyMarginX, rBottom - keyMarginY)
            val char = row3Chars[i]
            val hint = if (layoutMode == KeyboardLayoutMode.ALPHA) row3Hints?.getOrNull(i) else null
            val cell = KeyCell(
                action = KeyAction.CharKey(char),
                primaryLabel = if (isShifted && layoutMode == KeyboardLayoutMode.ALPHA) char.uppercase() else char,
                secondaryHint = hint,
                accents = getAccentsForChar(char, hint),
                logicalRect = logical,
                visualRect = visual,
                isActionKey = false
            )
            r3.add(cell)
            allKeys.add(cell)
        }

        val bkLogical = RectF(totalWidth - sideWidth, rTop, totalWidth, rBottom)
        val bkVisual = RectF(totalWidth - sideWidth + keyMarginX, rTop + keyMarginY, totalWidth - keyMarginX, rBottom - keyMarginY)
        val bkCell = KeyCell(
            action = KeyAction.Backspace,
            primaryLabel = "",
            logicalRect = bkLogical,
            visualRect = bkVisual,
            isActionKey = true
        )
        r3.add(bkCell)
        allKeys.add(bkCell)
        rowKeys.add(r3)
        currentRowIdx++

        // 5. Row 4: Mode(123/ABC), Comma, Space, [Period], Enter — Gboard-aligned proportions
        val r4 = mutableListOf<KeyCell>()
        rTop = currentRowIdx * rowHeight
        rBottom = availableHeight

        val isPlainAlphaText = (layoutMode == KeyboardLayoutMode.ALPHA && commaOverrideChar == null)
        val includePeriodKey = !isPlainAlphaText || showPeriodKey

        val modeWidth = if (isPlainAlphaText) totalWidth * 0.130f else totalWidth * 0.135f
        val commaWidth = if (isPlainAlphaText) totalWidth * 0.085f else totalWidth * 0.095f
        val enterWidth = totalWidth * 0.145f // aligns vertically with Row 3 Backspace (14.5%)
        val periodWidth = when {
            !includePeriodKey -> 0f
            isPlainAlphaText -> totalWidth * 0.085f
            else -> totalWidth * 0.095f
        }
        val spaceWidth = totalWidth - (modeWidth + commaWidth + enterWidth + periodWidth)
        // Extra protective breathing room on the left of '.' assigned logically to Space
        val periodExtraGap = if (isPlainAlphaText && includePeriodKey) 1.8f * density else 0f

        var xAcc = 0f
        val modeLogical = RectF(xAcc, rTop, xAcc + modeWidth, rBottom)
        val modeVisual = RectF(xAcc + keyMarginX, rTop + keyMarginY, xAcc + modeWidth - keyMarginX, rBottom - keyMarginY)
        val modeCell = KeyCell(
            action = KeyAction.ModeSymbol,
            primaryLabel = if (layoutMode == KeyboardLayoutMode.ALPHA) "123" else "ABC",
            logicalRect = modeLogical,
            visualRect = modeVisual,
            isActionKey = true
        )
        r4.add(modeCell)
        allKeys.add(modeCell)
        xAcc += modeWidth

        val commaLogical = RectF(xAcc, rTop, xAcc + commaWidth, rBottom)
        val commaVisual = RectF(xAcc + keyMarginX, rTop + keyMarginY, xAcc + commaWidth - keyMarginX, rBottom - keyMarginY)
        val commaChar = if (layoutMode == KeyboardLayoutMode.ALPHA) (commaOverrideChar ?: ",") else "?"
        val commaCell = KeyCell(
            action = KeyAction.CharKey(commaChar),
            primaryLabel = commaChar,
            secondaryHint = if (layoutMode == KeyboardLayoutMode.ALPHA) "☺" else null,
            accents = emptyList(),
            logicalRect = commaLogical,
            visualRect = commaVisual,
            isActionKey = false,
            isSpecialCommaKey = (layoutMode == KeyboardLayoutMode.ALPHA)
        )
        r4.add(commaCell)
        allKeys.add(commaCell)
        xAcc += commaWidth

        val spaceLogical = RectF(xAcc, rTop, xAcc + spaceWidth + periodExtraGap, rBottom)
        val spaceVisual = RectF(xAcc + keyMarginX, rTop + keyMarginY, xAcc + spaceWidth - keyMarginX, rBottom - keyMarginY)
        val spaceCell = KeyCell(
            action = KeyAction.Space,
            primaryLabel = if (hasActiveGhostText) "$spaceLabel  →" else spaceLabel,
            logicalRect = spaceLogical,
            visualRect = spaceVisual,
            isActionKey = false
        )
        r4.add(spaceCell)
        allKeys.add(spaceCell)
        spaceKeyCell = spaceCell
        xAcc += spaceWidth

        if (includePeriodKey) {
            val periodLogical = RectF(xAcc + periodExtraGap, rTop, xAcc + periodWidth, rBottom)
            val periodVisual = RectF(
                xAcc + keyMarginX + periodExtraGap,
                rTop + keyMarginY,
                xAcc + periodWidth - keyMarginX,
                rBottom - keyMarginY
            )
            val periodChar = "."
            val periodCell = KeyCell(
                action = KeyAction.CharKey(periodChar),
                primaryLabel = periodChar,
                accents = listOf(".com", ".br", ".org", ".net", ".io", "/"),
                logicalRect = periodLogical,
                visualRect = periodVisual,
                isActionKey = false
            )
            r4.add(periodCell)
            allKeys.add(periodCell)
            xAcc += periodWidth
        }

        val enterLogical = RectF(xAcc, rTop, totalWidth, rBottom)
        val enterVisual = RectF(xAcc + keyMarginX, rTop + keyMarginY, totalWidth - keyMarginX, rBottom - keyMarginY)
        val enterCell = KeyCell(
            action = KeyAction.Enter,
            primaryLabel = "",
            logicalRect = enterLogical,
            visualRect = enterVisual,
            isActionKey = true
        )
        r4.add(enterCell)
        allKeys.add(enterCell)
        enterKeyCell = enterCell
        rowKeys.add(r4)
    }

    private fun updateLabels() {
        if (layoutMode != KeyboardLayoutMode.ALPHA) return
        for (key in allKeys) {
            if (key.action is KeyAction.CharKey && key.action.char.length == 1 && key.action.char.first().isLetter()) {
                key.primaryLabel = if (isShifted) key.action.char.uppercase() else key.action.char.lowercase()
            }
        }
    }

    private fun getAccentsForChar(char: String, hint: String?): List<String> {
        val lower = char.lowercase()
        val base = when (lower) {
            "a" -> listOf("á", "à", "ã", "â", "ä")
            "e" -> listOf("é", "è", "ê", "ë")
            "i" -> listOf("í", "ì", "î", "ï")
            "o" -> listOf("ó", "ò", "õ", "ô", "ö")
            "u" -> listOf("ú", "ù", "û", "ü")
            "c" -> listOf("ç")
            "n" -> listOf("ñ")
            "." -> listOf(".com", ".br", ".org", ".net", ".io", "/")
            else -> emptyList()
        }
        val mapped = if (isShifted && lower != ".") base.map { it.uppercase() } else base
        return if (hint != null && !showNumberRow && !mapped.contains(hint)) {
            mapped + hint
        } else if (hint != null && showNumberRow && !(hint.length == 1 && hint[0].isDigit()) && !mapped.contains(hint)) {
            mapped + hint
        } else {
            mapped
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionMasked = event.actionMasked
        val pointerIndex = event.actionIndex
        val pointerId = event.getPointerId(pointerIndex)

        when (actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(pointerIndex)
                val y = event.getY(pointerIndex)
                handlePointerDown(pointerId, x, y, event.eventTime)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val historySize = event.historySize
                for (h in 0 until historySize) {
                    val hTime = event.getHistoricalEventTime(h)
                    for (i in 0 until event.pointerCount) {
                        val pId = event.getPointerId(i)
                        handlePointerMove(pId, event.getHistoricalX(i, h), event.getHistoricalY(i, h), hTime)
                    }
                }
                for (i in 0 until event.pointerCount) {
                    val pId = event.getPointerId(i)
                    val px = event.getX(i)
                    val py = event.getY(i)
                    handlePointerMove(pId, px, py, event.eventTime)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val x = event.getX(pointerIndex)
                val y = event.getY(pointerIndex)
                handlePointerUp(pointerId, x, y)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                handlePointerCancel()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handlePointerDown(pointerId: Int, x: Float, y: Float, eventTime: Long = SystemClock.uptimeMillis()) {
        // Chronological Thumb Rollover: commit any regular char/space held by a previous finger
        if (activeSessions.size() > 0) {
            for (i in 0 until activeSessions.size()) {
                val prev = activeSessions.valueAt(i)
                if (prev != null && !prev.isLongPressActive && !prev.isGlide && !prev.isBackspaceSwipe && !prev.isDismissed && prev.currentKey != null) {
                    val k = prev.currentKey!!
                    if (k.action is KeyAction.CharKey || k.action is KeyAction.Space) {
                        prev.longPressRunnable?.let { mainHandler.removeCallbacks(it) }
                        prev.longPressRunnable = null
                        k.isPressed = false
                        k.pressProgress = 0f
                        listener?.onKeyPreviewHide()
                        commitKeyAction(k, prev.downX, prev.downY)
                        prev.currentKey = null
                    }
                }
            }
        }

        val protectSpace = (layoutMode == KeyboardLayoutMode.ALPHA && commaOverrideChar == null && isComposingWord)
        val key = SpatialHitboxResolver.resolveKey(
            x = x,
            y = y,
            keys = allKeys,
            validNextCharsMask = validNextCharsMask,
            isAdaptiveEnabled = isAdaptiveHitboxesEnabled,
            protectSpaceFromPunctuation = protectSpace
        ) ?: return

        key.isPressed = true
        key.pressProgress = 1f
        listener?.onKeyTouchDown(key.isActionKey)

        if (showKeyPopup && !key.isActionKey && key.action is KeyAction.CharKey) {
            listener?.onKeyPreviewShow(key.primaryLabel, key.visualRect)
        }

        val isBackspace = (key.action is KeyAction.Backspace)
        val session = PointerSession(
            pointerId = pointerId,
            downX = x,
            downY = y,
            currentX = x,
            currentY = y,
            downTime = eventTime,
            currentKey = key,
            isSpaceSlide = (key.action is KeyAction.Space),
            isSpaceGhostCandidate = (key.action is KeyAction.Space) && hasActiveGhostText,
            lastSpaceX = x,
            lastBackspaceX = x
        )
        if (!key.isActionKey && !key.isSpecialCommaKey && (key.action as? KeyAction.CharKey)?.char != ".") {
            session.preGlidePoints.add(TrajectoryPoint(x, y, eventTime))
        }
        activeSessions.put(pointerId, session)

        if (isBackspace) {
            listener?.onBackspace()
            val repeat = object : Runnable {
                override fun run() {
                    if (session.currentKey == key && !session.isBackspaceSwipe && !session.isDismissed) {
                        listener?.onBackspace()
                        mainHandler.postDelayed(this, 52L)
                    }
                }
            }
            session.repeatRunnable = repeat
            mainHandler.postDelayed(repeat, 350L)
        } else if (key.action is KeyAction.Enter) {
            val longPress = Runnable {
                if (session.currentKey == key && !session.isGlide && !session.isDismissed) {
                    session.isLongPressActive = true
                    key.isPressed = false
                    key.pressProgress = 0f
                    listener?.onKeyPreviewHide()
                    listener?.onEnterLongPress()
                    invalidate()
                }
            }
            session.longPressRunnable = longPress
            mainHandler.postDelayed(longPress, 340L)
        } else if (key.isSpecialCommaKey) {
            val longPress = Runnable {
                if (session.currentKey == key && !session.isGlide && !session.isDismissed) {
                    session.isLongPressActive = true
                    key.isPressed = false
                    key.pressProgress = 0f
                    listener?.onKeyPreviewHide()
                    listener?.onOpenEmoji()
                    invalidate()
                }
            }
            session.longPressRunnable = longPress
            mainHandler.postDelayed(longPress, 340L)
        } else if (key.accents.isNotEmpty()) {
            val longPress = Runnable {
                if (session.currentKey == key && !session.isGlide && !session.isSpaceSlide && !session.isDismissed) {
                    session.isLongPressActive = true
                    listener?.onKeyPreviewHide()
                    openAccentCallout(key)
                }
            }
            session.longPressRunnable = longPress
            mainHandler.postDelayed(longPress, 300L)
        }

        invalidate()
    }

    private fun handlePointerMove(pointerId: Int, x: Float, y: Float, eventTime: Long) {
        val session = activeSessions.get(pointerId) ?: return
        if (session.isDismissed) return

        session.currentX = x
        session.currentY = y

        val deltaX = x - session.downX
        val deltaY = y - session.downY
        val dist = hypot(deltaX, deltaY)

        // 1. Accent / Domain Callout selection tracking
        if (session.isLongPressActive && activeCalloutKey != null) {
            updateAccentCalloutSelection(x)
            return
        }

        // 2. Backspace swipe left to delete words, swipe right back to restore
        if (session.currentKey?.action is KeyAction.Backspace) {
            if (!session.isBackspaceSwipe && deltaX < -16f * density) {
                session.isBackspaceSwipe = true
                session.repeatRunnable?.let { mainHandler.removeCallbacks(it) }
                session.repeatRunnable = null
            }
            if (session.isBackspaceSwipe) {
                if (x > session.downX - 10f * density) {
                    listener?.onBackspaceSwipeRestore()
                    session.isBackspaceSwipe = false
                    session.lastBackspaceX = x
                    return
                }
                val step = 22f * density
                if (x - session.lastBackspaceX < -step) {
                    listener?.onBackspaceWordDelete()
                    session.lastBackspaceX = x
                } else if (x - session.lastBackspaceX > step && x < session.downX) {
                    session.lastBackspaceX = x
                }
            }
            return
        }

        // 3. Spacebar ghost confirmation (quick right swipe) or cursor slide
        if (session.isSpaceSlide) {
            session.longPressRunnable?.let { mainHandler.removeCallbacks(it) }
            val spaceDelta = x - session.lastSpaceX
            val stepDist = 12f * density
            if (session.isSpaceGhostCandidate && !session.isSpaceTrackpadEngaged &&
                deltaX > 18f * density && abs(deltaY) < 28f * density
            ) {
                session.isDismissed = true
                session.currentKey?.isPressed = false
                session.currentKey?.pressProgress = 0f
                spaceKeyCell?.primaryLabel = spaceLabel
                listener?.onAcceptGhostText()
                invalidate()
                return
            }
            if (!session.isSpaceTrackpadEngaged && abs(deltaX) > 14f * density) {
                session.isSpaceGhostCandidate = false
                session.isSpaceTrackpadEngaged = true
                spaceKeyCell?.primaryLabel = "‹  Cursor  ›"
                invalidate()
            }
            if (session.isSpaceTrackpadEngaged && abs(spaceDelta) >= stepDist) {
                val steps = (spaceDelta / stepDist).toInt()
                session.lastSpaceX += steps * stepDist
                listener?.onSpaceTrackpad(steps, isShifted)
            }
            return
        }

        // 4. Swipe Down quick hide
        if (isSwipeDownHideEnabled && !session.isGlide && !session.isLongPressActive &&
            deltaY > 46f * density && abs(deltaX) < 24f * density
        ) {
            session.isDismissed = true
            session.longPressRunnable?.let { mainHandler.removeCallbacks(it) }
            session.currentKey?.isPressed = false
            session.currentKey?.pressProgress = 0f
            listener?.onKeyPreviewHide()
            invalidate()
            listener?.onSwipeDownHide()
            return
        }

        // 5. Glide Typing detection (capture pre-glide trajectory & protect vertical quick flick accents)
        if (isGlideEnabled && layoutMode == KeyboardLayoutMode.ALPHA && !session.isLongPressActive) {
            val isEligibleStartKey = session.currentKey?.isActionKey == false &&
                session.currentKey?.isSpecialCommaKey == false &&
                (session.currentKey?.action as? KeyAction.CharKey)?.char != "."
            if (!session.isGlide && isEligibleStartKey && session.preGlidePoints.size < 64) {
                session.preGlidePoints.add(TrajectoryPoint(x, y, eventTime))
            }
            val isLikelyFlickUp = isFlickAccentsEnabled && (-deltaY > 10f * density) && (abs(deltaX) < 14f * density)
            val glideThreshold = if (isLikelyFlickUp) 34f * density else 18f * density
            if (!session.isGlide && dist > glideThreshold && isEligibleStartKey) {
                session.isGlide = true
                session.longPressRunnable?.let { mainHandler.removeCallbacks(it) }
                session.currentKey?.isPressed = false
                session.currentKey?.pressProgress = 0f
                listener?.onKeyPreviewHide()
                listener?.onGlideStartPath(session.preGlidePoints.toList())
                listener?.onGlideStart(session.downX, session.downY)
                invalidate()
                return
            }
            if (session.isGlide) {
                listener?.onGlideMove(x, y, eventTime)
                return
            }
        }
    }

    private fun handlePointerUp(pointerId: Int, x: Float, y: Float) {
        val session = activeSessions.get(pointerId) ?: return
        activeSessions.remove(pointerId)
        session.longPressRunnable?.let { mainHandler.removeCallbacks(it) }
        session.repeatRunnable?.let { mainHandler.removeCallbacks(it) }
        listener?.onKeyPreviewHide()

        val key = session.currentKey
        if (key != null) {
            key.isPressed = false
            key.pressProgress = 0f
        }

        if (session.isDismissed) {
            invalidate()
            return
        }

        // 1. Finalize Backspace (commit swipe-delete or ignore normal up since down already deleted 1 char)
        if (key?.action is KeyAction.Backspace) {
            if (session.isBackspaceSwipe) {
                listener?.onBackspaceSwipeCommit()
            }
            invalidate()
            return
        }

        // 2. Finalize Accent / Domain Callout
        if (session.isLongPressActive) {
            if (activeCalloutKey != null) {
                val chosen = if (activeAccentIndex in calloutAccents.indices) calloutAccents[activeAccentIndex] else null
                closeAccentCallout()
                if (chosen != null) {
                    listener?.onChar(chosen)
                }
            }
            invalidate()
            return
        }

        // 3. Finalize Glide
        if (session.isGlide) {
            listener?.onGlideEnd()
            invalidate()
            return
        }

        // 4. Finalize Space trackpad
        if (session.isSpaceSlide) {
            spaceKeyCell?.primaryLabel = spaceLabel
            if (session.isSpaceTrackpadEngaged || hypot(x - session.downX, y - session.downY) > 14f * density) {
                invalidate()
                return
            }
        }

        // 5. Fast Flick Up (accents like c->ç, a->á, or secondary hint symbol)
        val pressDuration = SystemClock.uptimeMillis() - session.downTime
        val upwardDelta = session.downY - y
        val horizontalDelta = abs(x - session.downX)
        if (isFlickAccentsEnabled && layoutMode == KeyboardLayoutMode.ALPHA &&
            pressDuration < 340L && upwardDelta > 18f * density && horizontalDelta < 18f * density
        ) {
            if (key != null && key.action is KeyAction.CharKey) {
                val flickChar = getQuickFlickChar(key.action.char) ?: if (showKeyHints) key.secondaryHint else null
                if (flickChar != null) {
                    listener?.onFlickUp(flickChar)
                    invalidate()
                    return
                }
            }
        }

        // 6. Normal Tap Commit
        if (key != null) {
            commitKeyAction(key, session.downX, session.downY)
        }

        invalidate()
    }

    private fun getQuickFlickChar(baseChar: String): String? {
        val mapped = when (baseChar.lowercase()) {
            "c" -> "ç"
            "a" -> "á"
            "e" -> "é"
            "i" -> "í"
            "o" -> "ó"
            "u" -> "ú"
            else -> null
        } ?: return null
        return if (isShifted) mapped.uppercase() else mapped
    }

    private fun handlePointerCancel() {
        for (i in 0 until activeSessions.size()) {
            val s = activeSessions.valueAt(i)
            s?.longPressRunnable?.let { mainHandler.removeCallbacks(it) }
            s?.repeatRunnable?.let { mainHandler.removeCallbacks(it) }
            s?.currentKey?.isPressed = false
            s?.currentKey?.pressProgress = 0f
        }
        activeSessions.clear()
        spaceKeyCell?.primaryLabel = spaceLabel
        listener?.onKeyPreviewHide()
        closeAccentCallout()
        invalidate()
    }

    private fun commitKeyAction(key: KeyCell, tapX: Float = Float.NaN, tapY: Float = Float.NaN) {
        when (val act = key.action) {
            is KeyAction.CharKey -> {
                val toEmit = if (isShifted && layoutMode == KeyboardLayoutMode.ALPHA) {
                    act.char.uppercase()
                } else {
                    act.char
                }
                if (layoutMode == KeyboardLayoutMode.ALPHA &&
                    !tapX.isNaN() && !tapY.isNaN() &&
                    toEmit.length == 1 && toEmit[0].isLetter()
                ) {
                    val keyW = key.visualRect.width().coerceAtLeast(1f)
                    val keyH = key.visualRect.height().coerceAtLeast(1f)
                    val dxRatio = (tapX - key.visualRect.centerX()) / keyW
                    val dyRatio = (tapY - key.visualRect.centerY()) / keyH
                    listener?.onCharTapOffset(toEmit[0], dxRatio, dyRatio)
                }
                listener?.onChar(toEmit)
            }
            is KeyAction.Space -> listener?.onSpace()
            is KeyAction.Backspace -> listener?.onBackspace()
            is KeyAction.Enter -> listener?.onEnter()
            is KeyAction.Shift -> {
                val now = SystemClock.uptimeMillis()
                val isDouble = (now - lastShiftPressTime < 350L)
                lastShiftPressTime = now
                listener?.onShiftClick(isDouble)
            }
            is KeyAction.ModeSymbol -> listener?.onModeToggle()
            is KeyAction.ModeExtendedSymbol -> listener?.onExtendedModeToggle()
        }
    }

    private fun openAccentCallout(key: KeyCell) {
        activeCalloutKey = key
        calloutAccents.clear()
        calloutAccents.addAll(key.accents)
        if (calloutAccents.isEmpty()) {
            calloutAccents.add(key.primaryLabel)
        }
        activeAccentIndex = 0

        val isMultiChar = calloutAccents.any { it.length > 2 }
        val itemWidth = if (isMultiChar) 56f * density else 44f * density
        val itemHeight = 48f * density
        val padH = 6f * density
        val totalCalloutWidth = itemWidth * calloutAccents.size + padH * 2f
        val halfW = totalCalloutWidth / 2f
        var left = key.centerX - halfW
        left = left.coerceIn(4f * density, (width - totalCalloutWidth - 4f * density).coerceAtLeast(4f * density))
        val right = left + totalCalloutWidth
        val bottom = key.visualRect.top - 8f * density
        val top = bottom - itemHeight

        calloutRect.set(left, top, right, bottom)
        calloutItemRects.clear()
        for (i in calloutAccents.indices) {
            val iLeft = left + padH + i * itemWidth
            calloutItemRects.add(RectF(iLeft, top + 3f * density, iLeft + itemWidth, bottom - 3f * density))
        }

        listener?.onAccentSelectedTick()
        invalidate()
    }

    private fun updateAccentCalloutSelection(touchX: Float) {
        var newIdx = -1
        for (i in calloutItemRects.indices) {
            val r = calloutItemRects[i]
            if (touchX >= r.left && touchX <= r.right) {
                newIdx = i
                break
            }
        }
        if (newIdx == -1 && calloutAccents.isNotEmpty()) {
            newIdx = if (touchX < calloutRect.left) 0 else calloutAccents.size - 1
        }
        if (newIdx != activeAccentIndex && newIdx in calloutAccents.indices) {
            activeAccentIndex = newIdx
            listener?.onAccentSelectedTick()
            invalidate()
        }
    }

    private fun closeAccentCallout() {
        activeCalloutKey = null
        calloutAccents.clear()
        calloutItemRects.clear()
        activeAccentIndex = -1
        invalidate()
    }

    // 120Hz Zero-Allocation Canvas Drawing
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val cornerRadius = when (keyShape) {
            "pill" -> 100f * density
            "borderless" -> 10f * density
            else -> 10f * density
        }
        val isBorderless = (keyShape == "borderless")

        for (key in allKeys) {
            val vRect = key.visualRect
            val pressed = key.isPressed
            val insetPx = if (pressed) 1.0f * density else 0f
            val drawLeft = vRect.left + insetPx
            val drawTop = vRect.top + (if (pressed) 1.2f * density else 0f)
            val drawRight = vRect.right - insetPx
            val drawBottom = vRect.bottom - (if (pressed) 0.4f * density else 0f)

            // 1. Soft Contact Shadow (recedes when key sinks)
            if (!isBorderless && !pressed && palette.shadowColor != 0) {
                tempRect.set(drawLeft, drawTop + 1.5f * density, drawRight, drawBottom + 1.5f * density)
                canvas.drawRoundRect(tempRect, cornerRadius, cornerRadius, shadowPaint)
            }

            // 2. Key Surface
            val isEnter = (key.action is KeyAction.Enter)
            if (!isBorderless) {
                val paint = when {
                    pressed -> keyPressedBgPaint
                    isEnter -> enterAccentBgPaint
                    key.isActionKey -> actionKeyBgPaint
                    else -> keyBgPaint
                }
                tempRect.set(drawLeft, drawTop, drawRight, drawBottom)
                canvas.drawRoundRect(tempRect, cornerRadius, cornerRadius, paint)
            } else if (pressed || isEnter) {
                tempRect.set(drawLeft, drawTop, drawRight, drawBottom)
                canvas.drawRoundRect(
                    tempRect,
                    cornerRadius,
                    cornerRadius,
                    if (pressed) keyPressedBgPaint else actionKeyBgPaint
                )
            }

            // 3. Subtle Top Rim Highlight
            if (!isBorderless && !pressed && palette.specularBorderColor != 0) {
                tempPath.reset()
                tempPath.moveTo(drawLeft + cornerRadius * 0.45f, drawTop + 0.6f)
                tempPath.lineTo(drawRight - cornerRadius * 0.45f, drawTop + 0.6f)
                canvas.drawPath(tempPath, specularPaint)
            }

            // 4. Icon or Primary Label
            val cx = (drawLeft + drawRight) * 0.5f
            val cy = (drawTop + drawBottom) * 0.5f
            when (key.action) {
                is KeyAction.Shift -> {
                    val iconTint = if (isShifted || isCapsLock) palette.calloutAccentColor else palette.textColor
                    drawCenteredVector(canvas, shiftDrawable, cx, cy, 20f * density, iconTint)
                    if (isCapsLock) {
                        val barWidth = 14f * density
                        val barHeight = 2.5f * density
                        val bLeft = cx - barWidth / 2f
                        val bTop = drawBottom - 6.5f * density
                        canvas.drawRoundRect(bLeft, bTop, bLeft + barWidth, bTop + barHeight, 2f * density, 2f * density, capsIndicatorPaint)
                    }
                }
                is KeyAction.Backspace -> {
                    drawCenteredVector(canvas, backspaceDrawable, cx, cy, 21f * density, palette.textColor)
                }
                is KeyAction.Enter -> {
                    val d = if (preferEnterNewline) {
                        enterDrawable
                    } else {
                        when (enterActionType) {
                            EditorInfo.IME_ACTION_SEARCH -> searchDrawable
                            EditorInfo.IME_ACTION_SEND -> sendDrawable
                            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> nextDrawable
                            EditorInfo.IME_ACTION_DONE -> doneDrawable
                            else -> enterDrawable
                        }
                    }
                    val hasExplicitAction = enterActionType != EditorInfo.IME_ACTION_NONE &&
                        enterActionType != EditorInfo.IME_ACTION_UNSPECIFIED
                    val tint = if (!preferEnterNewline && hasExplicitAction) {
                        palette.calloutAccentColor
                    } else {
                        palette.textColor
                    }
                    drawCenteredVector(canvas, d, cx, cy, 21f * density, tint)
                    if (preferEnterNewline && hasExplicitAction) {
                        canvas.drawCircle(drawRight - 7f * density, drawTop + 7f * density, 2.3f * density, capsIndicatorPaint)
                    }
                }
                is KeyAction.Space -> {
                    spaceLabelPaint.textSize = 13f * density
                    spaceLabelPaint.getFontMetrics(fontMetrics)
                    val baseline = cy - (fontMetrics.descent + fontMetrics.ascent) / 2f
                    canvas.drawText(key.primaryLabel, cx, baseline, spaceLabelPaint)
                }
                else -> {
                    val pPaint = if (key.isActionKey) actionTextPaint else textPaint
                    pPaint.textSize = when {
                        key.action is KeyAction.ModeSymbol || key.action is KeyAction.ModeExtendedSymbol -> 14f * density
                        key.primaryLabel.length > 1 -> 16f * density
                        else -> 21f * density
                    }
                    pPaint.getFontMetrics(fontMetrics)
                    val baseline = cy - (fontMetrics.descent + fontMetrics.ascent) / 2f
                    canvas.drawText(key.primaryLabel, cx, baseline, pPaint)
                }
            }

            // 5. Secondary Key Hint (Top-Right Corner)
            if (showKeyHints && key.secondaryHint != null && layoutMode == KeyboardLayoutMode.ALPHA) {
                hintPaint.textSize = 9f * density
                val hintX = drawRight - 5f * density
                val hintY = drawTop + 11.5f * density
                canvas.drawText(key.secondaryHint, hintX, hintY, hintPaint)
            }
        }

        // Accent / Domain Callout Overlay
        if (activeCalloutKey != null && calloutAccents.isNotEmpty()) {
            val cRadius = 16f * density
            canvas.drawRoundRect(calloutRect, cRadius, cRadius, calloutBgPaint)
            canvas.drawRoundRect(calloutRect, cRadius, cRadius, calloutBorderPaint)

            for (i in calloutAccents.indices) {
                val itemRect = calloutItemRects[i]
                if (i == activeAccentIndex) {
                    canvas.drawRoundRect(itemRect, 12f * density, 12f * density, calloutHighlightPaint)
                }
                val label = calloutAccents[i]
                calloutTextPaint.textSize = if (label.length > 2) 14f * density else 20f * density
                calloutTextPaint.getFontMetrics(fontMetrics)
                val itemBase = itemRect.centerY() - (fontMetrics.descent + fontMetrics.ascent) / 2f
                canvas.drawText(label, itemRect.centerX(), itemBase, calloutTextPaint)
            }
        }
    }

    private fun drawCenteredVector(
        canvas: Canvas,
        drawable: Drawable?,
        cx: Float,
        cy: Float,
        sizePx: Float,
        tintColor: Int
    ) {
        if (drawable == null) return
        val half = (sizePx * 0.5f).toInt()
        drawable.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
        drawable.setTint(tintColor)
        drawable.draw(canvas)
    }
}
