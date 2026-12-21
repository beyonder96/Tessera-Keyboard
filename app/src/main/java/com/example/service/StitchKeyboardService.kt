package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.example.BuildConfig
import com.example.R
import com.example.activity.MainActivity
import com.example.engine.AiIntentMode
import com.example.engine.AiSuggestionResult
import com.example.engine.EmojiDictionary
import com.example.engine.InlineCalculatorEngine
import com.example.engine.ParticipativeAiEngine
import com.example.engine.PredictionEngine
import com.example.engine.TrajectoryPoint
import com.example.manager.AcousticSoundEngine
import com.example.manager.CachedClipboardImage
import com.example.manager.ClipboardEntry
import com.example.manager.ClipboardHistoryManager
import com.example.manager.ClipboardImageStore
import com.example.manager.GhostTextManager
import com.example.manager.HapticEngine
import com.example.manager.InlineAutofillManager
import com.example.manager.LocalDictionaryManager
import com.example.manager.PreparedCommitImage
import com.example.manager.RecentEmojiManager
import com.example.manager.SnippetManager
import com.example.ui.keyboard.DynamicThemeResolver
import com.example.ui.keyboard.KeyboardLayoutMode
import com.example.ui.keyboard.KeyboardPalette
import com.example.ui.keyboard.TesseraKeyPlaneView
import com.example.ui.widget.SwipeTrailView
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StitchKeyboardService : InputMethodService() {

    private var tesseraKeyPlane: TesseraKeyPlaneView? = null
    private lateinit var hapticEngine: HapticEngine
    private lateinit var acousticSoundEngine: AcousticSoundEngine
    private lateinit var recentEmojiManager: RecentEmojiManager
    private lateinit var clipboardImageStore: ClipboardImageStore
    private lateinit var clipboardHistoryManager: ClipboardHistoryManager
    private lateinit var inlineAutofillManager: InlineAutofillManager

    private lateinit var cursorPadRoot: View
    private var isCursorSelecting = false
    private var lastGlideThrottleTime = 0L
    private val swipeTrajectory = mutableListOf<TrajectoryPoint>()

    private var isShifted = false
    private var isCapsLock = false
    private val composingBuffer = StringBuilder(32)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var localEditCount = 0
    private lateinit var numericRoot: View

    private data class LastAutocorrection(
        val originalWord: String,
        val correctedWord: String
    )

    private var lastAutocorrection: LastAutocorrection? = null
    private var lastUndoneWord: String? = null
    private var justCommittedSpace = false
    private var lastSpaceTime = 0L

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        logServiceCrash("CoroutineScope", throwable)
    }
    private var serviceJob = SupervisorJob()
    private var scope = CoroutineScope(Dispatchers.Main + serviceJob + coroutineExceptionHandler)

    private lateinit var keyboardRoot: View
    private var mainInputView: View? = null
    private lateinit var voiceRoot: View
    private lateinit var emojiRoot: View
    private lateinit var clipboardHistoryRoot: View
    private lateinit var localDict: LocalDictionaryManager
    private lateinit var predictionEngine: PredictionEngine
    private val ghostTextManager = GhostTextManager()
    private var suggestionContainer: LinearLayout? = null
    private var currentThemedContext: Context? = null

    // Inline Autofill Views
    private var inlineAutofillContainer: LinearLayout? = null
    private var inlineAutofillScroll: HorizontalScrollView? = null
    private var inlineAutofillScrollable: LinearLayout? = null
    private var inlineAutofillPinned: LinearLayout? = null

    // Emoji Search Mode & Lazy Grid
    private var isEmojiSearchMode = false
    private var emojiSearchQuery = ""
    private var isEmojiGridBuilt = false
    private var emojiSearchModeContainer: View? = null
    private var emojiSearchActiveQuery: TextView? = null
    private var btnClearActiveEmojiSearch: View? = null
    private var emojiSearchResultsContainer: LinearLayout? = null
    private var topCommandsBar: View? = null

    private val popularEmojis = listOf(
        "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "🥲", "🥹", "😊", "😇", "🙂", "😉",
        "😍", "🥰", "😘", "😋", "😜", "🤪", "😎", "🥳", "😏", "🤔", "🥺", "😢", "😭", "😱",
        "😴", "💀", "💩", "🤡", "👻", "👍", "👎", "👌", "✌️", "🤞", "🫰", "🤙", "👏", "🙌",
        "🫶", "🙏", "💪", "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "💔", "🔥", "✨",
        "💯", "🎉", "🍕", "🍔", "☕", "🍺", "🍻", "🐶", "🐱", "🦁", "🐻", "☀️", "🌙", "⭐",
        "🎵", "⚽", "🏖️", "🏠", "⏰", "📚", "✅", "🚀"
    )

    private var suggestion1: TextView? = null
    private var suggestion2: TextView? = null
    private var suggestion3: TextView? = null
    private var incognitoBadge: View? = null
    private var incognitoIconIndicator: TextView? = null
    private var isIncognitoActive: Boolean = false
    private var isWordLearningEnabled: Boolean = true

    private var lastClipboardImage: CachedClipboardImage? = null
    private var lastConsumedImageKey: String? = null
    private var dismissedScreenshotKey: String? = null
    private var clipboardContainer: LinearLayout? = null
    private var clipboardTextPill: LinearLayout? = null
    private var clipboardTextLabel: TextView? = null
    private var clipboardImagePill: LinearLayout? = null
    private var clipboardImageThumb: ImageView? = null
    private var clipboardImageIcon: ImageView? = null
    private var clipboardImageLabel: TextView? = null
    private var btnDismissClipboardPill: View? = null
    private var screenshotObserver: ContentObserver? = null
    private var clipboardCheckJob: Job? = null

    private var dragPill: View? = null
    private var lastClipboardText: String? = null
    private var lastConsumedClip: String? = null
    private var clipboardDismissRunnable: Runnable? = null
    private var predictionJob: Job? = null
    private var lastQueriedWord: String = ""
    private var cachedKeyboardScale: Float = 1.0f

    // Preferences
    private var prefHapticFeedback = true
    private var prefHapticDurationMs = 15
    private var prefNumberRow = false
    private var prefAbnt2Layout = false
    private var prefGlideTyping = true
    private var prefSoundFeedback = false
    private var prefKeyPopup = true
    private var prefAutocorrect = true
    private var prefSmartAbbr = true
    private var prefAutoCapitalize = true
    private var prefDoubleSpacePeriod = true
    private var prefSuggestScreenshots = true
    private var prefKeyShape = "squircle"
    private var prefKeyHints = true
    private var prefOneHandedMode = "off"
    private var prefGlideTrailStyle = "Theme"
    private var prefFlickAccents = true
    private var prefSwipeDownHide = true
    private var prefUndoDelete = true
    private var prefAdaptiveHitboxes = true
    private var prefGhostTyping = false
    private var prefEnterMode = com.example.engine.EnterBehaviorMode.AUTO
    private var prefAdaptiveAiEvolution = true
    private var prefShowPeriodKey = true

    private val swipeDeletedAccumulator = StringBuilder()
    private var lastSwipeDeletedText: String? = null
    private var undoDismissRunnable: Runnable? = null
    private val snippetManager by lazy { SnippetManager(this) }
    private var oneHandedLeftPanel: View? = null
    private var oneHandedRightPanel: View? = null
    private var lastCommittedWord: String? = null
    private var secondLastCommittedWord: String? = null
    private var justCommittedGlide = false
    private var lastGlideCommittedLength = 0
    private var lastGlideCommittedRaw: String? = null
    private var glidePrePopulated = false

    // IA Participativa (Copiloto Inteligente)
    private var prefAiParticipative = true
    private var prefAiProvider = "groq"
    private var prefGroqApiKey = ""
    private var prefGeminiApiKey = ""
    private var prefAiDebounceMs = 1200L

    private var aiWatcherJob: Job? = null
    private var activeAiSuggestion: AiSuggestionResult? = null
    private var lastAiReplacedText: String? = null
    private var lastAiInsertedLength: Int = 0
    private var lastAiQuery: String? = null
    private var aiUndoDismissRunnable: Runnable? = null
    private var aiInfoDismissRunnable: Runnable? = null
    private var keyAiWandTop: View? = null
    private var keyAiWandStrip: View? = null

    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var swipeTrailView: SwipeTrailView? = null

    // Voice recognition
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var voiceText: TextView? = null
    private var waveJob: Job? = null

    // Key preview popup (positioned from TesseraKeyPlaneView coordinates)
    private lateinit var previewPopup: View
    private lateinit var previewPopupText: TextView
    private var planeOffsetX = 0f
    private var planeOffsetY = 0f
    private var planeOffsetCached = false

    private var currentTheme = "Dark"
    private var isSymbolMode = false
    private var isExtendedSymbolMode = false
    private var isAiBannerLayoutActive = false

    private fun logServiceCrash(tag: String, t: Throwable) {
        Log.e("StitchKeyboardService", "Crash in $tag: ${t.message}", t)
        try {
            getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
                .edit()
                .putString("LAST_SERVICE_CRASH", "[$tag] ${t.javaClass.simpleName}: ${t.message}\n${Log.getStackTraceString(t)}")
                .apply()
        } catch (_: Throwable) {}
    }

    private fun getThemedColor(attrId: Int, defaultColor: Int): Int {
        val ctx = currentThemedContext ?: this
        val tv = TypedValue()
        return if (ctx.theme.resolveAttribute(attrId, tv, true) && tv.data != 0) {
            tv.data
        } else {
            defaultColor
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            val themePref = if (isIncognitoActive) {
                "Incognito"
            } else {
                getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE).getString("KEYBOARD_THEME", "Dark") ?: "Dark"
            }
            currentTheme = themePref
            currentThemedContext = ContextThemeWrapper(this, resolveThemeResId(themePref))

            localDict = LocalDictionaryManager(this)
            predictionEngine = PredictionEngine(localDict, this)
            hapticEngine = HapticEngine(this)
            acousticSoundEngine = AcousticSoundEngine(this)
            acousticSoundEngine.init()
            recentEmojiManager = RecentEmojiManager(this)
            clipboardImageStore = ClipboardImageStore(this)
            clipboardHistoryManager = ClipboardHistoryManager(this, clipboardImageStore)
            inlineAutofillManager = InlineAutofillManager(this)

            scope.launch(Dispatchers.IO) {
                clipboardImageStore.pruneUnused(clipboardHistoryManager.getActiveImageFileNames())
            }

            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
                    lastConsumedClip = null
                    lastConsumedImageKey = null
                    dismissedScreenshotKey = null
                    syncSystemClipboardToHistory()
                    if (::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.visibility == View.VISIBLE) {
                        renderClipboardHistory()
                    } else if (isInputViewShown && composingBuffer.isEmpty()) {
                        checkAndShowClipboardSuggestions()
                    }
                }
                cm?.addPrimaryClipChangedListener(clipboardListener)
            } catch (_: Exception) {}

            refreshPreferences()
            val rawScale = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE).getFloat("KEYBOARD_SCALE", 1.0f)
            cachedKeyboardScale = if (rawScale.isNaN() || rawScale.isInfinite() || rawScale < 0.5f) 1.0f else rawScale.coerceIn(0.6f, 1.4f)
        } catch (t: Throwable) {
            logServiceCrash("onCreate", t)
        }
    }

    private fun resolveThemeResId(themeName: String): Int = when (themeName) {
        "Light" -> R.style.Theme_Tessera_Light
        "Amoled" -> R.style.Theme_Tessera_Amoled
        "Cyberpunk" -> R.style.Theme_Tessera_Cyberpunk
        "Nord" -> R.style.Theme_Tessera_Nord
        "Monet" -> R.style.Theme_Tessera_Monet
        "Incognito" -> R.style.Theme_Tessera_Incognito
        else -> R.style.Theme_Tessera_Dark
    }

    private fun isEnterNewlineEffective(info: EditorInfo?): Boolean {
        return com.example.engine.EnterKeyActionResolver.resolve(info, prefEnterMode).tapIsNewline
    }

    private fun syncGhostPlaneFlag() {
        tesseraKeyPlane?.hasActiveGhostText = ghostTextManager.hasActiveGhost()
    }

    private fun recordWordCommitted(rawWord: String, isExplicitlyChosen: Boolean = false) {
        val clean = rawWord.trim()
        if (clean.isEmpty()) return
        val w1 = lastCommittedWord
        val w0 = secondLastCommittedWord
        if (!isIncognitoActive && isWordLearningEnabled && !isPrivateOrPassword(currentInputEditorInfo)) {
            scope.launch(Dispatchers.Default) {
                if (!w1.isNullOrEmpty() && !w1.equals(clean, ignoreCase = true)) {
                    predictionEngine.learnBigram(w1, clean, w0)
                }
                predictionEngine.learnWord(clean, isExplicitlyChosen)
            }
        }
        secondLastCommittedWord = w1
        lastCommittedWord = clean.lowercase()
    }

    private fun refreshPreferences() {
        val sp = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
        prefHapticFeedback = sp.getBoolean("PREF_HAPTIC_FEEDBACK", true)
        prefHapticDurationMs = sp.getInt("PREF_HAPTIC_DURATION_MS", 15)
        prefNumberRow = sp.getBoolean("PREF_NUMBER_ROW", false)
        prefAbnt2Layout = sp.getBoolean("PREF_ABNT2_LAYOUT", false)
        prefGlideTyping = sp.getBoolean("PREF_GLIDE_TYPING", true)
        prefSoundFeedback = sp.getBoolean("PREF_SOUND_FEEDBACK", false)
        prefKeyPopup = sp.getBoolean("PREF_KEY_POPUP", true)
        prefAutocorrect = sp.getBoolean("PREF_AUTOCORRECT", true)
        prefSmartAbbr = sp.getBoolean("PREF_SMART_ABBR", true)
        prefAutoCapitalize = sp.getBoolean("PREF_AUTO_CAP", true)
        prefDoubleSpacePeriod = sp.getBoolean("PREF_DOUBLE_SPACE_PERIOD", true)
        prefSuggestScreenshots = sp.getBoolean("PREF_SUGGEST_SCREENSHOTS", true)
        prefKeyShape = sp.getString("PREF_KEY_SHAPE", "squircle") ?: "squircle"
        prefKeyHints = sp.getBoolean("PREF_KEY_HINTS", true)
        prefOneHandedMode = sp.getString("PREF_ONE_HANDED_MODE", "off") ?: "off"
        prefGlideTrailStyle = sp.getString("PREF_GLIDE_TRAIL_STYLE", "Theme") ?: "Theme"
        prefFlickAccents = sp.getBoolean("PREF_FLICK_ACCENTS", true)
        prefSwipeDownHide = sp.getBoolean("PREF_SWIPE_DOWN_HIDE", true)
        prefUndoDelete = sp.getBoolean("PREF_UNDO_DELETE", true)
        prefAdaptiveHitboxes = sp.getBoolean("PREF_ADAPTIVE_HITBOXES", true)
        prefGhostTyping = sp.getBoolean("PREF_GHOST_TYPING", false)
        prefEnterMode = com.example.engine.EnterBehaviorMode.fromPref(
            sp.getString("PREF_ENTER_MODE", null),
            sp.getBoolean("PREF_ENTER_NEWLINE", false)
        )
        prefAdaptiveAiEvolution = sp.getBoolean("PREF_ADAPTIVE_AI_EVOLUTION", true)
        prefShowPeriodKey = sp.getBoolean("PREF_SHOW_PERIOD_KEY", true)
        prefAiParticipative = sp.getBoolean("PREF_AI_PARTICIPATIVE", true)
        prefAiProvider = sp.getString("PREF_AI_PROVIDER", "groq") ?: "groq"
        prefGroqApiKey = sp.getString("PREF_GROQ_API_KEY", "") ?: ""
        prefGeminiApiKey = sp.getString("PREF_GEMINI_API_KEY", "") ?: ""
        prefAiDebounceMs = sp.getLong("PREF_AI_DEBOUNCE_MS", 1200L)

        ghostTextManager.isEnabled = prefGhostTyping && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)
        syncGhostPlaneFlag()
        if (::hapticEngine.isInitialized) {
            hapticEngine.isEnabled = prefHapticFeedback
            hapticEngine.durationMs = prefHapticDurationMs
        }
        if (::acousticSoundEngine.isInitialized) {
            val soundProfile = sp.getString("PREF_SOUND_PROFILE", "thock") ?: "thock"
            val soundVolume = sp.getInt("PREF_SOUND_VOLUME", 50) / 100f
            acousticSoundEngine.profile = soundProfile
            acousticSoundEngine.volume = soundVolume
            acousticSoundEngine.isEnabled = prefSoundFeedback
        }
        if (::predictionEngine.isInitialized) {
            predictionEngine.isSmartAbbrEnabled = prefSmartAbbr
        }

        tesseraKeyPlane?.apply {
            isAdaptiveHitboxesEnabled = prefAdaptiveHitboxes
            useAbnt2Layout = prefAbnt2Layout
            showNumberRow = prefNumberRow
            showKeyHints = prefKeyHints
            keyShape = prefKeyShape
            isGlideEnabled = prefGlideTyping
            isFlickAccentsEnabled = prefFlickAccents
            isSwipeDownHideEnabled = prefSwipeDownHide
            showKeyPopup = prefKeyPopup
            showPeriodKey = prefShowPeriodKey
            preferEnterNewline = isEnterNewlineEffective(currentInputEditorInfo)
        }
    }

    private fun getActiveAiApiKey(): String {
        return try {
            val sp = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
            val provider = sp.getString("PREF_AI_PROVIDER", prefAiProvider) ?: prefAiProvider
            prefAiProvider = provider
            if (provider.equals("gemini", ignoreCase = true)) {
                val key = sp.getString("PREF_GEMINI_API_KEY", prefGeminiApiKey)?.trim() ?: ""
                val clean = key.removePrefix("Bearer ").removePrefix("bearer ").trim()
                if (clean.isNotBlank()) clean
                else if (BuildConfig.GEMINI_API_KEY != "MY_GEMINI_API_KEY") BuildConfig.GEMINI_API_KEY.trim()
                else ""
            } else {
                val key = sp.getString("PREF_GROQ_API_KEY", prefGroqApiKey)?.trim() ?: ""
                val clean = key.removePrefix("Bearer ").removePrefix("bearer ").trim()
                if (clean.isNotBlank()) clean
                else if (BuildConfig.GROQ_API_KEY != "MY_GROQ_API_KEY") BuildConfig.GROQ_API_KEY.trim()
                else ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (!::inlineAutofillManager.isInitialized) return null
        val palette = DynamicThemeResolver.resolve(this, currentTheme)
        return inlineAutofillManager.createRequest(uiExtras, palette)
    }

    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (!::inlineAutofillManager.isInitialized || !::keyboardRoot.isInitialized) return false
        inlineAutofillManager.handleResponse(
            response = response,
            scrollView = inlineAutofillScroll,
            scrollableContainer = inlineAutofillScrollable,
            pinnedContainer = inlineAutofillPinned
        ) { _ ->
            updateTopStripVisibility()
        }
        return true
    }

    override fun onCreateInputView(): View {
        try {
            val themePref = if (isIncognitoActive) {
                "Incognito"
            } else {
                getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE).getString("KEYBOARD_THEME", "Dark") ?: "Dark"
            }
            currentTheme = themePref
            val themedContext = ContextThemeWrapper(this, resolveThemeResId(themePref))
            currentThemedContext = themedContext

            val keyboardView = LayoutInflater.from(themedContext)
                .inflate(R.layout.stitch_keyboard_layout, null)

            planeOffsetCached = false
            isEmojiGridBuilt = false

            keyboardRoot = keyboardView.findViewById(R.id.keyboard_root)
            voiceRoot = keyboardView.findViewById(R.id.voice_ui_root)
            emojiRoot = keyboardView.findViewById(R.id.emoji_ui_root)
            numericRoot = keyboardView.findViewById(R.id.numeric_keypad_root)
            clipboardHistoryRoot = keyboardView.findViewById(R.id.clipboard_history_ui_root)
            cursorPadRoot = keyboardView.findViewById(R.id.cursor_pad_root)
            dragPill = keyboardView.findViewById(R.id.drag_pill)
            topCommandsBar = keyboardView.findViewById(R.id.top_commands_bar)

            inlineAutofillContainer = keyboardView.findViewById(R.id.inline_autofill_container)
            inlineAutofillScroll = keyboardView.findViewById(R.id.inline_autofill_scroll)
            inlineAutofillScrollable = keyboardView.findViewById(R.id.inline_autofill_scrollable)
            inlineAutofillPinned = keyboardView.findViewById(R.id.inline_autofill_pinned)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && inlineAutofillScroll != null && inlineAutofillScrollable != null) {
                inlineAutofillManager.bindScrollClipping(inlineAutofillScroll!!, inlineAutofillScrollable!!)
            }

            tesseraKeyPlane = keyboardView.findViewById(R.id.tessera_key_plane)
            tesseraKeyPlane?.let { setupTesseraKeyPlane(it) }

            swipeTrailView = keyboardView.findViewById(R.id.swipe_trail_view)
            updateTrailColor(themedContext)

            keyboardView.findViewById<View>(R.id.key_cursor_top)?.setOnClickListener {
                if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(keyboardRoot)
                if (::acousticSoundEngine.isInitialized) acousticSoundEngine.playSound(isSpecialKey = true)
                showCursorPad()
            }
            setupCursorPad(keyboardView)

            // Emoji Search mode views
            emojiSearchModeContainer = keyboardView.findViewById(R.id.emoji_search_mode_container)
            emojiSearchActiveQuery = keyboardView.findViewById(R.id.emoji_search_active_query)
            btnClearActiveEmojiSearch = keyboardView.findViewById(R.id.btn_clear_active_emoji_search)
            emojiSearchResultsContainer = keyboardView.findViewById(R.id.emoji_search_results_container)

            btnClearActiveEmojiSearch?.setOnClickListener {
                playClickFeedback()
                triggerVibration()
                emojiSearchQuery = ""
                updateEmojiSearchUi()
            }
            keyboardView.findViewById<View>(R.id.btn_close_emoji_search)?.setOnClickListener {
                playClickFeedback()
                triggerVibration()
                exitEmojiSearchMode()
            }
            keyboardView.findViewById<View>(R.id.btn_emoji_search_categories)?.setOnClickListener {
                playClickFeedback()
                triggerVibration()
                openEmojiCategories()
            }

            previewPopup = keyboardView.findViewById(R.id.key_preview_popup)
            previewPopupText = keyboardView.findViewById(R.id.key_preview_text)
            voiceText = keyboardView.findViewById(R.id.voice_text)

            // One-Handed mode panels
            oneHandedLeftPanel = keyboardView.findViewById(R.id.one_handed_left_panel)
            oneHandedRightPanel = keyboardView.findViewById(R.id.one_handed_right_panel)

            keyboardView.findViewById<View>(R.id.btn_one_handed_switch_left)?.setOnClickListener {
                playClickFeedback(); triggerVibration(); setOneHandedMode("left")
            }
            keyboardView.findViewById<View>(R.id.btn_one_handed_expand_left)?.setOnClickListener {
                playClickFeedback(); triggerVibration(); setOneHandedMode("off")
            }
            keyboardView.findViewById<View>(R.id.btn_one_handed_switch_right)?.setOnClickListener {
                playClickFeedback(); triggerVibration(); setOneHandedMode("right")
            }
            keyboardView.findViewById<View>(R.id.btn_one_handed_expand_right)?.setOnClickListener {
                playClickFeedback(); triggerVibration(); setOneHandedMode("off")
            }
            keyboardView.findViewById<View>(R.id.key_one_handed_top)?.setOnClickListener {
                playClickFeedback()
                triggerVibration()
                val nextMode = when (prefOneHandedMode) {
                    "off" -> "right"
                    "right" -> "left"
                    else -> "off"
                }
                setOneHandedMode(nextMode)
            }
            applyOneHandedModeVisuals()

            window?.window?.let { win -> applyGlassmorphismBlur(win) }

            keyboardView.findViewById<View>(R.id.btn_close_clipboard)?.setOnClickListener {
                playClickFeedback()
                hideClipboardHistory()
            }
            keyboardView.findViewById<View>(R.id.btn_clear_clipboard)?.setOnClickListener {
                playClickFeedback()
                triggerVibration()
                clipboardHistoryManager.clearUnpinned()
                renderClipboardHistory()
            }
            keyboardView.findViewById<View>(R.id.btn_action_select_all)?.setOnClickListener { performSelectAll() }
            keyboardView.findViewById<View>(R.id.btn_action_copy)?.setOnClickListener { performCopy() }
            keyboardView.findViewById<View>(R.id.btn_action_cut)?.setOnClickListener { performCut() }
            keyboardView.findViewById<View>(R.id.btn_action_paste)?.setOnClickListener { performPaste() }

            keyboardView.findViewById<View>(R.id.btn_close_voice)?.setOnClickListener {
                stopListening()
                waveJob?.cancel()
                if (::voiceRoot.isInitialized) voiceRoot.visibility = View.GONE
                if (::keyboardRoot.isInitialized) keyboardRoot.visibility = View.VISIBLE
            }
            keyboardView.findViewById<View>(R.id.btn_mic_action)?.setOnClickListener {
                if (isListening) stopListening() else startListening()
            }

            setupTopCommandBar(keyboardView)
            setupEmojiListeners(keyboardView)
            setupSuggestionBar(keyboardView)
            setupDragResizer(keyboardView)
            setupNumericKeyboard(keyboardView)

            val scalePref = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE).getFloat("KEYBOARD_SCALE", 1.0f)
            cachedKeyboardScale = if (scalePref.isNaN() || scalePref.isInfinite() || scalePref < 0.5f) 1.0f else scalePref.coerceIn(0.6f, 1.4f)
            applyKeyboardScale(cachedKeyboardScale)

            applyFooterBottomPadding(computeKeyboardBottomPadding(0))
            ViewCompat.setOnApplyWindowInsetsListener(keyboardView) { _, insets ->
                val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
                applyFooterBottomPadding(computeKeyboardBottomPadding(navBars.bottom))
                insets
            }

            keyboardView.post {
                ViewCompat.requestApplyInsets(keyboardView)
                applyKeyboardScale(cachedKeyboardScale)
                cachePlaneOffset()
            }

            mainInputView = keyboardView
            applyKeyShapeDrawables(keyboardView)
            applyThemeToLiveViews(themePref)
            return keyboardView
        } catch (e: Exception) {
            val errorView = TextView(this)
            errorView.text = "Erro ao carregar teclado:\n${e.message}"
            errorView.setTextColor(Color.WHITE)
            errorView.setBackgroundColor(Color.parseColor("#1C1917"))
            return errorView
        }
    }

    private fun updateTrailColor(ctx: Context) {
        val trailColor = when (prefGlideTrailStyle) {
            "Cyan" -> Color.parseColor("#00F5FF")
            "Magenta" -> Color.parseColor("#FF007F")
            "Amber" -> Color.parseColor("#F59E0B")
            "White" -> Color.WHITE
            else -> {
                val palette = DynamicThemeResolver.resolve(this, currentTheme)
                palette.calloutAccentColor
            }
        }
        swipeTrailView?.setTrailColor(trailColor)
    }

    private fun applyThemeToLiveViews(themeName: String) {
        val palette = DynamicThemeResolver.resolve(this, themeName)
        tesseraKeyPlane?.setPalette(palette)
        currentThemedContext?.let { updateTrailColor(it) }

        if (::keyboardRoot.isInitialized) {
            keyboardRoot.background = createRoundedChassisDrawable(palette.bgColor, palette.specularBorderColor)
        }
        if (::numericRoot.isInitialized) {
            numericRoot.background = createRoundedChassisDrawable(palette.bgColor, palette.specularBorderColor)
        }
        if (::cursorPadRoot.isInitialized) {
            cursorPadRoot.background = createRoundedChassisDrawable(palette.bgColor, palette.specularBorderColor)
        }
        if (::clipboardHistoryRoot.isInitialized) {
            clipboardHistoryRoot.background = createRoundedChassisDrawable(palette.bgColor, palette.specularBorderColor)
        }
        if (::voiceRoot.isInitialized) {
            voiceRoot.setBackgroundColor(palette.bgColor)
        }

        // Update top command bar icon tints
        topCommandsBar?.let { bar ->
            if (bar is LinearLayout) {
                for (i in 0 until bar.childCount) {
                    val child = bar.getChildAt(i)
                    if (child is FrameLayout && child.childCount > 0) {
                        (child.getChildAt(0) as? ImageView)?.setColorFilter(palette.textColor)
                    }
                }
            }
        }
        suggestion1?.setTextColor(palette.textColor)
        suggestion2?.setTextColor(palette.textColor)
        suggestion3?.setTextColor(palette.textColor)
    }

    private fun createRoundedChassisDrawable(bgColor: Int, borderColor: Int): Drawable {
        val density = resources.displayMetrics.density
        val radius = 22f * density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(bgColor)
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            setStroke((0.8f * density).toInt().coerceAtLeast(1), borderColor)
        }
    }

    private fun cachePlaneOffset() {
        val plane = tesseraKeyPlane ?: return
        if (!::keyboardRoot.isInitialized || !plane.isAttachedToWindow || !keyboardRoot.isAttachedToWindow) return
        val pLoc = IntArray(2)
        val rLoc = IntArray(2)
        plane.getLocationInWindow(pLoc)
        keyboardRoot.getLocationInWindow(rLoc)
        planeOffsetX = (pLoc[0] - rLoc[0]).toFloat()
        planeOffsetY = (pLoc[1] - rLoc[1]).toFloat()
        planeOffsetCached = true
    }

    private fun computeKeyboardBottomPadding(navBarBottomPx: Int): Int {
        val density = resources.displayMetrics.density
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val extraClearancePx = ((if (isLandscape) 12f else 20f) * density).toInt()
        val minFooterPx = ((if (isLandscape) 28f else 54f) * density).toInt()
        return (navBarBottomPx.coerceAtLeast(0) + extraClearancePx).coerceAtLeast(minFooterPx)
    }

    private fun applyFooterBottomPadding(targetBottomPx: Int) {
        if (::keyboardRoot.isInitialized && keyboardRoot.paddingBottom != targetBottomPx) {
            keyboardRoot.setPadding(keyboardRoot.paddingLeft, keyboardRoot.paddingTop, keyboardRoot.paddingRight, targetBottomPx)
            keyboardRoot.post { cachePlaneOffset() }
        }
        if (::numericRoot.isInitialized && numericRoot.paddingBottom != targetBottomPx) {
            numericRoot.setPadding(numericRoot.paddingLeft, numericRoot.paddingTop, numericRoot.paddingRight, targetBottomPx)
        }
        val density = resources.displayMetrics.density
        val base8dp = (8 * density).toInt()
        val overlayBottomPx = maxOf(base8dp, targetBottomPx)
        if (::emojiRoot.isInitialized && emojiRoot.paddingBottom != overlayBottomPx) {
            emojiRoot.setPadding(emojiRoot.paddingLeft, emojiRoot.paddingTop, emojiRoot.paddingRight, overlayBottomPx)
        }
        if (::cursorPadRoot.isInitialized && cursorPadRoot.paddingBottom != overlayBottomPx) {
            cursorPadRoot.setPadding(cursorPadRoot.paddingLeft, cursorPadRoot.paddingTop, cursorPadRoot.paddingRight, overlayBottomPx)
        }
        if (::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.paddingBottom != overlayBottomPx) {
            clipboardHistoryRoot.setPadding(clipboardHistoryRoot.paddingLeft, clipboardHistoryRoot.paddingTop, clipboardHistoryRoot.paddingRight, overlayBottomPx)
        }
    }

    fun showClipboardHistory() {
        if (!::clipboardHistoryRoot.isInitialized) return
        if (isEmojiSearchMode) exitEmojiSearchMode()
        syncSystemClipboardToHistory()
        val targetHeight = if (::keyboardRoot.isInitialized && keyboardRoot.height > 0) keyboardRoot.height else (260 * resources.displayMetrics.density).toInt()
        clipboardHistoryRoot.layoutParams.height = targetHeight
        if (::keyboardRoot.isInitialized) keyboardRoot.visibility = View.GONE
        if (::emojiRoot.isInitialized) emojiRoot.visibility = View.GONE
        if (::voiceRoot.isInitialized) voiceRoot.visibility = View.GONE
        if (::numericRoot.isInitialized) numericRoot.visibility = View.GONE
        if (::cursorPadRoot.isInitialized) cursorPadRoot.visibility = View.GONE
        clipboardHistoryRoot.visibility = View.VISIBLE
        renderClipboardHistory()
        syncClipboardImagesForHistoryAsync()
    }

    fun hideClipboardHistory() {
        if (!::clipboardHistoryRoot.isInitialized) return
        clipboardHistoryRoot.visibility = View.GONE
        if (::keyboardRoot.isInitialized) keyboardRoot.visibility = View.VISIBLE
    }

    private fun renderClipboardHistory() {
        if (!::clipboardHistoryRoot.isInitialized) return
        val container = clipboardHistoryRoot.findViewById<LinearLayout>(R.id.clipboard_entries_container) ?: return
        val emptyText = clipboardHistoryRoot.findViewById<TextView>(R.id.clipboard_empty_text)
        container.removeAllViews()

        val entries = clipboardHistoryManager.getEntries()
        val ctx = currentThemedContext ?: this
        val palette = DynamicThemeResolver.resolve(this, currentTheme)
        val textColor = palette.textColor

        val actionButtons = listOf(
            clipboardHistoryRoot.findViewById<TextView>(R.id.btn_action_select_all),
            clipboardHistoryRoot.findViewById<TextView>(R.id.btn_action_copy),
            clipboardHistoryRoot.findViewById<TextView>(R.id.btn_action_cut),
            clipboardHistoryRoot.findViewById<TextView>(R.id.btn_action_paste),
            clipboardHistoryRoot.findViewById<TextView>(R.id.btn_clear_clipboard),
            clipboardHistoryRoot.findViewById<TextView>(R.id.btn_close_clipboard)
        )
        for (btn in actionButtons) {
            btn?.setTextColor(textColor)
        }

        if (entries.isEmpty()) {
            emptyText?.setTextColor(textColor)
            emptyText?.visibility = View.VISIBLE
            return
        }
        emptyText?.visibility = View.GONE

        val density = resources.displayMetrics.density

        for (entry in entries) {
            val itemLayout = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@StitchKeyboardService, R.drawable.bg_command_pill)
                setPadding((12 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, (4 * density).toInt(), 0, (4 * density).toInt())
                }
                isClickable = true
                isFocusable = false
            }

            if (entry.isImage) {
                val thumbSize = (46 * density).toInt()
                val ivThumb = ImageView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(thumbSize, thumbSize).apply {
                        rightMargin = (10 * density).toInt()
                    }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, 8f * density)
                        }
                    }
                    val bmp = entry.imageFileName?.let { clipboardImageStore.loadThumbnail(it, 128) }
                    if (bmp != null) {
                        setImageBitmap(bmp)
                    } else {
                        setImageResource(R.drawable.ic_image_line)
                        setColorFilter(textColor)
                    }
                }
                itemLayout.addView(ivThumb)

                val infoCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val titleTv = TextView(ctx).apply {
                    text = if (entry.isScreenshot) "Captura de tela" else "Imagem copiada"
                    textSize = 14f
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    setTextColor(textColor)
                }
                val subTv = TextView(ctx).apply {
                    val mimeShort = entry.mimeType?.substringAfter("/")?.uppercase() ?: "IMG"
                    text = "Toque para colar ($mimeShort)"
                    textSize = 11.5f
                    setTextColor(palette.inactiveTextColor)
                }
                infoCol.addView(titleTv)
                infoCol.addView(subTv)
                itemLayout.addView(infoCol)

                itemLayout.setOnClickListener {
                    commitClipboardEntryImage(entry)
                }
            } else {
                val tvText = TextView(ctx).apply {
                    val trimmed = entry.text.trim()
                    text = if (trimmed.isEmpty()) "(Texto vazio)" else trimmed
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    textSize = 14f
                    setTextColor(textColor)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                itemLayout.addView(tvText)

                itemLayout.setOnClickListener {
                    playClickFeedback()
                    triggerVibration()
                    val ic = currentInputConnection
                    if (ic != null) {
                        ic.beginBatchEdit()
                        localEditCount++
                        ic.commitText(entry.text, 1)
                        ic.endBatchEdit()
                        composingBuffer.setLength(0)
                        lastAutocorrection = null
                        lastUndoneWord = null
                        lastCommittedWord = entry.text
                        justCommittedSpace = false
                    }
                    lastConsumedClip = entry.text
                    try {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("text", entry.text))
                    } catch (_: Exception) {}
                    hideClipboardHistory()
                }
            }

            // Pin / Unpin button
            val btnPin = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams((32 * density).toInt(), (32 * density).toInt()).apply {
                    leftMargin = (4 * density).toInt()
                }
                setPadding((6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt())
                setImageResource(R.drawable.ic_pin_line)
                setColorFilter(textColor)
                alpha = if (entry.isPinned) 1.0f else 0.35f
                contentDescription = if (entry.isPinned) "Desafixar" else "Fixar"
                val rippleValue = TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, rippleValue, true)) {
                    setBackgroundResource(rippleValue.resourceId)
                }
                setOnClickListener {
                    playClickFeedback()
                    triggerVibration()
                    clipboardHistoryManager.togglePin(entry.id)
                    renderClipboardHistory()
                }
            }
            itemLayout.addView(btnPin)

            // Delete button
            val btnDelete = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams((32 * density).toInt(), (32 * density).toInt()).apply {
                    leftMargin = (2 * density).toInt()
                }
                setPadding((6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt(), (6 * density).toInt())
                setImageResource(R.drawable.ic_trash_line)
                setColorFilter(textColor)
                alpha = 0.5f
                contentDescription = "Excluir"
                val rippleValue = TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, rippleValue, true)) {
                    setBackgroundResource(rippleValue.resourceId)
                }
                setOnClickListener {
                    playClickFeedback()
                    triggerVibration()
                    clipboardHistoryManager.deleteEntry(entry.id)
                    renderClipboardHistory()
                }
            }
            itemLayout.addView(btnDelete)

            container.addView(itemLayout)
        }
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (localEditCount > 0) {
            localEditCount--
            return
        }
        if (newSelStart != oldSelStart || newSelEnd != oldSelEnd) {
            if (ghostTextManager.hasActiveGhost()) {
                ghostTextManager.clearGhostText(currentInputConnection) { delta -> localEditCount += delta }
                syncGhostPlaneFlag()
            }
            justCommittedGlide = false
            lastGlideCommittedLength = 0
            lastGlideCommittedRaw = null
            composingBuffer.setLength(0)
            updateTrieNextMask()
            if (newSelStart == newSelEnd) {
                val ic = currentInputConnection
                if (ic != null) {
                    val before = ic.getTextBeforeCursor(25, 0)?.toString() ?: ""
                    val after = ic.getTextAfterCursor(25, 0)?.toString() ?: ""
                    val wordBefore = before.takeLastWhile { it.isLetter() }
                    val wordAfter = after.takeWhile { it.isLetter() }
                    val fullWord = wordBefore + wordAfter
                    if (fullWord.length >= 2) {
                        scheduleAsyncPrediction(fullWord, "")
                        return
                    }
                }
            }
            clearPredictionsUi()
        }
    }

    private fun isWordChar(c: Char): Boolean {
        return c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' ||
            c in "áéíóúãõâêîôûçÁÉÍÓÚÃÕÂÊÎÔÛÇ"
    }

    private fun syncComposingBufferFromIme() {
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(30, 0)?.toString() ?: ""
        composingBuffer.setLength(0)
        for (i in textBefore.length - 1 downTo 0) {
            val c = textBefore[i]
            if (c == '!') {
                val prevChar = if (i > 0) textBefore[i - 1] else ' '
                if (prevChar.isWhitespace()) {
                    composingBuffer.insert(0, c)
                } else {
                    composingBuffer.setLength(0)
                }
                break
            } else if (isWordChar(c)) {
                composingBuffer.insert(0, c)
            } else {
                break
            }
        }
    }

    private fun isPasswordField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val inputType = info.inputType
        val variation = inputType and EditorInfo.TYPE_MASK_VARIATION
        return variation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            (inputType and EditorInfo.TYPE_MASK_CLASS) == EditorInfo.TYPE_CLASS_NUMBER
    }

    private fun isPrivateOrPassword(info: EditorInfo?): Boolean {
        if (info == null) return isIncognitoActive
        val noLearning = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        return isPasswordField(info) || noLearning || isIncognitoActive
    }

    private fun isNumericField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val inputClass = info.inputType and EditorInfo.TYPE_MASK_CLASS
        return inputClass == EditorInfo.TYPE_CLASS_NUMBER ||
            inputClass == EditorInfo.TYPE_CLASS_PHONE ||
            inputClass == EditorInfo.TYPE_CLASS_DATETIME
    }

    private fun isEmailField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val variation = info.inputType and EditorInfo.TYPE_MASK_VARIATION
        return variation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
    }

    private fun isUriField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val variation = info.inputType and EditorInfo.TYPE_MASK_VARIATION
        return variation == EditorInfo.TYPE_TEXT_VARIATION_URI
    }

    private fun shouldAutocorrect(info: EditorInfo?): Boolean {
        if (!prefAutocorrect) return false
        if (info == null) return true
        if (isPrivateOrPassword(info)) return false
        val inputType = info.inputType
        val variation = inputType and EditorInfo.TYPE_MASK_VARIATION
        val isEmailOrUrl = variation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_URI ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        return !isEmailOrUrl
    }

    private fun shouldAutoCapitalize(info: EditorInfo?): Boolean {
        if (!prefAutoCapitalize) return false
        if (info == null) return false
        val inputType = info.inputType
        if ((inputType and EditorInfo.TYPE_MASK_CLASS) != EditorInfo.TYPE_CLASS_TEXT) return false
        if (isPrivateOrPassword(info)) return false
        val variation = inputType and EditorInfo.TYPE_MASK_VARIATION
        if (variation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_URI ||
            variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        ) {
            return false
        }
        return true
    }

    private fun isPunctuation(c: String): Boolean {
        return c in listOf(".", ",", "?", ":", ";")
    }

    private fun updateEnterKeyAction(info: EditorInfo?) {
        val action = if (info == null) {
            EditorInfo.IME_ACTION_NONE
        } else {
            info.imeOptions and EditorInfo.IME_MASK_ACTION
        }
        val newlineEffective = isEnterNewlineEffective(info)
        tesseraKeyPlane?.enterActionType = action
        tesseraKeyPlane?.preferEnterNewline = newlineEffective

        val numIconView = if (::numericRoot.isInitialized) numericRoot.findViewById<ImageView>(R.id.num_enter_icon) else null
        val iconRes = if (newlineEffective) {
            R.drawable.ic_enter_line
        } else {
            when (action) {
                EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_search_line
                EditorInfo.IME_ACTION_SEND -> R.drawable.ic_send_line
                EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_next_line
                EditorInfo.IME_ACTION_DONE -> R.drawable.ic_done_line
                else -> R.drawable.ic_enter_line
            }
        }
        numIconView?.setImageResource(iconRes)
    }

    private fun getSystemClipboardText(): String? {
        return try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (clipboard != null && clipboard.hasPrimaryClip()) {
                val clip = clipboard.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    val sb = StringBuilder()
                    for (i in 0 until clip.itemCount) {
                        val item = clip.getItemAt(i)
                        val itemText = item?.text?.toString() ?: item?.coerceToText(this)?.toString()
                        if (!itemText.isNullOrEmpty()) {
                            if (sb.isNotEmpty()) sb.append("\n")
                            sb.append(itemText)
                        }
                    }
                    val full = sb.toString()
                    if (full.isNotBlank()) full else null
                } else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun syncSystemClipboardToHistory() {
        if (isIncognitoActive) return
        val raw = getSystemClipboardText() ?: return
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return

        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val desc = clipboard?.primaryClipDescription
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && desc != null) {
                val isSensitive = desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) ?: false
                if (isSensitive) return
            }
        } catch (_: Exception) {}

        try {
            if (::clipboardHistoryManager.isInitialized) {
                clipboardHistoryManager.addEntry(trimmed)
            }
        } catch (t: Throwable) {
            logServiceCrash("syncClipboard", t)
        }
    }

    private fun syncClipboardImagesForHistoryAsync() {
        if (isIncognitoActive) return
        val clipImageCandidate = findClipboardImageCandidate()
        scope.launch(Dispatchers.Main) {
            val added = withContext(Dispatchers.IO) {
                val cutoff = (System.currentTimeMillis() / 1000L) - 300L
                val recentShot = if (prefSuggestScreenshots) clipboardImageStore.findRecentScreenshot(cutoff) else null
                val shotCandidate = recentShot?.let {
                    ClipboardUriCandidate(
                        uri = it.uri,
                        mimeType = it.mimeType,
                        isScreenshot = true,
                        sourceKey = it.sourceKey
                    )
                }

                var changed = false
                for (candidate in listOfNotNull(clipImageCandidate, shotCandidate)) {
                    val existing = clipboardHistoryManager.getEntries()
                        .firstOrNull { it.isImage && it.sourceKey == candidate.sourceKey }
                    if (existing?.imageFileName != null && clipboardImageStore.getContentUri(existing.imageFileName) != null) {
                        continue
                    }
                    val ingested = clipboardImageStore.ingestFromUri(
                        sourceUri = candidate.uri,
                        mimeType = candidate.mimeType,
                        isScreenshot = candidate.isScreenshot,
                        sourceKey = candidate.sourceKey
                    )
                    if (ingested != null) {
                        clipboardHistoryManager.addImageEntry(
                            fileName = ingested.fileName,
                            mimeType = ingested.mimeType,
                            isScreenshot = ingested.isScreenshot,
                            sourceKey = ingested.sourceKey
                        )
                        changed = true
                        break
                    }
                }
                changed
            }
            if (added && ::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.visibility == View.VISIBLE) {
                renderClipboardHistory()
            }
        }
    }

    private fun getClipboardSuggestionText(): String? {
        return try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (clipboard != null && clipboard.hasPrimaryClip()) {
                val desc = clipboard.primaryClipDescription
                val clipTimestamp = desc?.timestamp ?: 0L
                val now = System.currentTimeMillis()
                if (clipTimestamp > 0L && (now - clipTimestamp) > 300_000L) {
                    return null
                }
                val clip = clipboard.primaryClip
                if (clip != null && clip.itemCount > 0) {
                    val text = clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
                    if (!text.isNullOrBlank() && text != lastConsumedClip) {
                        text
                    } else null
                } else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private data class ClipboardUriCandidate(
        val uri: Uri,
        val mimeType: String,
        val isScreenshot: Boolean,
        val sourceKey: String
    )

    private fun findClipboardImageCandidate(): ClipboardUriCandidate? {
        return try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (clipboard != null && clipboard.hasPrimaryClip()) {
                val desc = clipboard.primaryClipDescription
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && desc != null) {
                    val isSensitive = desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) ?: false
                    if (isSensitive) return null
                }
                val clipTimestamp = desc?.timestamp ?: 0L
                val now = System.currentTimeMillis()
                if (clipTimestamp > 0L && (now - clipTimestamp) > 300_000L) {
                    return null
                }
                val clip = clipboard.primaryClip ?: return null
                for (itemIdx in 0 until clip.itemCount) {
                    val item = clip.getItemAt(itemIdx)
                    val uri = item?.uri ?: continue

                    var descMime: String? = null
                    var hasImageWildcard = false
                    if (desc != null) {
                        for (i in 0 until desc.mimeTypeCount) {
                            val t = desc.getMimeType(i)
                            if (t.equals("image/*", ignoreCase = true)) {
                                hasImageWildcard = true
                            } else if (t.startsWith("image/", ignoreCase = true)) {
                                descMime = clipboardImageStore.normalizeConcreteMimeType(t) ?: t
                                break
                            }
                        }
                    }

                    val resolvedType = contentResolver.getType(uri)
                    val concreteResolved = clipboardImageStore.normalizeConcreteMimeType(resolvedType)
                    val mimeType = concreteResolved
                        ?: descMime
                        ?: if (hasImageWildcard || resolvedType?.startsWith("image/", ignoreCase = true) == true) "image/*" else null

                    if (mimeType != null) {
                        val descLabel = desc?.label?.toString() ?: ""
                        val isShot = clipboardImageStore.isScreenshotUri(uri) ||
                            descLabel.contains("screenshot", ignoreCase = true) ||
                            descLabel.contains("captura", ignoreCase = true) ||
                            descLabel.contains("print", ignoreCase = true)
                        return ClipboardUriCandidate(
                            uri = uri,
                            mimeType = mimeType,
                            isScreenshot = isShot,
                            sourceKey = "cb:$uri"
                        )
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun performCopy() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)?.toString()
        ic.performContextMenuAction(android.R.id.copy)
        playClickFeedback()
        triggerVibration(isSpecial = true)
        if (!selected.isNullOrBlank()) {
            val editorInfo = currentInputEditorInfo
            if (!isIncognitoActive && (editorInfo == null || !isPrivateOrPassword(editorInfo))) {
                clipboardHistoryManager.addEntry(selected)
                if (::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.visibility == View.VISIBLE) {
                    renderClipboardHistory()
                }
            }
            Toast.makeText(this, "Copiado", Toast.LENGTH_SHORT).show()
        } else {
            mainHandler.postDelayed({
                syncSystemClipboardToHistory()
                if (::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.visibility == View.VISIBLE) {
                    renderClipboardHistory()
                }
            }, 120L)
            Toast.makeText(this, "Copiado", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performCut() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)?.toString()
        ic.performContextMenuAction(android.R.id.cut)
        playClickFeedback()
        triggerVibration(isSpecial = true)
        composingBuffer.setLength(0)
        lastAutocorrection = null
        lastUndoneWord = null
        justCommittedSpace = false
        if (!selected.isNullOrBlank()) {
            val editorInfo = currentInputEditorInfo
            if (!isIncognitoActive && (editorInfo == null || !isPrivateOrPassword(editorInfo))) {
                clipboardHistoryManager.addEntry(selected)
                if (::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.visibility == View.VISIBLE) {
                    renderClipboardHistory()
                }
            }
            Toast.makeText(this, "Recortado", Toast.LENGTH_SHORT).show()
        } else {
            mainHandler.postDelayed({
                syncSystemClipboardToHistory()
                if (::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.visibility == View.VISIBLE) {
                    renderClipboardHistory()
                }
            }, 120L)
            Toast.makeText(this, "Recortado", Toast.LENGTH_SHORT).show()
        }
    }

    private fun performPaste() {
        val ic = currentInputConnection ?: return
        val text = getSystemClipboardText()
        if (!text.isNullOrBlank()) {
            ic.beginBatchEdit()
            localEditCount++
            ic.commitText(text, 1)
            ic.endBatchEdit()
            composingBuffer.setLength(0)
            lastAutocorrection = null
            lastUndoneWord = null
            lastCommittedWord = text
            justCommittedSpace = false
            lastConsumedClip = text
            playClickFeedback()
            triggerVibration()
            hideClipboardPill()
            hideClipboardHistory()
            Toast.makeText(this, "Colado", Toast.LENGTH_SHORT).show()
            return
        }

        val info = currentInputEditorInfo
        val supportsImages = info != null && EditorInfoCompat.getContentMimeTypes(info).isNotEmpty()
        val pendingImage = lastClipboardImage
        if (supportsImages && pendingImage != null) {
            commitClipboardImage(pendingImage)
            return
        }

        val clipImage = if (supportsImages) findClipboardImageCandidate() else null
        if (clipImage != null) {
            scope.launch(Dispatchers.Main) {
                val cached = withContext(Dispatchers.IO) {
                    val existing = clipboardHistoryManager.getEntries()
                        .firstOrNull { it.isImage && it.sourceKey == clipImage.sourceKey }
                    if (existing?.imageFileName != null && clipboardImageStore.getContentUri(existing.imageFileName) != null) {
                        CachedClipboardImage(
                            fileName = existing.imageFileName,
                            contentUri = clipboardImageStore.getContentUri(existing.imageFileName)!!,
                            mimeType = existing.mimeType ?: clipImage.mimeType,
                            isScreenshot = existing.isScreenshot,
                            sourceKey = clipImage.sourceKey,
                            timestamp = existing.timestamp
                        )
                    } else {
                        clipboardImageStore.ingestFromUri(
                            sourceUri = clipImage.uri,
                            mimeType = clipImage.mimeType,
                            isScreenshot = clipImage.isScreenshot,
                            sourceKey = clipImage.sourceKey
                        )?.also { ingested ->
                            clipboardHistoryManager.addImageEntry(
                                fileName = ingested.fileName,
                                mimeType = ingested.mimeType,
                                isScreenshot = ingested.isScreenshot,
                                sourceKey = ingested.sourceKey
                            )
                        }
                    }
                }
                if (cached != null) {
                    commitClipboardImage(cached)
                } else {
                    currentInputConnection?.performContextMenuAction(android.R.id.paste)
                    playClickFeedback()
                    triggerVibration()
                    hideClipboardPill()
                    hideClipboardHistory()
                }
            }
            return
        }

        ic.performContextMenuAction(android.R.id.paste)
        playClickFeedback()
        triggerVibration()
        hideClipboardPill()
        hideClipboardHistory()
    }

    private fun performSelectAll() {
        val ic = currentInputConnection ?: return
        ic.performContextMenuAction(android.R.id.selectAll)
        playClickFeedback()
        triggerVibration(isSpecial = true)
    }

    private fun registerScreenshotObserver() {
        if (screenshotObserver != null) return
        if (!clipboardImageStore.hasImageMediaPermission()) return
        try {
            screenshotObserver = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    super.onChange(selfChange, uri)
                    if (prefSuggestScreenshots && isInputViewShown && !isIncognitoActive) {
                        mainHandler.postDelayed({
                            if (isInputViewShown) checkAndShowClipboardSuggestions()
                        }, 350L)
                        mainHandler.postDelayed({
                            if (isInputViewShown && lastClipboardImage == null) {
                                checkAndShowClipboardSuggestions()
                            }
                        }, 1300L)
                        mainHandler.postDelayed({
                            if (isInputViewShown && lastClipboardImage == null) {
                                checkAndShowClipboardSuggestions()
                            }
                        }, 2600L)
                    }
                }
            }
            contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                screenshotObserver!!
            )
        } catch (_: Exception) {}
    }

    private fun unregisterScreenshotObserver() {
        screenshotObserver?.let {
            try {
                contentResolver.unregisterContentObserver(it)
            } catch (_: Exception) {}
            screenshotObserver = null
        }
    }

    private fun commitClipboardImage(image: CachedClipboardImage) {
        commitUriImage(
            fileName = image.fileName,
            contentUri = image.contentUri,
            mimeType = image.mimeType,
            isScreenshot = image.isScreenshot,
            sourceKey = image.sourceKey
        )
    }

    private fun commitClipboardEntryImage(entry: ClipboardEntry) {
        val fileName = entry.imageFileName ?: return
        val uri = clipboardImageStore.getContentUri(fileName)
        if (uri == null) {
            Toast.makeText(this, "Imagem não está mais disponível no cache", Toast.LENGTH_SHORT).show()
            return
        }
        commitUriImage(
            fileName = fileName,
            contentUri = uri,
            mimeType = entry.mimeType ?: "image/png",
            isScreenshot = entry.isScreenshot,
            sourceKey = entry.sourceKey ?: fileName
        )
    }

    private fun commitUriImage(
        fileName: String?,
        contentUri: Uri,
        mimeType: String,
        isScreenshot: Boolean,
        sourceKey: String
    ) {
        val initialIc = currentInputConnection ?: return
        val initialInfo = currentInputEditorInfo ?: return

        val supportedMimes = EditorInfoCompat.getContentMimeTypes(initialInfo)
        if (supportedMimes.isEmpty()) {
            Toast.makeText(this, "Este campo aceita apenas texto", Toast.LENGTH_SHORT).show()
            hideClipboardPill()
            return
        }

        scope.launch(Dispatchers.Main) {
            val prepared = withContext(Dispatchers.IO) {
                if (!fileName.isNullOrBlank()) {
                    clipboardImageStore.prepareForSupportedMimes(fileName, mimeType, supportedMimes)
                } else {
                    val concrete = clipboardImageStore.normalizeConcreteMimeType(mimeType) ?: "image/png"
                    val matched = supportedMimes.firstOrNull { ClipDescription.compareMimeTypes(concrete, it) }
                        ?: if (concrete == "image/jpeg") supportedMimes.firstOrNull { it.equals("image/jpg", ignoreCase = true) } else null
                    matched?.let { PreparedCommitImage(contentUri, if (it.equals("image/jpg", ignoreCase = true)) it else concrete) }
                }
            }

            if (prepared == null) {
                Toast.makeText(this@StitchKeyboardService, "Este aplicativo não aceita este formato de imagem", Toast.LENGTH_SHORT).show()
                hideClipboardPill()
                return@launch
            }

            val ic = currentInputConnection ?: initialIc
            val info = currentInputEditorInfo ?: initialInfo
            val label = if (isScreenshot) "Captura de tela" else "Imagem copiada"
            val description = ClipDescription(label, arrayOf(prepared.mimeType))
            val contentInfo = InputContentInfoCompat(prepared.contentUri, description, null)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION
            } else 0

            try {
                val targetPkg = info.packageName
                if (!targetPkg.isNullOrBlank()) {
                    try {
                        grantUriPermission(targetPkg, prepared.contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } catch (_: Exception) {}
                }

                val committed = InputConnectionCompat.commitContent(ic, info, contentInfo, flags, null)
                if (committed) {
                    triggerVibration()
                    playClickFeedback()
                    lastConsumedImageKey = sourceKey
                    lastClipboardImage = null
                    hideClipboardPill()
                    hideClipboardHistory()
                } else {
                    Toast.makeText(this@StitchKeyboardService, "Este aplicativo recusou a imagem", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(this@StitchKeyboardService, "Não foi possível colar a imagem", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun resolveOrIngestCandidate(candidate: ClipboardUriCandidate): CachedClipboardImage? {
        if (candidate.sourceKey == lastConsumedImageKey || candidate.sourceKey == dismissedScreenshotKey) {
            return null
        }

        val existingEntry = clipboardHistoryManager.getEntries()
            .firstOrNull { it.isImage && it.sourceKey == candidate.sourceKey }
        if (existingEntry?.imageFileName != null) {
            val uri = clipboardImageStore.getContentUri(existingEntry.imageFileName)
            if (uri != null) {
                val existingFile = clipboardImageStore.getFile(existingEntry.imageFileName)
                val concreteMime = clipboardImageStore.detectFileMimeType(existingFile)
                    ?: clipboardImageStore.normalizeConcreteMimeType(existingEntry.mimeType)
                    ?: clipboardImageStore.normalizeConcreteMimeType(candidate.mimeType)
                    ?: "image/png"
                return CachedClipboardImage(
                    fileName = existingEntry.imageFileName,
                    contentUri = uri,
                    mimeType = concreteMime,
                    isScreenshot = existingEntry.isScreenshot || candidate.isScreenshot,
                    sourceKey = candidate.sourceKey,
                    timestamp = existingEntry.timestamp
                )
            }
        }

        val ingested = clipboardImageStore.ingestFromUri(
            sourceUri = candidate.uri,
            mimeType = candidate.mimeType,
            isScreenshot = candidate.isScreenshot,
            sourceKey = candidate.sourceKey
        ) ?: return null

        clipboardHistoryManager.addImageEntry(
            fileName = ingested.fileName,
            mimeType = ingested.mimeType,
            isScreenshot = ingested.isScreenshot,
            sourceKey = ingested.sourceKey
        )
        return ingested
    }

    private fun checkAndShowClipboardSuggestions() {
        val editorInfo = currentInputEditorInfo
        if (isIncognitoActive) {
            hideClipboardPill()
            return
        }

        clipboardCheckJob?.cancel()
        clipboardCheckJob = scope.launch(Dispatchers.Main) {
            val textCandidate = getClipboardSuggestionText()
            val clipImageCandidate = findClipboardImageCandidate()

            val cachedImageResult: Pair<CachedClipboardImage, android.graphics.Bitmap?>? = withContext(Dispatchers.IO) {
                syncSystemClipboardToHistory()

                var cached: CachedClipboardImage? = if (clipImageCandidate != null) {
                    resolveOrIngestCandidate(clipImageCandidate)
                } else null

                if (cached == null && prefSuggestScreenshots) {
                    val cutoff = (System.currentTimeMillis() / 1000L) - 300L
                    val shot = clipboardImageStore.findRecentScreenshot(cutoff)
                    if (shot != null) {
                        val shotCandidate = ClipboardUriCandidate(
                            uri = shot.uri,
                            mimeType = shot.mimeType,
                            isScreenshot = true,
                            sourceKey = shot.sourceKey
                        )
                        cached = resolveOrIngestCandidate(shotCandidate)
                    }
                }

                if (cached == null) return@withContext null

                val thumb = clipboardImageStore.loadThumbnail(cached.fileName, 96)
                Pair(cached, thumb)
            }

            val viewVisible = isInputViewShown || (::keyboardRoot.isInitialized && keyboardRoot.isShown)
            if (!viewVisible || composingBuffer.isNotEmpty() || inlineAutofillManager.hasSuggestions()) {
                return@launch
            }

            lastClipboardText = textCandidate
            lastClipboardImage = cachedImageResult?.first

            val hasText = !lastClipboardText.isNullOrBlank() && lastClipboardText != lastConsumedClip
            val hasImage = lastClipboardImage != null && lastClipboardImage?.sourceKey != lastConsumedImageKey

            if (!hasText && !hasImage) {
                hideClipboardPill()
                return@launch
            }

            val container = clipboardContainer ?: return@launch

            if (hasText) {
                val clipText = lastClipboardText!!
                val display = if (isPrivateOrPassword(editorInfo)) {
                    "Colar"
                } else {
                    val singleLine = clipText.replace("\n", " ").replace("\r", "").trim()
                    val trimmed = if (singleLine.length > 20) singleLine.take(18) + "…" else singleLine
                    "Colar: $trimmed"
                }
                clipboardTextLabel?.text = display
                clipboardTextPill?.visibility = View.VISIBLE
            } else {
                clipboardTextPill?.visibility = View.GONE
            }

            if (hasImage) {
                val img = lastClipboardImage!!
                val thumb = cachedImageResult?.second
                if (thumb != null && clipboardImageThumb != null) {
                    clipboardImageThumb?.setImageBitmap(thumb)
                    clipboardImageThumb?.visibility = View.VISIBLE
                    clipboardImageIcon?.visibility = View.GONE
                } else {
                    clipboardImageThumb?.visibility = View.GONE
                    clipboardImageIcon?.visibility = View.VISIBLE
                }
                clipboardImageLabel?.text = if (img.isScreenshot) "Colar print" else "Colar foto"
                clipboardImagePill?.visibility = View.VISIBLE
            } else {
                clipboardImagePill?.visibility = View.GONE
            }

            container.alpha = 1f
            container.visibility = View.VISIBLE
            suggestionContainer?.visibility = View.GONE
            topCommandsBar?.visibility = View.GONE
            inlineAutofillContainer?.visibility = View.GONE
            dragPill?.alpha = 0f
            dragPill?.visibility = View.GONE

            clipboardDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            clipboardDismissRunnable = Runnable {
                hideClipboardPill()
                lastClipboardText = null
                lastClipboardImage = null
            }
            mainHandler.postDelayed(clipboardDismissRunnable!!, 15_000L)
        }
    }

    private fun hideClipboardPill() {
        clipboardDismissRunnable?.let {
            mainHandler.removeCallbacks(it)
            clipboardDismissRunnable = null
        }
        if (clipboardContainer?.visibility != View.GONE) {
            clipboardContainer?.visibility = View.GONE
        }
        clipboardTextPill?.visibility = View.GONE
        clipboardImagePill?.visibility = View.GONE
        val hasSuggestions = (suggestion1?.text?.isNotEmpty() == true) ||
            (suggestion2?.text?.isNotEmpty() == true) ||
            (suggestion3?.text?.isNotEmpty() == true)
        if (isIncognitoActive) {
            dragPill?.visibility = View.GONE
            dragPill?.alpha = 0f
            incognitoBadge?.visibility = if (hasSuggestions) View.GONE else View.VISIBLE
            incognitoIconIndicator?.visibility = if (hasSuggestions) View.VISIBLE else View.GONE
        } else {
            incognitoBadge?.visibility = View.GONE
            incognitoIconIndicator?.visibility = View.GONE
            dragPill?.visibility = View.GONE
        }
        updateTopStripVisibility()
    }

    private fun scheduleAsyncPrediction(
        word: String,
        previousWord: String? = lastCommittedWord,
        prevPrevWord: String? = secondLastCommittedWord
    ) {
        if (!::keyboardRoot.isInitialized) return
        val editorInfo = currentInputEditorInfo
        if (editorInfo != null && isPasswordField(editorInfo)) {
            clearPredictionsUi()
            return
        }

        val beforeText = currentInputConnection?.getTextBeforeCursor(40, 0)?.toString() ?: ""
        val calc = InlineCalculatorEngine.tryEvaluate(beforeText)
        if (calc != null) {
            predictionJob?.cancel()
            if (ghostTextManager.hasActiveGhost()) {
                ghostTextManager.clearGhostText(currentInputConnection) { delta -> localEditCount += delta }
                syncGhostPlaneFlag()
            }
            updateSuggestionView(suggestion1, calc.expression)
            updateSuggestionView(suggestion2, "= ${calc.formatted}")
            updateSuggestionView(suggestion3, calc.formatted)
            updateTopStripVisibility()
            return
        }

        if (beforeText.endsWith("@") || beforeText.trim() == "@") {
            aiWatcherJob?.cancel()
            predictionJob?.cancel()
            activeAiSuggestion = null
            if (ghostTextManager.hasActiveGhost()) {
                ghostTextManager.clearGhostText(currentInputConnection) { delta -> localEditCount += delta }
                syncGhostPlaneFlag()
            }
            updateSuggestionView(suggestion1, "@corrigir")
            updateSuggestionView(suggestion2, "@versiculo")
            updateSuggestionView(suggestion3, "@ia")
            updateTopStripVisibility()
            return
        }

        if (word.isEmpty() && composingBuffer.isEmpty()) {
            scheduleParticipativeAiWatcher()
        } else {
            aiWatcherJob?.cancel()
        }

        if (word.isEmpty()) {
            predictionJob?.cancel()
            lastQueriedWord = ""
            if (ghostTextManager.hasActiveGhost()) {
                ghostTextManager.clearGhostText(currentInputConnection) { delta -> localEditCount += delta }
                syncGhostPlaneFlag()
            }
            if (!previousWord.isNullOrEmpty()) {
                predictionJob = scope.launch(Dispatchers.Default) {
                    val predictions = predictionEngine.getPredictions("", previousWord, prevPrevWord)
                    val (left, center, right) = when (predictions.size) {
                        0 -> Triple("", "", "")
                        1 -> Triple("", predictions[0], "")
                        2 -> Triple(predictions[1], predictions[0], "")
                        else -> Triple(predictions[1], predictions[0], predictions[2])
                    }

                    withContext(Dispatchers.Main) {
                        activeAiSuggestion = null
                        configureAiBannerLayout(false)
                        updateSuggestionView(suggestion1, left)
                        updateSuggestionView(suggestion2, center)
                        updateSuggestionView(suggestion3, right)
                        val hasSuggestions = center.isNotEmpty() || left.isNotEmpty() || right.isNotEmpty()
                        if (isIncognitoActive) {
                            dragPill?.alpha = 0f
                            dragPill?.visibility = View.GONE
                            incognitoBadge?.visibility = if (hasSuggestions) View.GONE else View.VISIBLE
                            incognitoIconIndicator?.visibility = if (hasSuggestions) View.VISIBLE else View.GONE
                        } else {
                            incognitoBadge?.visibility = View.GONE
                            incognitoIconIndicator?.visibility = View.GONE
                            dragPill?.visibility = View.GONE
                        }
                        updateTopStripVisibility()
                    }
                }
            } else {
                clearPredictionsUi()
            }
            return
        }

        hideClipboardPill()

        val matchingSnippets = snippetManager.findMatchingSnippets(word)
        if (matchingSnippets.isNotEmpty()) {
            predictionJob?.cancel()
            if (ghostTextManager.hasActiveGhost()) {
                ghostTextManager.clearGhostText(currentInputConnection) { delta -> localEditCount += delta }
                syncGhostPlaneFlag()
            }
            val exactMatch = matchingSnippets.find { it.first.equals(word, ignoreCase = true) }

            if (exactMatch != null) {
                configureAiBannerLayout(false)
                updateSuggestionView(suggestion1, exactMatch.first)
                updateSuggestionView(suggestion2, exactMatch.second)
                val extraMatch = matchingSnippets.find { it.first != exactMatch.first }
                updateSuggestionView(suggestion3, extraMatch?.first ?: "📋 Atalho")
            } else if (matchingSnippets.size == 1) {
                configureAiBannerLayout(false)
                val single = matchingSnippets[0]
                updateSuggestionView(suggestion1, single.first)
                updateSuggestionView(suggestion2, single.second)
                updateSuggestionView(suggestion3, "📋 Atalho")
            } else {
                configureAiBannerLayout(false)
                updateSuggestionView(suggestion1, matchingSnippets[0].first)
                updateSuggestionView(suggestion2, matchingSnippets.getOrNull(1)?.first ?: matchingSnippets[0].second)
                updateSuggestionView(suggestion3, matchingSnippets.getOrNull(2)?.first ?: "📋 Atalho")
            }
            if (isIncognitoActive) {
                dragPill?.alpha = 0f
                dragPill?.visibility = View.GONE
                incognitoBadge?.visibility = View.GONE
                incognitoIconIndicator?.visibility = View.VISIBLE
            } else {
                incognitoBadge?.visibility = View.GONE
                incognitoIconIndicator?.visibility = View.GONE
                dragPill?.visibility = View.GONE
            }
            updateTopStripVisibility()
            return
        }

        val queryKey = "${prevPrevWord.orEmpty()}|${previousWord.orEmpty()}|$word"
        if (queryKey == lastQueriedWord && word.isNotEmpty()) {
            return
        }
        lastQueriedWord = queryKey

        val ghostAllowed = prefGhostTyping && word.length >= 2 &&
            !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)

        predictionJob?.cancel()
        predictionJob = scope.launch(Dispatchers.Default) {
            val predictions = predictionEngine.getPredictions(word, previousWord, prevPrevWord)
            val ghostCandidate = if (ghostAllowed) {
                predictionEngine.getGhostCompletion(word, previousWord, prevPrevWord)
            } else null

            val (left, center, right) = when (predictions.size) {
                0 -> Triple("", "", "")
                1 -> Triple("", predictions[0], "")
                2 -> Triple(predictions[1], predictions[0], "")
                else -> Triple(predictions[1], predictions[0], predictions[2])
            }

            withContext(Dispatchers.Main) {
                activeAiSuggestion = null
                configureAiBannerLayout(false)
                updateSuggestionView(suggestion1, left)
                updateSuggestionView(suggestion2, center)
                updateSuggestionView(suggestion3, right)
                if (ghostCandidate != null && composingBuffer.toString().equals(word, ignoreCase = true)) {
                    ghostTextManager.updateGhostText(currentInputConnection, word, ghostCandidate.fullWord) { delta ->
                        localEditCount += delta
                    }
                } else if (ghostTextManager.hasActiveGhost()) {
                    ghostTextManager.clearGhostText(currentInputConnection) { delta ->
                        localEditCount += delta
                    }
                }
                syncGhostPlaneFlag()

                val hasSuggestions = center.isNotEmpty() || left.isNotEmpty() || right.isNotEmpty()
                if (isIncognitoActive) {
                    dragPill?.alpha = 0f
                    dragPill?.visibility = View.GONE
                    incognitoBadge?.visibility = if (hasSuggestions) View.GONE else View.VISIBLE
                    incognitoIconIndicator?.visibility = if (hasSuggestions) View.VISIBLE else View.GONE
                } else {
                    incognitoBadge?.visibility = View.GONE
                    incognitoIconIndicator?.visibility = View.GONE
                    dragPill?.visibility = View.GONE
                }
                updateTopStripVisibility()
            }
        }
    }

    private fun configureAiBannerLayout(isAiMode: Boolean) {
        if (isAiBannerLayoutActive == isAiMode) return
        isAiBannerLayoutActive = isAiMode
        val density = resources.displayMetrics.density
        val s1 = suggestion1
        val s2 = suggestion2
        val s3 = suggestion3

        if (isAiMode) {
            s2?.let { tv ->
                val lp = (tv.layoutParams as? LinearLayout.LayoutParams)
                    ?: LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                lp.width = 0
                lp.weight = 1f
                lp.height = LinearLayout.LayoutParams.WRAP_CONTENT
                tv.layoutParams = lp
                tv.maxLines = 2
                tv.ellipsize = TextUtils.TruncateAt.END
                tv.textSize = 13.5f
                val padH = (12 * density).toInt()
                val padV = (5 * density).toInt()
                tv.setPadding(padH, padV, padH, padV)
            }
            s3?.let { tv ->
                val lp = (tv.layoutParams as? LinearLayout.LayoutParams)
                    ?: LinearLayout.LayoutParams((36 * density).toInt(), (36 * density).toInt(), 0f)
                lp.width = (36 * density).toInt()
                lp.weight = 0f
                lp.height = (36 * density).toInt()
                tv.layoutParams = lp
                tv.maxLines = 1
                tv.textSize = 14f
                tv.setPadding(0, 0, 0, 0)
            }
        } else {
            val padH = (6 * density).toInt()
            val padV = (2 * density).toInt()
            listOf(s1, s2, s3).forEach { tv ->
                tv?.let {
                    val lp = (it.layoutParams as? LinearLayout.LayoutParams)
                        ?: LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    lp.width = 0
                    lp.weight = 1f
                    lp.height = LinearLayout.LayoutParams.WRAP_CONTENT
                    it.layoutParams = lp
                    it.maxLines = 1
                    it.ellipsize = TextUtils.TruncateAt.END
                    it.textSize = 15f
                    it.setPadding(padH, padV, padH, padV)
                }
            }
        }
    }

    private fun scheduleParticipativeAiWatcher() {
        aiWatcherJob?.cancel()
        val sp = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
        val isAiActive = sp.getBoolean("PREF_AI_PARTICIPATIVE", prefAiParticipative)
        prefAiParticipative = isAiActive

        if (!isAiActive || isPrivateOrPassword(currentInputEditorInfo)) return
        if (composingBuffer.isNotEmpty()) return

        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(1000, 0)?.toString() ?: ""
        val textAfter = ic.getTextAfterCursor(1000, 0)?.toString() ?: ""

        val trigger = ParticipativeAiEngine.parseTrigger(
            textBefore = textBefore,
            textAfter = textAfter,
            selectedText = null,
            isPassiveModeEnabled = false
        )
        if (trigger == null || trigger.matchedTag.isEmpty()) {
            if (!isAiBannerLayoutActive) {
                activeAiSuggestion = null
            }
            return
        }

        val querySignature = "${trigger.mode}|${trigger.targetSpanText}"
        if (querySignature == lastAiQuery) return

        aiWatcherJob = scope.launch(Dispatchers.Main) {
            delay(prefAiDebounceMs)
            if (composingBuffer.isNotEmpty()) return@launch

            val checkBefore = currentInputConnection?.getTextBeforeCursor(1000, 0)?.toString() ?: ""
            val checkAfter = currentInputConnection?.getTextAfterCursor(1000, 0)?.toString() ?: ""
            val checkCombined = checkBefore + checkAfter

            if (trigger.targetSpanText.isNotEmpty() && !checkCombined.contains(trigger.targetSpanText)) {
                return@launch
            }

            val apiKey = getActiveAiApiKey()
            if (apiKey.isBlank()) {
                predictionJob?.cancel()
                val providerName = if (prefAiProvider.equals("gemini", ignoreCase = true)) "Gemini" else "Groq"
                val msg = "⚙️ Configure a chave $providerName nas opções"
                configureAiBannerLayout(true)
                updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
                updateSuggestionView(suggestion2, msg)
                updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
                updateTopStripVisibility()
                activeAiSuggestion = AiSuggestionResult(
                    originalText = trigger.userContent,
                    targetSpanText = trigger.targetSpanText,
                    suggestionText = msg,
                    displayLabel = msg,
                    mode = trigger.mode,
                    deleteBeforeCount = 0,
                    deleteAfterCount = 0,
                    isError = true
                )
                return@launch
            }

            val loadingLabel = when (trigger.mode) {
                AiIntentMode.BIBLE_VERSE_LOOKUP -> "📖 Buscando versículo..."
                AiIntentMode.GRAMMAR_CORRECTION -> "🪄 Analisando frase..."
                AiIntentMode.SEMANTIC_REPAIR -> "🪄 Revisando texto..."
                AiIntentMode.SMART_ASSISTANT -> "⚡ Consultando IA..."
            }
            predictionJob?.cancel()
            activeAiSuggestion = null
            configureAiBannerLayout(true)
            updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
            updateSuggestionView(suggestion2, loadingLabel)
            updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
            updateTopStripVisibility()

            val styleDirective = if (prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)) {
                predictionEngine.adaptationManager.buildAiStyleDirective()
            } else null

            val result = withContext(Dispatchers.IO) {
                ParticipativeAiEngine.processText(
                    textBefore = checkBefore,
                    textAfter = checkAfter,
                    selectedText = null,
                    isPassiveModeEnabled = false,
                    provider = prefAiProvider,
                    apiKey = apiKey,
                    styleDirective = styleDirective
                )
            }

            if (!isAiBannerLayoutActive) return@launch

            if (result != null) {
                if (composingBuffer.isNotEmpty()) return@launch
                val nowBefore = currentInputConnection?.getTextBeforeCursor(1000, 0)?.toString() ?: ""
                val nowAfter = currentInputConnection?.getTextAfterCursor(1000, 0)?.toString() ?: ""
                val nowCombined = nowBefore + nowAfter
                if (result.targetSpanText.isNotEmpty() && !nowCombined.contains(result.targetSpanText)) {
                    return@launch
                }

                if (result.isError) {
                    lastAiQuery = null
                    activeAiSuggestion = result
                    predictionJob?.cancel()
                    configureAiBannerLayout(true)
                    updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
                    updateSuggestionView(suggestion2, result.displayLabel)
                    updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
                    updateTopStripVisibility()
                } else if (!result.suggestionText.equals(result.originalText, ignoreCase = true)) {
                    lastAiQuery = querySignature
                    activeAiSuggestion = result
                    predictionJob?.cancel()
                    configureAiBannerLayout(true)
                    updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
                    updateSuggestionView(suggestion2, result.displayLabel)
                    updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
                    updateTopStripVisibility()
                } else {
                    lastAiQuery = querySignature
                    clearPredictionsUi()
                }
            } else {
                lastAiQuery = null
                clearPredictionsUi()
            }
        }
    }

    private fun triggerAiWandAction() {
        playClickFeedback()
        triggerVibration(isSpecial = true)

        val sp = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
        prefAiParticipative = sp.getBoolean("PREF_AI_PARTICIPATIVE", prefAiParticipative)
        if (!prefAiParticipative) {
            try {
                val intent = Intent(this, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            } catch (_: Exception) {}
            return
        }

        if (isPrivateOrPassword(currentInputEditorInfo)) {
            Toast.makeText(this, "IA desativada em modo privado/senha", Toast.LENGTH_SHORT).show()
            return
        }

        val apiKey = getActiveAiApiKey()
        if (apiKey.isBlank()) {
            aiWatcherJob?.cancel()
            predictionJob?.cancel()
            aiInfoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            val providerName = if (prefAiProvider.equals("gemini", ignoreCase = true)) "Gemini" else "Groq"
            val msg = "⚙️ Configure a chave $providerName nas opções"
            configureAiBannerLayout(true)
            updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
            updateSuggestionView(suggestion2, msg)
            updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
            updateTopStripVisibility()
            activeAiSuggestion = AiSuggestionResult(
                originalText = "",
                targetSpanText = "",
                suggestionText = msg,
                displayLabel = msg,
                mode = AiIntentMode.GRAMMAR_CORRECTION,
                deleteBeforeCount = 0,
                deleteAfterCount = 0,
                isError = true
            )
            return
        }

        val ic = currentInputConnection ?: return
        val selectedText = ic.getSelectedText(0)?.toString()
        val textBefore = ic.getTextBeforeCursor(1000, 0)?.toString() ?: ""
        val textAfter = ic.getTextAfterCursor(1000, 0)?.toString() ?: ""

        val trigger = ParticipativeAiEngine.parseTrigger(
            textBefore = textBefore,
            textAfter = textAfter,
            selectedText = selectedText,
            isPassiveModeEnabled = true,
            minPassiveLength = 2,
            allowTrailingSentence = true
        )

        if (trigger == null) {
            Toast.makeText(this, "Digite ou selecione um texto para revisar", Toast.LENGTH_SHORT).show()
            return
        }

        aiWatcherJob?.cancel()
        predictionJob?.cancel()
        aiInfoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        aiUndoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        composingBuffer.setLength(0)

        val loadingLabel = when (trigger.mode) {
            AiIntentMode.BIBLE_VERSE_LOOKUP -> "📖 Buscando versículo..."
            AiIntentMode.SMART_ASSISTANT -> "⚡ Consultando IA..."
            AiIntentMode.GRAMMAR_CORRECTION,
            AiIntentMode.SEMANTIC_REPAIR -> "🪄 Revisando texto..."
        }

        activeAiSuggestion = null
        configureAiBannerLayout(true)
        updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
        updateSuggestionView(suggestion2, loadingLabel)
        updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
        updateTopStripVisibility()

        val styleDirective = if (prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)) {
            predictionEngine.adaptationManager.buildAiStyleDirective()
        } else null

        aiWatcherJob = scope.launch(Dispatchers.Main) {
            val result = withContext(Dispatchers.IO) {
                ParticipativeAiEngine.processText(
                    textBefore = textBefore,
                    textAfter = textAfter,
                    selectedText = selectedText,
                    isPassiveModeEnabled = true,
                    provider = prefAiProvider,
                    apiKey = apiKey,
                    minPassiveLength = 2,
                    allowTrailingSentence = true,
                    styleDirective = styleDirective
                )
            }

            if (!isAiBannerLayoutActive) return@launch

            if (result != null) {
                if (result.isError || !result.suggestionText.equals(result.originalText, ignoreCase = true)) {
                    activeAiSuggestion = result
                    configureAiBannerLayout(true)
                    updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
                    updateSuggestionView(suggestion2, result.displayLabel)
                    updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
                    updateTopStripVisibility()
                } else {
                    showAiAlreadyCorrectPill()
                }
            } else {
                showAiAlreadyCorrectPill()
            }
        }
    }

    private fun showAiAlreadyCorrectPill() {
        activeAiSuggestion = null
        configureAiBannerLayout(true)
        updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
        updateSuggestionView(suggestion2, "✓ Texto já está correto")
        updateSuggestionView(suggestion3, "✕", hideWhenEmpty = false)
        updateTopStripVisibility()
        aiInfoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        aiInfoDismissRunnable = Runnable {
            if (suggestion2?.text?.toString() == "✓ Texto já está correto") {
                clearPredictionsUi()
            }
        }
        mainHandler.postDelayed(aiInfoDismissRunnable!!, 2200L)
    }

    private fun showAiUndoPill() {
        configureAiBannerLayout(true)
        updateSuggestionView(suggestion1, "", hideWhenEmpty = true)
        updateSuggestionView(suggestion2, "↩ Desfazer IA")
        updateSuggestionView(suggestion3, "", hideWhenEmpty = true)
        updateTopStripVisibility()
        aiUndoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        aiUndoDismissRunnable = Runnable {
            if (suggestion2?.text?.toString() == "↩ Desfazer IA") {
                clearPredictionsUi()
            }
        }
        mainHandler.postDelayed(aiUndoDismissRunnable!!, 5000L)
    }

    private fun updateSuggestionView(tv: TextView?, text: String, hideWhenEmpty: Boolean = false) {
        if (tv == null) return
        if (text.isEmpty()) {
            val targetVis = if (hideWhenEmpty) View.GONE else View.INVISIBLE
            if (tv.visibility != targetVis) tv.visibility = targetVis
            if (tv.text.isNotEmpty()) tv.text = ""
            if (tv == suggestion2) {
                tv.setBackgroundResource(android.R.color.transparent)
            }
        } else {
            if (tv.text != text) tv.text = text
            if (tv.visibility != View.VISIBLE) tv.visibility = View.VISIBLE
            if (tv == suggestion2) {
                val isAutocorrectGlow = text.startsWith("=") || text.startsWith("↩") ||
                    text.startsWith("✨") || text.startsWith("📖") || text.startsWith("⚡") ||
                    text.startsWith("⚠️") || text.startsWith("⚙️") ||
                    text.startsWith("🪄") || text.startsWith("✓") ||
                    (composingBuffer.isNotEmpty() && predictionEngine.getTopAutocorrect(composingBuffer.toString()) != null)
                if (isAutocorrectGlow) {
                    tv.setBackgroundResource(R.drawable.bg_autocorrect_glow_pill)
                } else {
                    tv.setBackgroundResource(android.R.color.transparent)
                }
            }
        }
    }

    private fun clearPredictionsUi() {
        predictionJob?.cancel()
        aiInfoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        aiInfoDismissRunnable = null
        lastQueriedWord = ""
        activeAiSuggestion = null
        if (ghostTextManager.hasActiveGhost()) {
            ghostTextManager.clearGhostText(currentInputConnection) { delta -> localEditCount += delta }
            syncGhostPlaneFlag()
        }
        configureAiBannerLayout(false)
        updateSuggestionView(suggestion1, "")
        updateSuggestionView(suggestion2, "")
        updateSuggestionView(suggestion3, "")
        if (isIncognitoActive) {
            hideClipboardPill()
            dragPill?.visibility = View.GONE
            dragPill?.alpha = 0f
            incognitoBadge?.visibility = View.VISIBLE
            incognitoIconIndicator?.visibility = View.GONE
        } else {
            incognitoBadge?.visibility = View.GONE
            incognitoIconIndicator?.visibility = View.GONE
            if (composingBuffer.isEmpty()) {
                checkAndShowClipboardSuggestions()
            } else {
                hideClipboardPill()
                dragPill?.visibility = View.GONE
            }
        }
        updateTopStripVisibility()
    }

    private fun updateTopStripVisibility() {
        if (isEmojiSearchMode || (::voiceRoot.isInitialized && voiceRoot.visibility == View.VISIBLE)) return

        keyAiWandTop?.visibility = if (prefAiParticipative) View.VISIBLE else View.GONE

        val hasAutofill = ::inlineAutofillManager.isInitialized &&
            inlineAutofillManager.hasSuggestions() &&
            composingBuffer.isEmpty() &&
            !isAiBannerLayoutActive

        val hasClipboardPill = clipboardContainer?.visibility == View.VISIBLE
        val hasSuggestions = (suggestion1?.text?.isNotEmpty() == true && suggestion1?.visibility == View.VISIBLE) ||
            (suggestion2?.text?.isNotEmpty() == true && suggestion2?.visibility == View.VISIBLE) ||
            (suggestion3?.text?.isNotEmpty() == true && suggestion3?.visibility == View.VISIBLE) ||
            composingBuffer.isNotEmpty()

        val s1Text = suggestion1?.text?.toString() ?: ""
        val s2Text = suggestion2?.text?.toString() ?: ""
        val isSpecialSuggestionStrip = s2Text.startsWith("=") || s2Text.startsWith("↩") || s1Text == "@corrigir"
        keyAiWandStrip?.visibility = if (
            prefAiParticipative &&
            !isIncognitoActive &&
            !isAiBannerLayoutActive &&
            hasSuggestions &&
            !isSpecialSuggestionStrip
        ) View.VISIBLE else View.GONE

        if (hasAutofill) {
            inlineAutofillContainer?.visibility = View.VISIBLE
            clipboardContainer?.visibility = View.GONE
            topCommandsBar?.visibility = View.GONE
            suggestionContainer?.visibility = View.GONE
            dragPill?.visibility = View.GONE
        } else if (hasClipboardPill) {
            inlineAutofillContainer?.visibility = View.GONE
            topCommandsBar?.visibility = View.GONE
            suggestionContainer?.visibility = View.GONE
            dragPill?.visibility = View.GONE
        } else if (hasSuggestions) {
            inlineAutofillContainer?.visibility = View.GONE
            topCommandsBar?.visibility = View.GONE
            suggestionContainer?.visibility = View.VISIBLE
            dragPill?.visibility = View.GONE
        } else {
            inlineAutofillContainer?.visibility = View.GONE
            suggestionContainer?.visibility = View.GONE
            topCommandsBar?.visibility = View.VISIBLE
            dragPill?.visibility = View.GONE
        }
    }

    override fun onConfigureWindow(win: Window, isFullScreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullScreen, isCandidatesOnly)
        applyGlassmorphismBlur(win)
    }

    private fun applyGlassmorphismBlur(win: Window) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                win.setBackgroundBlurRadius(50)
            }
        } catch (_: Throwable) {}
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean = true

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        try {
            unregisterScreenshotObserver()
            clipboardCheckJob?.cancel()
            hideKeyPopup()
            if (ghostTextManager.hasActiveGhost()) {
                ghostTextManager.clearGhostText(currentInputConnection) { delta -> localEditCount += delta }
            } else {
                ghostTextManager.clearGhostText(currentInputConnection)
            }
            tesseraKeyPlane?.hasActiveGhostText = false
            if (::inlineAutofillManager.isInitialized) {
                inlineAutofillManager.clear(inlineAutofillScrollable, inlineAutofillPinned)
            }
            isSymbolMode = false
            isExtendedSymbolMode = false
            localEditCount = 0
            lastAutocorrection = null
            lastUndoneWord = null
            lastCommittedWord = null
            secondLastCommittedWord = null
            justCommittedGlide = false
            lastGlideCommittedLength = 0
            lastGlideCommittedRaw = null
            lastClipboardText = null
            lastClipboardImage = null
            composingBuffer.setLength(0)
            updateTrieNextMask()
            clearPredictionsUi()
            if (::numericRoot.isInitialized) numericRoot.visibility = View.GONE
            if (::voiceRoot.isInitialized) voiceRoot.visibility = View.GONE
            if (::emojiRoot.isInitialized) emojiRoot.visibility = View.GONE
            if (::clipboardHistoryRoot.isInitialized) clipboardHistoryRoot.visibility = View.GONE
            if (::cursorPadRoot.isInitialized) cursorPadRoot.visibility = View.GONE
        } catch (t: Throwable) {
            logServiceCrash("onFinishInputView", t)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        planeOffsetCached = false
        applyFooterBottomPadding(computeKeyboardBottomPadding(0))
        mainInputView?.let { ViewCompat.requestApplyInsets(it) }
        if (::keyboardRoot.isInitialized) {
            keyboardRoot.post { cachePlaneOffset() }
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!restarting && ::inlineAutofillManager.isInitialized) {
            inlineAutofillManager.clear(inlineAutofillScrollable, inlineAutofillPinned)
        }

        attribute?.let { info ->
            val hasNoPersonalizedLearning = (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
            val isTesseraIncognitoExtra = info.extras?.getBoolean("com.tessera.browser.INCOGNITO_MODE") == true
            val isPrivateIme = info.privateImeOptions?.let { opts ->
                opts.contains("com.tessera.browser.INCOGNITO", ignoreCase = true) ||
                    opts.contains("org.chromium.chrome.browser.incognito_mode", ignoreCase = true)
            } == true

            isIncognitoActive = hasNoPersonalizedLearning || isTesseraIncognitoExtra || isPrivateIme

            if (isIncognitoActive) {
                applyStealthIncognitoTheme()
                disableWordLearningAndHistory()
                showIncognitoBadgeOnSuggestionStrip(true)
            } else {
                applyDefaultTheme()
                enableWordLearningAndHistory()
                showIncognitoBadgeOnSuggestionStrip(false)
            }
        } ?: run {
            isIncognitoActive = false
            applyDefaultTheme()
            enableWordLearningAndHistory()
            showIncognitoBadgeOnSuggestionStrip(false)
        }
    }

    private fun applyStealthIncognitoTheme() {
        if (currentTheme != "Incognito") {
            currentTheme = "Incognito"
            applyThemeToLiveViews("Incognito")
        }
    }

    private fun applyDefaultTheme() {
        val defaultTheme = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
            .getString("KEYBOARD_THEME", "Dark") ?: "Dark"
        if (currentTheme != defaultTheme) {
            currentTheme = defaultTheme
            applyThemeToLiveViews(defaultTheme)
        }
    }

    private fun disableWordLearningAndHistory() {
        isWordLearningEnabled = false
        if (::predictionEngine.isInitialized) predictionEngine.isLearningEnabled = false
        if (::localDict.isInitialized) localDict.isLearningEnabled = false
    }

    private fun enableWordLearningAndHistory() {
        isWordLearningEnabled = true
        if (::predictionEngine.isInitialized) predictionEngine.isLearningEnabled = true
        if (::localDict.isInitialized) localDict.isLearningEnabled = true
    }

    private fun showIncognitoBadgeOnSuggestionStrip(visible: Boolean) {
        if (visible) {
            dragPill?.visibility = View.GONE
            dragPill?.alpha = 0f
            val hasSuggestions = !(suggestion1?.text.isNullOrEmpty() && suggestion2?.text.isNullOrEmpty() && suggestion3?.text.isNullOrEmpty())
            incognitoBadge?.visibility = if (hasSuggestions) View.GONE else View.VISIBLE
            incognitoIconIndicator?.visibility = if (hasSuggestions) View.VISIBLE else View.GONE
        } else {
            incognitoBadge?.visibility = View.GONE
            incognitoIconIndicator?.visibility = View.GONE
            dragPill?.visibility = View.GONE
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        if (::keyboardRoot.isInitialized &&
            keyboardRoot.visibility == View.VISIBLE &&
            composingBuffer.isEmpty() &&
            clipboardContainer?.visibility != View.VISIBLE &&
            !isIncognitoActive
        ) {
            if (clipboardCheckJob?.isActive != true) {
                checkAndShowClipboardSuggestions()
            }
            if (prefSuggestScreenshots && lastClipboardImage == null) {
                mainHandler.postDelayed({
                    if (isInputViewShown && composingBuffer.isEmpty() && lastClipboardImage == null && clipboardContainer?.visibility != View.VISIBLE) {
                        checkAndShowClipboardSuggestions()
                    }
                }, 1100L)
            }
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        try {
            if (serviceJob.isCancelled) {
                serviceJob = SupervisorJob()
                scope = CoroutineScope(Dispatchers.Main + serviceJob + coroutineExceptionHandler)
            }
            super.onStartInputView(info, restarting)

            isSymbolMode = false
            isExtendedSymbolMode = false
            if (::clipboardHistoryRoot.isInitialized) clipboardHistoryRoot.visibility = View.GONE
            if (::emojiRoot.isInitialized) emojiRoot.visibility = View.GONE
            if (::voiceRoot.isInitialized) voiceRoot.visibility = View.GONE
            if (::cursorPadRoot.isInitialized) cursorPadRoot.visibility = View.GONE
            if (::keyboardRoot.isInitialized) {
                keyboardRoot.visibility = View.VISIBLE
            } else {
                return
            }

            refreshPreferences()
            applyOneHandedModeVisuals()
            mainInputView?.let { applyKeyShapeDrawables(it) }

            val commaOverride = when {
                isEmailField(info) -> "@"
                isUriField(info) -> "/"
                else -> null
            }

            tesseraKeyPlane?.apply {
                layoutMode = KeyboardLayoutMode.ALPHA
                commaOverrideChar = commaOverride
            }

            registerScreenshotObserver()
            localEditCount = 0
            lastAutocorrection = null
            lastUndoneWord = null
            lastCommittedWord = null
            secondLastCommittedWord = null
            justCommittedGlide = false
            lastGlideCommittedLength = 0
            lastGlideCommittedRaw = null
            ghostTextManager.onStartInput(info)
            ghostTextManager.isEnabled = prefGhostTyping && !isIncognitoActive && !isPrivateOrPassword(info)
            syncGhostPlaneFlag()
            lastQueriedWord = ""
            composingBuffer.setLength(0)
            updateTrieNextMask()
            if (isEmojiSearchMode) {
                exitEmojiSearchMode()
            } else {
                emojiSearchModeContainer?.visibility = View.GONE
            }
            suggestionContainer?.visibility = View.VISIBLE

            val prefTheme = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE).getString("KEYBOARD_THEME", "Dark") ?: "Dark"
            val targetTheme = if (isIncognitoActive) "Incognito" else prefTheme
            if (targetTheme != currentTheme) {
                currentTheme = targetTheme
                applyThemeToLiveViews(targetTheme)
            }
            showIncognitoBadgeOnSuggestionStrip(isIncognitoActive)

            val autoCap = shouldAutoCapitalize(info)
            isCapsLock = false
            isShifted = autoCap
            justCommittedSpace = false
            lastSpaceTime = 0L
            syncPlaneShiftState()
            updateEnterKeyAction(info)
            scheduleAsyncPrediction(composingBuffer.toString())

            val rawScale = getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE).getFloat("KEYBOARD_SCALE", 1.0f)
            val safeScale = if (rawScale.isNaN() || rawScale.isInfinite() || rawScale < 0.5f) 1.0f else rawScale.coerceIn(0.6f, 1.4f)
            cachedKeyboardScale = safeScale
            applyKeyboardScale(safeScale)

            keyboardRoot.post { cachePlaneOffset() }

            if (::numericRoot.isInitialized && ::keyboardRoot.isInitialized) {
                if (isNumericField(info)) {
                    numericRoot.visibility = View.VISIBLE
                    keyboardRoot.visibility = View.GONE
                    if (::voiceRoot.isInitialized) voiceRoot.visibility = View.GONE
                    if (::emojiRoot.isInitialized) emojiRoot.visibility = View.GONE
                    updateEnterKeyAction(info)
                    return
                } else {
                    numericRoot.visibility = View.GONE
                    keyboardRoot.visibility = View.VISIBLE
                }
            }
        } catch (t: Throwable) {
            logServiceCrash("onStartInputView", t)
        }
    }

    private fun syncPlaneShiftState() {
        tesseraKeyPlane?.let { plane ->
            plane.isCapsLock = isCapsLock
            plane.isShifted = isShifted
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupNumericKeyboard(view: View) {
        val numKeys = mapOf(
            R.id.num_key_1 to "1", R.id.num_key_2 to "2", R.id.num_key_3 to "3",
            R.id.num_key_4 to "4", R.id.num_key_5 to "5", R.id.num_key_6 to "6",
            R.id.num_key_7 to "7", R.id.num_key_8 to "8", R.id.num_key_9 to "9",
            R.id.num_key_0 to "0", R.id.num_key_plus to "+", R.id.num_key_comma to ",",
            R.id.num_key_dot to ".",
            R.id.num_sym_minus to "-", R.id.num_sym_slash to "/", R.id.num_sym_colon to ":",
            R.id.num_sym_paren_open to "(", R.id.num_sym_paren_close to ")",
            R.id.num_sym_dollar to "$", R.id.num_sym_percent to "%"
        )

        for ((id, char) in numKeys) {
            val key = view.findViewById<TextView>(id) ?: continue
            key.setOnTouchListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        triggerVibration()
                        playClickFeedback()
                        v.isPressed = true
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        v.isPressed = false
                        localEditCount++
                        currentInputConnection?.commitText(char, 1)
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        true
                    }
                    else -> false
                }
            }
        }

        val backspace = view.findViewById<View>(R.id.num_key_backspace)
        val numBackspaceHandler = Handler(Looper.getMainLooper())
        var numBackspaceRunnable: Runnable? = null
        backspace?.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    triggerVibration(isSpecial = true)
                    playClickFeedback(isSpecial = true)
                    handleBackspace()
                    v.isPressed = true
                    numBackspaceRunnable = object : Runnable {
                        override fun run() {
                            handleBackspace()
                            triggerVibration()
                            numBackspaceHandler.postDelayed(this, 50)
                        }
                    }
                    numBackspaceHandler.postDelayed(numBackspaceRunnable!!, 350)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    numBackspaceRunnable?.let { numBackspaceHandler.removeCallbacks(it) }
                    v.isPressed = false
                    true
                }
                else -> false
            }
        }

        view.findViewById<View>(R.id.num_key_enter)?.apply {
            setOnClickListener {
                handleEnter()
                triggerVibration(isSpecial = true)
            }
            setOnLongClickListener {
                handleEnterLongPress()
                true
            }
        }

        view.findViewById<View>(R.id.num_key_abc)?.setOnClickListener {
            triggerVibration(isSpecial = true)
            playClickFeedback(isSpecial = true)
            if (::numericRoot.isInitialized) numericRoot.visibility = View.GONE
            if (::keyboardRoot.isInitialized) keyboardRoot.visibility = View.VISIBLE
        }

        view.findViewById<View>(R.id.num_key_clipboard_top)?.setOnClickListener {
            playClickFeedback(isSpecial = true)
            triggerVibration(isSpecial = true)
            showClipboardHistory()
        }

        view.findViewById<View>(R.id.num_key_mic_top)?.setOnClickListener {
            playClickFeedback(isSpecial = true)
            triggerVibration(isSpecial = true)
            launchVoiceInput(view.rootView)
        }

        view.findViewById<View>(R.id.num_key_settings_top)?.setOnClickListener {
            playClickFeedback(isSpecial = true)
            triggerVibration(isSpecial = true)
            val intent = Intent(this, MainActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }
    }

    private fun applyKeyboardScale(scale: Float) {
        val safeScale = if (scale.isNaN() || scale.isInfinite() || scale < 0.5f) 1.0f else scale.coerceIn(0.6f, 1.4f)
        tesseraKeyPlane?.keyboardScale = safeScale
        planeOffsetCached = false
        if (::keyboardRoot.isInitialized) {
            keyboardRoot.post { cachePlaneOffset() }
        }

        val density = resources.displayMetrics.density
        if (::numericRoot.isInitialized) {
            val numRows = listOf(
                R.id.num_key_1 to 54f,
                R.id.num_key_4 to 54f,
                R.id.num_key_7 to 54f,
                R.id.num_key_abc to 54f
            )
            for ((id, baseDp) in numRows) {
                val key = numericRoot.findViewById<View>(id)
                val row = key?.parent as? View
                if (row != null) {
                    val lp = row.layoutParams
                    if (lp != null) {
                        lp.height = (baseDp * density * safeScale).toInt()
                        row.layoutParams = lp
                    }
                }
            }
            numericRoot.requestLayout()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDragResizer(view: View) {
        val dragHandle = view.findViewById<View>(R.id.drag_pill) ?: return
        var initialY = 0f
        var initialScale = cachedKeyboardScale
        var currentScale = cachedKeyboardScale

        dragHandle.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = event.rawY
                    initialScale = cachedKeyboardScale
                    keyboardRoot.alpha = 0.7f
                    v.isPressed = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaY = event.rawY - initialY
                    val scaleDelta = -(deltaY / 1000f)
                    val newScale = (initialScale + scaleDelta).coerceIn(0.6f, 1.4f)
                    currentScale = newScale
                    applyKeyboardScale(newScale)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    keyboardRoot.alpha = 1.0f
                    v.isPressed = false
                    cachedKeyboardScale = currentScale
                    getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
                        .edit().putFloat("KEYBOARD_SCALE", currentScale).apply()
                    applyKeyboardScale(currentScale)
                    true
                }
                else -> false
            }
        }
    }

    private fun setupTesseraKeyPlane(plane: TesseraKeyPlaneView) {
        plane.setPalette(DynamicThemeResolver.resolve(this, currentTheme))
        plane.isAdaptiveHitboxesEnabled = prefAdaptiveHitboxes
        plane.useAbnt2Layout = prefAbnt2Layout
        plane.showNumberRow = prefNumberRow
        plane.showKeyHints = prefKeyHints
        plane.keyShape = prefKeyShape
        plane.keyboardScale = cachedKeyboardScale
        plane.isGlideEnabled = prefGlideTyping
        plane.isFlickAccentsEnabled = prefFlickAccents
        plane.isSwipeDownHideEnabled = prefSwipeDownHide
        plane.showKeyPopup = prefKeyPopup
        plane.showPeriodKey = prefShowPeriodKey
        plane.preferEnterNewline = isEnterNewlineEffective(currentInputEditorInfo)
        plane.hasActiveGhostText = ghostTextManager.hasActiveGhost()

        plane.listener = object : TesseraKeyPlaneView.KeyPlaneListener {
            override fun onChar(char: String) {
                handleCharacterClick(char)
                updateTrieNextMask()
            }

            override fun onCharTapOffset(char: Char, dxRatio: Float, dyRatio: Float) {
                if (!isIncognitoActive && isWordLearningEnabled && !isPrivateOrPassword(currentInputEditorInfo)) {
                    if (kotlin.math.abs(dxRatio) < 0.8f && kotlin.math.abs(dyRatio) < 0.8f) {
                        predictionEngine.adaptationManager.recordTapOffset(char, dxRatio, dyRatio)
                    }
                }
            }

            override fun onBackspace() {
                handleBackspace()
                updateTrieNextMask()
            }

            override fun onBackspaceWordDelete() {
                val deleted = deleteWordBeforeCursor()
                if (deleted.isNotEmpty()) {
                    swipeDeletedAccumulator.insert(0, deleted)
                }
                triggerVibration()
                updateTrieNextMask()
            }

            override fun onBackspaceSwipeRestore() {
                if (swipeDeletedAccumulator.isNotEmpty()) {
                    val ic = currentInputConnection
                    ic?.beginBatchEdit()
                    localEditCount++
                    ic?.commitText(swipeDeletedAccumulator.toString(), 1)
                    ic?.endBatchEdit()
                    swipeDeletedAccumulator.setLength(0)
                    triggerVibration()
                }
            }

            override fun onBackspaceSwipeCommit() {
                if (swipeDeletedAccumulator.isNotEmpty()) {
                    showUndoDeletePill(swipeDeletedAccumulator.toString())
                    swipeDeletedAccumulator.setLength(0)
                }
            }

            override fun onSpace() {
                handleSpace()
                updateTrieNextMask()
            }

            override fun onAcceptGhostText() {
                handleAcceptGhostText()
                updateTrieNextMask()
            }

            override fun onEnter() {
                handleEnter()
                updateTrieNextMask()
            }

            override fun onEnterLongPress() {
                handleEnterLongPress()
                updateTrieNextMask()
            }

            override fun onShiftClick(isDoubleClick: Boolean) {
                handleShiftAction(isDoubleClick)
            }

            override fun onModeToggle() {
                toggleKeyboardMode()
            }

            override fun onExtendedModeToggle() {
                toggleExtendedSymbols()
            }

            override fun onFlickUp(char: String) {
                handleCharacterClick(char)
                updateTrieNextMask()
            }

            override fun onSpaceTrackpad(deltaSteps: Int, isSelecting: Boolean) {
                if (::hapticEngine.isInitialized) hapticEngine.performMicroTick(plane)
                handleTrackpadMovement(deltaSteps, isSelecting)
            }

            override fun onGlideStartPath(points: List<TrajectoryPoint>) {
                if (!prefGlideTyping) return
                swipeTrailView?.fadeAndClear()
                swipeTrajectory.clear()
                for (pt in points) {
                    swipeTrajectory.add(pt)
                    swipeTrailView?.addPoint(pt.x, pt.y)
                }
                glidePrePopulated = points.isNotEmpty()
            }

            override fun onGlideStart(x: Float, y: Float) {
                if (!prefGlideTyping) return
                if (glidePrePopulated) {
                    glidePrePopulated = false
                    return
                }
                swipeTrailView?.fadeAndClear()
                swipeTrajectory.clear()
                swipeTrajectory.add(TrajectoryPoint(x, y, SystemClock.uptimeMillis()))
                swipeTrailView?.addPoint(x, y)
            }

            override fun onGlideMove(x: Float, y: Float, time: Long) {
                if (!prefGlideTyping) return
                swipeTrajectory.add(TrajectoryPoint(x, y, time))
                swipeTrailView?.addPoint(x, y)
                throttleGlideLivePreview()
            }

            override fun onGlideEnd() {
                glidePrePopulated = false
                if (!prefGlideTyping) return
                swipeTrailView?.fadeAndClear()
                commitGlideGesture()
            }

            override fun onKeyTouchDown(isSpecialKey: Boolean) {
                if (::hapticEngine.isInitialized) {
                    if (isSpecialKey) hapticEngine.performSpecialKey(plane) else hapticEngine.performKeyPress(plane)
                }
                if (::acousticSoundEngine.isInitialized) {
                    acousticSoundEngine.playSound(isSpecialKey = isSpecialKey)
                }
            }

            override fun onAccentSelectedTick() {
                if (::hapticEngine.isInitialized) hapticEngine.performMicroTick(plane)
            }

            override fun onOpenEmoji() {
                triggerVibration(isSpecial = true)
                openEmojiCategories()
            }

            override fun onSwipeDownHide() {
                triggerVibration(isSpecial = true)
                requestHideSelf(0)
            }

            override fun onKeyPreviewShow(label: String, visualRect: RectF) {
                showKeyPopupForRect(label, visualRect)
            }

            override fun onKeyPreviewHide() {
                hideKeyPopup()
            }
        }
    }

    private fun updateTrieNextMask() {
        val plane = tesseraKeyPlane ?: return
        val prefix = composingBuffer.toString()
        plane.isComposingWord = !isSymbolMode && prefix.isNotEmpty()
        if (!plane.isAdaptiveHitboxesEnabled || isSymbolMode) {
            plane.validNextCharsMask = 0
            return
        }
        plane.validNextCharsMask = predictionEngine.getValidNextCharsMask(prefix)
    }

    private fun handleShiftAction(isDoubleClick: Boolean) {
        val ic = currentInputConnection
        val selectedText = ic?.getSelectedText(0)?.toString()
        if (!selectedText.isNullOrEmpty()) {
            val newText = when {
                selectedText.all { it.isUpperCase() || !it.isLetter() } -> selectedText.lowercase()
                selectedText.all { it.isLowerCase() || !it.isLetter() } -> {
                    selectedText.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                }
                else -> selectedText.uppercase()
            }
            ic.beginBatchEdit()
            localEditCount++
            val beforeLen = ic.getTextBeforeCursor(1000, 0)?.length ?: 0
            ic.commitText(newText, 1)
            ic.setSelection(beforeLen + newText.length, beforeLen + newText.length)
            ic.endBatchEdit()
            return
        }

        if (isDoubleClick) {
            isCapsLock = !isCapsLock
            isShifted = isCapsLock
        } else {
            if (isCapsLock) {
                isCapsLock = false
                isShifted = false
            } else {
                isShifted = !isShifted
            }
        }
        syncPlaneShiftState()
    }

    private fun handleSpace() {
        if (isEmojiSearchMode) {
            emojiSearchQuery += " "
            updateEmojiSearchUi()
            return
        }
        val ic = currentInputConnection
        if (ghostTextManager.hasActiveGhost()) {
            ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
            syncGhostPlaneFlag()
        }
        justCommittedGlide = false
        lastGlideCommittedLength = 0
        lastGlideCommittedRaw = null

        val editorInfo = currentInputEditorInfo
        val lastWord = composingBuffer.toString()
        val centerCandidate = suggestion2?.text?.toString()?.trim() ?: ""

        val textBeforeCursor = ic?.getTextBeforeCursor(50, 0)?.toString() ?: ""
        val tokenBeforeCursor = textBeforeCursor.takeLastWhile { !it.isWhitespace() }

        val snippetQuery = when {
            lastWord.isNotEmpty() && snippetManager.findExpansion(lastWord) != null -> lastWord
            tokenBeforeCursor.isNotEmpty() && snippetManager.findExpansion(tokenBeforeCursor) != null -> tokenBeforeCursor
            else -> null
        }

        if (snippetQuery != null) {
            val snippetExp = snippetManager.findExpansion(snippetQuery)
            if (snippetExp != null) {
                val deleteLen = if (tokenBeforeCursor.isNotEmpty()) tokenBeforeCursor.length else snippetQuery.length
                ic?.beginBatchEdit()
                localEditCount++
                ic?.deleteSurroundingText(deleteLen, 0)
                ic?.commitText("$snippetExp ", 1)
                ic?.endBatchEdit()
                composingBuffer.setLength(0)
                lastCommittedWord = null
                secondLastCommittedWord = null
                justCommittedSpace = true
                lastAutocorrection = null
                clearPredictionsUi()
                return
            }
        }

        val now = SystemClock.uptimeMillis()
        if (prefDoubleSpacePeriod && now - lastSpaceTime < 350L && lastWord.isEmpty() && justCommittedSpace) {
            ic?.beginBatchEdit()
            localEditCount++
            ic?.deleteSurroundingText(1, 0)
            ic?.commitText(". ", 1)
            ic?.endBatchEdit()
            setShiftState(true)
            lastSpaceTime = 0L
            justCommittedSpace = true
            lastAutocorrection = null
            lastCommittedWord = null
            secondLastCommittedWord = null
            return
        }
        lastSpaceTime = now
        justCommittedSpace = true

        val directAutocorrect = if (lastWord.length in 2..30) {
            predictionEngine.getTopAutocorrect(lastWord, lastCommittedWord, secondLastCommittedWord)
        } else null
        val candidateToUse = directAutocorrect ?: centerCandidate

        val doAutocorrect = shouldAutocorrect(editorInfo) &&
            lastWord.length in 2..30 &&
            candidateToUse.isNotEmpty() &&
            !candidateToUse.equals(lastWord, ignoreCase = true) &&
            lastWord != lastUndoneWord

        if (doAutocorrect) {
            ic?.beginBatchEdit()
            localEditCount++
            ic?.deleteSurroundingText(lastWord.length, 0)
            ic?.commitText("$candidateToUse ", 1)
            ic?.endBatchEdit()
            lastAutocorrection = LastAutocorrection(lastWord, candidateToUse)
            recordWordCommitted(candidateToUse, isExplicitlyChosen = false)
        } else {
            localEditCount++
            ic?.commitText(" ", 1)
            lastAutocorrection = null
            if (lastWord.isNotEmpty()) {
                recordWordCommitted(lastWord, isExplicitlyChosen = false)
            }
        }
        composingBuffer.setLength(0)
        scheduleAsyncPrediction("", lastCommittedWord)
    }

    private fun handleTrackpadMovement(deltaSteps: Int, isSelecting: Boolean) {
        val isLeft = deltaSteps < 0
        val count = kotlin.math.abs(deltaSteps).coerceIn(1, 8)
        for (i in 0 until count) {
            if (isSelecting) {
                val downTime = SystemClock.uptimeMillis()
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, KeyEvent.META_SHIFT_ON))
                val dpadKey = if (isLeft) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, dpadKey, 0, KeyEvent.META_SHIFT_ON))
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_UP, dpadKey, 0, KeyEvent.META_SHIFT_ON))
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
            } else {
                sendDownUpKeyEvents(if (isLeft) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            }
        }
    }

    private fun toggleKeyboardMode() {
        val plane = tesseraKeyPlane ?: return
        when (plane.layoutMode) {
            KeyboardLayoutMode.ALPHA -> {
                plane.layoutMode = KeyboardLayoutMode.SYMBOLS
                isSymbolMode = true
                isExtendedSymbolMode = false
            }
            KeyboardLayoutMode.SYMBOLS, KeyboardLayoutMode.EXTENDED_SYMBOLS -> {
                plane.layoutMode = KeyboardLayoutMode.ALPHA
                isSymbolMode = false
                isExtendedSymbolMode = false
            }
        }
        updateTrieNextMask()
    }

    private fun toggleExtendedSymbols() {
        val plane = tesseraKeyPlane ?: return
        when (plane.layoutMode) {
            KeyboardLayoutMode.SYMBOLS -> {
                plane.layoutMode = KeyboardLayoutMode.EXTENDED_SYMBOLS
                isExtendedSymbolMode = true
            }
            KeyboardLayoutMode.EXTENDED_SYMBOLS -> {
                plane.layoutMode = KeyboardLayoutMode.SYMBOLS
                isExtendedSymbolMode = false
            }
            KeyboardLayoutMode.ALPHA -> {
                plane.layoutMode = KeyboardLayoutMode.EXTENDED_SYMBOLS
                isSymbolMode = true
                isExtendedSymbolMode = true
            }
        }
    }

    private fun throttleGlideLivePreview() {
        val now = SystemClock.uptimeMillis()
        if (now - lastGlideThrottleTime < 45L) return
        lastGlideThrottleTime = now

        val plane = tesseraKeyPlane ?: return
        val keyBounds = plane.getKeyBoundsMap()
        if (keyBounds.isEmpty() || swipeTrajectory.size < 4) return

        val copy = ArrayList(swipeTrajectory)
        val w1 = lastCommittedWord
        val w0 = secondLastCommittedWord
        scope.launch(Dispatchers.Default) {
            val candidates = predictionEngine.getSwipePredictions(copy, keyBounds, w1, w0)
            if (candidates.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    updateSuggestionView(suggestion1, candidates.getOrElse(1) { "" })
                    updateSuggestionView(suggestion2, candidates[0])
                    updateSuggestionView(suggestion3, candidates.getOrElse(2) { "" })
                    updateTopStripVisibility()
                }
            }
        }
    }

    private fun commitGlideGesture() {
        val plane = tesseraKeyPlane ?: return
        val keyBounds = plane.getKeyBoundsMap()
        if (keyBounds.isEmpty() || swipeTrajectory.size < 3) return

        val copy = ArrayList(swipeTrajectory)
        val w1 = lastCommittedWord
        val w0 = secondLastCommittedWord
        scope.launch(Dispatchers.Default) {
            val candidates = predictionEngine.getSwipePredictions(copy, keyBounds, w1, w0)
            withContext(Dispatchers.Main) {
                if (candidates.isNotEmpty()) {
                    if (isEmojiSearchMode) {
                        emojiSearchQuery = candidates[0].lowercase()
                        updateEmojiSearchUi()
                        return@withContext
                    }
                    val bestRaw = candidates[0]
                    val best = if (isShifted) bestRaw.replaceFirstChar { it.uppercase() } else bestRaw
                    val ic = currentInputConnection
                    if (ic != null) {
                        if (ghostTextManager.hasActiveGhost()) {
                            ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
                            syncGhostPlaneFlag()
                        }
                        ic.beginBatchEdit()
                        localEditCount++
                        ic.commitText("$best ", 1)
                        ic.endBatchEdit()
                        if (::hapticEngine.isInitialized) hapticEngine.performGlideCommit(plane)
                        if (::acousticSoundEngine.isInitialized) acousticSoundEngine.playSound(isSpecialKey = false)
                        if (isShifted && !isCapsLock) {
                            isShifted = false
                            syncPlaneShiftState()
                        }
                        composingBuffer.setLength(0)
                        updateTrieNextMask()
                        justCommittedSpace = true
                        justCommittedGlide = true
                        lastGlideCommittedLength = best.length + 1
                        lastGlideCommittedRaw = bestRaw
                        lastAutocorrection = null
                        lastUndoneWord = null
                        recordWordCommitted(bestRaw, isExplicitlyChosen = false)
                        if (candidates.size > 1) {
                            updateSuggestionView(suggestion1, candidates[0])
                            updateSuggestionView(suggestion2, candidates[1])
                            updateSuggestionView(suggestion3, candidates.getOrElse(2) { "" })
                            updateTopStripVisibility()
                        } else {
                            scheduleAsyncPrediction("", lastCommittedWord)
                        }
                    }
                }
            }
        }
    }

    private fun showCursorPad() {
        if (::cursorPadRoot.isInitialized) {
            keyboardRoot.visibility = View.GONE
            cursorPadRoot.visibility = View.VISIBLE
            isCursorSelecting = false
            updateCursorSelectButton()
        }
    }

    private fun hideCursorPad() {
        if (::cursorPadRoot.isInitialized) {
            cursorPadRoot.visibility = View.GONE
            keyboardRoot.visibility = View.VISIBLE
        }
    }

    private fun updateCursorSelectButton() {
        val btn = cursorPadRoot.findViewById<TextView>(R.id.cursor_btn_select_toggle) ?: return
        btn.text = if (isCursorSelecting) "✓ Seleção" else "Selecionar"
        btn.setBackgroundResource(if (isCursorSelecting) R.drawable.bg_command_pill_active else R.drawable.bg_command_pill)
    }

    private fun setupCursorPad(view: View) {
        view.findViewById<View>(R.id.btn_close_cursor_pad)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            hideCursorPad()
        }
        view.findViewById<View>(R.id.cursor_btn_select_all)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            performSelectAll()
        }
        view.findViewById<View>(R.id.cursor_btn_cut)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            performCut()
        }
        view.findViewById<View>(R.id.cursor_btn_copy)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            performCopy()
        }
        view.findViewById<View>(R.id.cursor_btn_paste)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            performPaste()
        }
        view.findViewById<View>(R.id.cursor_btn_backspace)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            handleBackspace()
        }
        view.findViewById<View>(R.id.cursor_btn_select_toggle)?.setOnClickListener {
            isCursorSelecting = !isCursorSelecting
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            updateCursorSelectButton()
        }
        view.findViewById<View>(R.id.cursor_btn_home)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME)
        }
        view.findViewById<View>(R.id.cursor_btn_end)?.setOnClickListener {
            if (::hapticEngine.isInitialized) hapticEngine.performSpecialKey(it)
            sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END)
        }

        fun sendDpad(keyCode: Int) {
            if (::hapticEngine.isInitialized) hapticEngine.performMicroTick(view)
            if (::acousticSoundEngine.isInitialized) acousticSoundEngine.playSound(isSpecialKey = true)
            if (isCursorSelecting) {
                val downTime = SystemClock.uptimeMillis()
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, KeyEvent.META_SHIFT_ON))
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, 0, KeyEvent.META_SHIFT_ON))
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_UP, keyCode, 0, KeyEvent.META_SHIFT_ON))
                currentInputConnection?.sendKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
            } else {
                sendDownUpKeyEvents(keyCode)
            }
        }

        view.findViewById<View>(R.id.cursor_btn_up)?.setOnClickListener { sendDpad(KeyEvent.KEYCODE_DPAD_UP) }
        view.findViewById<View>(R.id.cursor_btn_down)?.setOnClickListener { sendDpad(KeyEvent.KEYCODE_DPAD_DOWN) }
        view.findViewById<View>(R.id.cursor_btn_left)?.setOnClickListener { sendDpad(KeyEvent.KEYCODE_DPAD_LEFT) }
        view.findViewById<View>(R.id.cursor_btn_right)?.setOnClickListener { sendDpad(KeyEvent.KEYCODE_DPAD_RIGHT) }
    }

    fun openEmojiCategories() {
        if (!::emojiRoot.isInitialized) return
        exitEmojiSearchMode()
        ensureEmojiGridBuilt()
        val targetHeight = if (::keyboardRoot.isInitialized && keyboardRoot.height > 0) keyboardRoot.height else (260 * resources.displayMetrics.density).toInt()
        emojiRoot.layoutParams.height = targetHeight
        if (::keyboardRoot.isInitialized) keyboardRoot.visibility = View.GONE
        if (::voiceRoot.isInitialized) voiceRoot.visibility = View.GONE
        if (::numericRoot.isInitialized) numericRoot.visibility = View.GONE
        if (::clipboardHistoryRoot.isInitialized) clipboardHistoryRoot.visibility = View.GONE
        if (::cursorPadRoot.isInitialized) cursorPadRoot.visibility = View.GONE
        emojiRoot.visibility = View.VISIBLE
    }

    fun openEmojiSearchMode(initialQuery: String = "") {
        if (!::keyboardRoot.isInitialized) return
        isEmojiSearchMode = true
        emojiSearchQuery = initialQuery
        if (::emojiRoot.isInitialized) emojiRoot.visibility = View.GONE
        if (::clipboardHistoryRoot.isInitialized) clipboardHistoryRoot.visibility = View.GONE
        if (::voiceRoot.isInitialized) voiceRoot.visibility = View.GONE
        if (::numericRoot.isInitialized) numericRoot.visibility = View.GONE

        keyboardRoot.visibility = View.VISIBLE
        dragPill?.visibility = View.GONE
        suggestionContainer?.visibility = View.GONE
        clipboardContainer?.visibility = View.GONE
        inlineAutofillContainer?.visibility = View.GONE
        topCommandsBar?.visibility = View.GONE
        emojiSearchModeContainer?.visibility = View.VISIBLE

        updateEmojiSearchUi()
    }

    fun exitEmojiSearchMode() {
        isEmojiSearchMode = false
        emojiSearchQuery = ""
        emojiSearchModeContainer?.visibility = View.GONE
        topCommandsBar?.visibility = View.GONE
        dragPill?.visibility = View.GONE
        suggestionContainer?.visibility = View.VISIBLE
        clearPredictionsUi()
    }

    private fun updateEmojiSearchUi() {
        val queryView = emojiSearchActiveQuery ?: return
        val clearBtn = btnClearActiveEmojiSearch
        val resultsContainer = emojiSearchResultsContainer ?: return
        val ctx = currentThemedContext ?: this
        val density = resources.displayMetrics.density
        val textColor = getThemedColor(R.attr.stitchTextColor, Color.WHITE)

        resultsContainer.removeAllViews()

        if (emojiSearchQuery.isEmpty()) {
            queryView.text = "Buscar emojis..."
            queryView.alpha = 0.5f
            clearBtn?.visibility = View.GONE
            for (emoji in popularEmojis) {
                resultsContainer.addView(createStripEmojiView(ctx, emoji, density))
            }
        } else {
            queryView.text = emojiSearchQuery
            queryView.alpha = 1.0f
            clearBtn?.visibility = View.VISIBLE
            val matches = EmojiDictionary.search(emojiSearchQuery)
            if (matches.isEmpty()) {
                val emptyTv = TextView(ctx).apply {
                    text = "Nenhum emoji encontrado para \"$emojiSearchQuery\""
                    textSize = 13f
                    setTextColor(textColor)
                    alpha = 0.5f
                    gravity = Gravity.CENTER_VERTICAL
                    val pad = (12 * density).toInt()
                    setPadding(pad, 0, pad, 0)
                }
                resultsContainer.addView(emptyTv)
            } else {
                for (emoji in matches) {
                    resultsContainer.addView(createStripEmojiView(ctx, emoji, density))
                }
            }
        }
    }

    private fun createStripEmojiView(ctx: Context, emoji: String, density: Float): TextView {
        return TextView(ctx).apply {
            text = emoji
            textSize = 22f
            gravity = Gravity.CENTER
            val pad = (7 * density).toInt()
            setPadding(pad, 0, pad, 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT)
            val rippleVal = TypedValue()
            if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, rippleVal, true)) {
                setBackgroundResource(rippleVal.resourceId)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                playClickFeedback()
                triggerVibration()
                currentInputConnection?.commitText(emoji, 1)
                if (::recentEmojiManager.isInitialized) {
                    recentEmojiManager.recordEmojiUsage(emoji, isIncognitoActive || isPrivateOrPassword(currentInputEditorInfo))
                }
            }
        }
    }

    private var emojiCategoryViews = mutableMapOf<String, View>()
    private var recentEmojiGrid: GridLayout? = null

    private fun setupEmojiListeners(view: View) {
        view.findViewById<View>(R.id.btn_close_emoji)?.setOnClickListener {
            playClickFeedback()
            emojiRoot.visibility = View.GONE
            keyboardRoot.visibility = View.VISIBLE
        }
        view.findViewById<View>(R.id.emoji_search_bar_box)?.setOnClickListener {
            playClickFeedback(); triggerVibration(); openEmojiSearchMode()
        }
        view.findViewById<View>(R.id.emoji_search_input)?.setOnClickListener {
            playClickFeedback(); triggerVibration(); openEmojiSearchMode()
        }

        val scrollView = view.findViewById<ScrollView>(R.id.emoji_scroll_view)
        fun scrollToCategory(catName: String) {
            val targetView = emojiCategoryViews.entries.find { it.key.contains(catName, ignoreCase = true) }?.value
            if (targetView != null && scrollView != null) {
                scrollView.post { scrollView.smoothScrollTo(0, targetView.top) }
            }
        }

        view.findViewById<View>(R.id.cat_recents)?.setOnClickListener { scrollToCategory("Recentes") }
        view.findViewById<View>(R.id.cat_smileys)?.setOnClickListener { scrollToCategory("Expressões") }
        view.findViewById<View>(R.id.cat_people)?.setOnClickListener { scrollToCategory("Pessoas") }
        view.findViewById<View>(R.id.cat_animals)?.setOnClickListener { scrollToCategory("Natureza") }
        view.findViewById<View>(R.id.cat_food)?.setOnClickListener { scrollToCategory("Comidas") }
        view.findViewById<View>(R.id.cat_objects)?.setOnClickListener { scrollToCategory("Símbolos") }
        view.findViewById<View>(R.id.cat_symbols)?.setOnClickListener { scrollToCategory("Bandeiras") }

        view.findViewById<View>(R.id.btn_emoji_backspace)?.setOnClickListener { handleBackspace() }
    }

    private fun ensureEmojiGridBuilt() {
        val view = mainInputView ?: return
        val emojiListsContainer = view.findViewById<LinearLayout>(R.id.emoji_lists_container) ?: return
        val density = resources.displayMetrics.density
        val displayWidth = resources.displayMetrics.widthPixels
        val itemSize = (44 * density).toInt()
        val columns = (displayWidth / itemSize).coerceIn(6, 8)
        val childWidth = (displayWidth - (20 * density).toInt()) / columns
        val childHeight = (46 * density).toInt()
        val ctx = currentThemedContext ?: this

        if (isEmojiGridBuilt) {
            populateRecentEmojisGrid(recentEmojiGrid, ctx, childWidth, childHeight)
            return
        }

        isEmojiGridBuilt = true
        emojiListsContainer.removeAllViews()
        emojiCategoryViews.clear()

        // 1. Recent Emojis Section
        val recentTitle = TextView(ctx).apply {
            text = "Recentes"
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(16, 16, 16, 8)
        }
        emojiListsContainer.addView(recentTitle)
        emojiCategoryViews["Recentes"] = recentTitle

        val rGrid = GridLayout(ctx).apply {
            columnCount = columns
            useDefaultMargins = false
        }
        emojiListsContainer.addView(rGrid)
        recentEmojiGrid = rGrid
        populateRecentEmojisGrid(rGrid, ctx, childWidth, childHeight)

        // 2. Categorized Emojis
        val emojiCategories = linkedMapOf(
            "Expressões" to listOf(
                "😀","😃","😄","😁","😆","😅","😂","🤣","🥲","🥹","☺️","😊","😇","🙂","🙃","😉","😌","😍","🥰","😘","😗","😙","😚","😋","😛","😝","😜","🤪","🤨","🧐","🤓","😎","🥸","🤩","🥳","😏","😒","😞","😔","😟","😕","🙁","☹️","😣","😖","😫","😩","🥺","😢","😭","😮‍💨","😤","😠","😡","🤬","🤯","😳","🥵","🥶","😱","😨","😰","😥","😓","🫣","🤗","🫡","🤔","🫢","🤭","🤫","🤥","😶","😶‍🌫️","😐","😑","😬","🫨","🫠","🙄","😯","😦","😧","😮","😲","🥱","😴","🤤","😪","😵","😵‍💫","🫥","🤐","🥴","🤢","🤮","🤧","😷","🤒","🤕","🤑","🤠","😈","👿","👹","👺","🤡","💩","👻","💀","☠️","👽","👾","🤖","🎃","😺","😸","😹","😻","😼","😽","🙀","😿","😾"
            ),
            "Pessoas & Gestos" to listOf(
                "👋","🤚","🖐️","✋","🖖","🫱","🫲","🫳","🫴","🫷","🫸","👌","🤌","🤏","✌️","🤞","🫰","🤟","🤘","🤙","👈","👉","👆","🖕","👇","☝️","👍","👎","✊","👊","🤛","🤜","👏","🙌","🫶","👐","🤲","🤝","🙏","✍️","💅","🤳","💪","🦾","🦿","🦵","🦶","👂","🦻","👃","🧠","🫀","🫁","🦷","🦴","👀","👁️","👅","👄","🫦","👶","👧","🧒","👦","👩","🧑","👨"
            ),
            "Animais & Natureza" to listOf(
                "🐵","🐒","🦍","🦧","🐶","🐕","🦮","🐕‍🦺","🐩","🐺","🦊","🦝","🐱","🐈","🐈‍⬛","🦁","🐯","🐅","🐆","🐴","🫎","🫏","🐎","🦄","🦓","🦌","🦬","🐮","🐂","🐃","🐄","🐷","🐖","🐗","🐽","🐏","🐑","🐐","🐪","🐫","🦙","🦒","🐘","🦣","🦏","🦛","🐭","🐁","🐀","🐹","🐰","🐇","🐿️","🦫","🦔","🦇","🐻","🐻‍❄️","🐨","🐼","🦥","🦦","🦨","🦘","🦡","🐾"
            ),
            "Comidas & Bebidas" to listOf(
                "🍇","🍈","🍉","🍊","🍋","🍌","🍍","🥭","🍎","🍏","🍐","🍑","🍒","🍓","🫐","🥝","🍅","🫒","🥥","🥑","🍆","🥔","🥕","🌽","🌶️","🫑","🥒","🥬","🥦","🧄","🧅","🍄","🥜","🫘","🌰","🍞","🥐","🥖","🫓","🥨","🥯","🥞","🧇","🧀","🍖","🍗","🥩","🥓","🍔","🍟","🍕","🌭","🥪","🌮","🌯","🫔","🥙","🧆","🥚","🍳","🥘","🍲","🫕","🥣","🥗","🍿","🧈","🧂","🥫"
            ),
            "Símbolos & Corações" to listOf(
                "❤️","🧡","💛","💚","💙","🩵","💜","🤎","🖤","🩶","🤍","🩷","💘","💝","💖","💗","💓","💞","💕","💌","💟","💔","❤️‍🔥","❤️‍🩹","💋","💯","💢","💥","💫","💦","💨","🕳️","💣","💬","👁️‍🗨️","🗨️","🗯️","💭","💤","🌍","🌎","🌏","🌐","🗺️","🗾","🧭","🏔️","⛰️","🌋","🗻","🏕️","🏖️","🏜️","🏝️","🏞️","🏟️","🏛️","🏗️","🧱","🪨","🪵"
            ),
            "Bandeiras" to listOf(
                "🏁","🚩","🎌","🏴","🏳️","🏳️‍🌈","🏳️‍⚧️","🏴‍☠️","🇧🇷","🇵🇹","🇺🇸","🇪🇸","🇫🇷","🇩🇪","🇮🇹","🇬🇧","🇯🇵","🇨🇳","🇦🇷","🇨🇦","🇲🇽"
            )
        )

        for ((category, categoryEmojis) in emojiCategories) {
            val titleView = TextView(ctx).apply {
                text = category
                textSize = 13f
                setTextColor(Color.GRAY)
                setPadding(16, 20, 16, 8)
            }
            emojiListsContainer.addView(titleView)
            emojiCategoryViews[category] = titleView

            val grid = GridLayout(ctx).apply {
                columnCount = columns
                useDefaultMargins = false
            }
            emojiListsContainer.addView(grid)

            for (emoji in categoryEmojis) {
                grid.addView(createGridEmojiView(ctx, emoji, childWidth, childHeight))
            }
        }
    }

    private fun populateRecentEmojisGrid(grid: GridLayout?, ctx: Context, childWidth: Int, childHeight: Int) {
        if (grid == null || !::recentEmojiManager.isInitialized) return
        grid.removeAllViews()
        for (emoji in recentEmojiManager.getRecentEmojis()) {
            grid.addView(createGridEmojiView(ctx, emoji, childWidth, childHeight))
        }
    }

    private fun createGridEmojiView(ctx: Context, emoji: String, childWidth: Int, childHeight: Int): TextView {
        val typedValue = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, typedValue, true)
        return TextView(ctx).apply {
            text = emoji
            textSize = 27f
            gravity = Gravity.CENTER
            layoutParams = GridLayout.LayoutParams().apply {
                width = childWidth
                height = childHeight
            }
            setBackgroundResource(typedValue.resourceId)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                playClickFeedback()
                triggerVibration()
                localEditCount++
                composingBuffer.setLength(0)
                currentInputConnection?.commitText(emoji, 1)
                if (::recentEmojiManager.isInitialized) {
                    recentEmojiManager.recordEmojiUsage(emoji, isIncognitoActive || isPrivateOrPassword(currentInputEditorInfo))
                }
            }
        }
    }

    private fun setupTopCommandBar(view: View) {
        val clipboardTopKey = view.findViewById<View>(R.id.key_clipboard_top)
        clipboardTopKey?.setOnClickListener {
            playClickFeedback(isSpecial = true)
            triggerVibration(isSpecial = true)
            showClipboardHistory()
        }
        clipboardTopKey?.setOnLongClickListener {
            performPaste()
            true
        }

        view.findViewById<View>(R.id.key_emoji_top)?.setOnClickListener {
            playClickFeedback(isSpecial = true)
            triggerVibration(isSpecial = true)
            openEmojiCategories()
        }

        view.findViewById<View>(R.id.key_mic_top)?.setOnClickListener {
            playClickFeedback(isSpecial = true)
            triggerVibration(isSpecial = true)
            launchVoiceInput(view.rootView)
        }
    }

    private fun launchVoiceInput(rootView: View) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val intent = Intent(this, MainActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            Toast.makeText(this, "Conceda a permissão de microfone no app", Toast.LENGTH_LONG).show()
            return
        }

        if (::keyboardRoot.isInitialized) keyboardRoot.visibility = View.GONE
        if (::numericRoot.isInitialized) numericRoot.visibility = View.GONE
        if (::voiceRoot.isInitialized) voiceRoot.visibility = View.VISIBLE
        voiceText?.text = "Fale agora..."
        startListening()
        startWaveAnimation(rootView)
    }

    private fun setupSuggestionBar(view: View) {
        suggestion1 = view.findViewById(R.id.suggestion_1)
        suggestion2 = view.findViewById(R.id.suggestion_2)
        suggestion3 = view.findViewById(R.id.suggestion_3)
        suggestionContainer = view.findViewById(R.id.suggestion_container)
        clipboardContainer = view.findViewById(R.id.clipboard_container)
        clipboardTextPill = view.findViewById(R.id.clipboard_text_pill)
        clipboardTextLabel = view.findViewById(R.id.clipboard_text_label)
        clipboardImagePill = view.findViewById(R.id.clipboard_image_pill)
        clipboardImageThumb = view.findViewById(R.id.clipboard_image_thumb)
        clipboardImageIcon = view.findViewById(R.id.clipboard_image_icon)
        clipboardImageLabel = view.findViewById(R.id.clipboard_image_label)
        btnDismissClipboardPill = view.findViewById(R.id.btn_dismiss_clipboard_pill)

        val density = resources.displayMetrics.density
        clipboardImageThumb?.apply {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, 6f * density)
                }
            }
        }

        incognitoBadge = view.findViewById(R.id.incognito_badge)
        incognitoIconIndicator = view.findViewById(R.id.incognito_icon_indicator)
        keyAiWandTop = view.findViewById(R.id.key_ai_wand_top)
        keyAiWandStrip = view.findViewById(R.id.key_ai_wand_strip)
        keyAiWandTop?.setOnClickListener { triggerAiWandAction() }
        keyAiWandStrip?.setOnClickListener { triggerAiWandAction() }

        view.findViewById<View>(R.id.key_settings_top)?.setOnClickListener {
            playClickFeedback(isSpecial = true)
            triggerVibration(isSpecial = true)
            val intent = Intent(this, MainActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }

        btnDismissClipboardPill?.setOnClickListener {
            playClickFeedback()
            dismissedScreenshotKey = lastClipboardImage?.sourceKey
            lastConsumedClip = lastClipboardText
            lastClipboardText = null
            lastClipboardImage = null
            hideClipboardPill()
        }

        clipboardTextPill?.setOnClickListener {
            val clip = lastClipboardText
            if (!clip.isNullOrBlank()) {
                val ic = currentInputConnection ?: return@setOnClickListener
                ic.beginBatchEdit()
                localEditCount++
                ic.commitText(clip, 1)
                ic.endBatchEdit()
                composingBuffer.setLength(0)
                lastAutocorrection = null
                lastUndoneWord = null
                lastCommittedWord = clip
                justCommittedSpace = false
                triggerVibration()
                playClickFeedback()
                lastConsumedClip = clip
                lastClipboardText = null
                clipboardDismissRunnable?.let {
                    mainHandler.removeCallbacks(it)
                    clipboardDismissRunnable = null
                }
                clipboardContainer?.animate()?.alpha(0f)?.setDuration(150)?.withEndAction {
                    hideClipboardPill()
                }?.start()
            }
        }

        clipboardImagePill?.setOnClickListener {
            val img = lastClipboardImage
            if (img != null) {
                commitClipboardImage(img)
            }
        }

        val suggestionClickListener = View.OnClickListener { v ->
            if (v is TextView) {
                val selectedSuggestion = v.text.toString()
                if (selectedSuggestion.isEmpty() || selectedSuggestion == "📋 Atalho") return@OnClickListener

                if (selectedSuggestion.startsWith("↩ Desfazer")) {
                    val wasAiUndo = lastAiReplacedText != null
                    val toRestore = lastAiReplacedText ?: lastSwipeDeletedText ?: ""
                    if (toRestore.isNotEmpty()) {
                        val ic = currentInputConnection
                        ic?.beginBatchEdit()
                        localEditCount++
                        if (lastAiInsertedLength > 0) {
                            ic?.deleteSurroundingText(lastAiInsertedLength, 0)
                        }
                        ic?.commitText(toRestore, 1)
                        ic?.endBatchEdit()
                        triggerVibration()
                        playClickFeedback()
                    }
                    if (wasAiUndo && prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)) {
                        val origLen = toRestore.length
                        val suggLen = lastAiInsertedLength
                        scope.launch(Dispatchers.Default) {
                            predictionEngine.adaptationManager.recordAiOutcome(accepted = false, originalLen = origLen, suggestedLen = suggLen)
                        }
                    }
                    lastAiReplacedText = null
                    lastAiInsertedLength = 0
                    lastSwipeDeletedText = null
                    clearPredictionsUi()
                    return@OnClickListener
                }

                if (isAiBannerLayoutActive) {
                    if (v == suggestion3 && selectedSuggestion == "✕") {
                        aiWatcherJob?.cancel()
                        aiInfoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
                        val dismissedAi = activeAiSuggestion
                        if (dismissedAi != null && !dismissedAi.isError &&
                            prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)
                        ) {
                            scope.launch(Dispatchers.Default) {
                                predictionEngine.adaptationManager.recordAiOutcome(
                                    accepted = false,
                                    originalLen = dismissedAi.originalText.length,
                                    suggestedLen = dismissedAi.suggestionText.length
                                )
                            }
                        }
                        activeAiSuggestion = null
                        clearPredictionsUi()
                        triggerVibration()
                        return@OnClickListener
                    }

                    val aiResult = activeAiSuggestion
                    if (aiResult == null) {
                        if (selectedSuggestion.startsWith("✓")) {
                            clearPredictionsUi()
                            triggerVibration()
                        }
                        return@OnClickListener
                    }

                    if (v == suggestion2) {
                        if (aiResult.isError || selectedSuggestion.startsWith("⚙️") || selectedSuggestion.startsWith("⚠️")) {
                            playClickFeedback()
                            triggerVibration()
                            try {
                                val intent = Intent(this@StitchKeyboardService, MainActivity::class.java)
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                startActivity(intent)
                            } catch (_: Exception) {}
                            clearPredictionsUi()
                            return@OnClickListener
                        }

                        val ic = currentInputConnection ?: return@OnClickListener
                        val currentBefore = ic.getTextBeforeCursor(1000, 0)?.toString() ?: ""
                        val currentAfter = ic.getTextAfterCursor(1000, 0)?.toString() ?: ""
                        val combined = currentBefore + currentAfter
                        val cursorIndex = currentBefore.length
                        val target = aiResult.targetSpanText

                        ic.beginBatchEdit()
                        localEditCount++

                        var deleteBefore = aiResult.deleteBeforeCount
                        var deleteAfter = aiResult.deleteAfterCount

                        if (target.isNotEmpty() && combined.contains(target)) {
                            val targetIndex = combined.lastIndexOf(target)
                            if (targetIndex >= 0 && targetIndex <= cursorIndex && targetIndex + target.length >= cursorIndex) {
                                deleteBefore = cursorIndex - targetIndex
                                deleteAfter = (targetIndex + target.length) - cursorIndex
                            }
                        }

                        deleteBefore = deleteBefore.coerceIn(0, currentBefore.length)
                        deleteAfter = deleteAfter.coerceIn(0, currentAfter.length)

                        if (deleteBefore > 0 || deleteAfter > 0) {
                            ic.deleteSurroundingText(deleteBefore, deleteAfter)
                        }

                        val textToCommit = aiResult.suggestionText + " "
                        ic.commitText(textToCommit, 1)
                        ic.endBatchEdit()

                        if (prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)) {
                            val origLen = aiResult.originalText.length
                            val suggLen = aiResult.suggestionText.length
                            scope.launch(Dispatchers.Default) {
                                predictionEngine.adaptationManager.recordAiOutcome(accepted = true, originalLen = origLen, suggestedLen = suggLen)
                            }
                        }

                        triggerVibration()
                        playClickFeedback()
                        lastAiReplacedText = aiResult.originalText
                        lastAiInsertedLength = textToCommit.length
                        activeAiSuggestion = null
                        configureAiBannerLayout(false)
                        composingBuffer.setLength(0)
                        showAiUndoPill()
                        return@OnClickListener
                    }
                }

                if (selectedSuggestion in listOf("@corrigir", "@versiculo", "@ia", "@correcao", "@biblia")) {
                    val ic = currentInputConnection ?: return@OnClickListener
                    val beforeText = ic.getTextBeforeCursor(20, 0)?.toString() ?: ""
                    val deleteLen = if (beforeText.endsWith("@")) 1 else 0
                    ic.beginBatchEdit()
                    localEditCount++
                    if (deleteLen > 0) ic.deleteSurroundingText(deleteLen, 0)
                    ic.commitText("$selectedSuggestion ", 1)
                    ic.endBatchEdit()
                    triggerVibration()
                    playClickFeedback()
                    clearPredictionsUi()
                    return@OnClickListener
                }

                val ic = currentInputConnection ?: return@OnClickListener
                if (ghostTextManager.hasActiveGhost()) {
                    ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
                    syncGhostPlaneFlag()
                }
                val textBefore = ic.getTextBeforeCursor(50, 0)?.toString() ?: ""
                val tokenBefore = textBefore.takeLastWhile { !it.isWhitespace() }
                val isReplacingGlide = justCommittedGlide && lastGlideCommittedLength > 0 && composingBuffer.isEmpty()
                val prefixLen = when {
                    isReplacingGlide -> lastGlideCommittedLength
                    tokenBefore.isNotEmpty() -> tokenBefore.length
                    else -> composingBuffer.length
                }
                val rawExpansion = snippetManager.findExpansion(selectedSuggestion) ?: selectedSuggestion
                val expansion = if (isReplacingGlide && lastGlideCommittedRaw != null &&
                    lastGlideCommittedLength > 1 &&
                    textBefore.trimEnd().takeLast(lastGlideCommittedRaw!!.length).firstOrNull()?.isUpperCase() == true
                ) {
                    rawExpansion.replaceFirstChar { it.uppercase() }
                } else {
                    rawExpansion
                }

                ic.beginBatchEdit()
                if (prefixLen > 0) ic.deleteSurroundingText(prefixLen, 0)
                localEditCount++
                ic.commitText("$expansion ", 1)
                ic.endBatchEdit()

                val isSnippet = snippetManager.findExpansion(selectedSuggestion) != null ||
                    snippetManager.findExpansion(tokenBefore) != null
                if (isReplacingGlide) {
                    lastGlideCommittedLength = expansion.length + 1
                    lastGlideCommittedRaw = expansion
                    if (!isSnippet && !isIncognitoActive && isWordLearningEnabled && !isPrivateOrPassword(currentInputEditorInfo)) {
                        val prevBeforeGlide = secondLastCommittedWord
                        scope.launch(Dispatchers.Default) {
                            if (!prevBeforeGlide.isNullOrEmpty() && !prevBeforeGlide.equals(expansion, ignoreCase = true)) {
                                predictionEngine.learnBigram(prevBeforeGlide, expansion)
                            }
                            predictionEngine.learnWord(expansion, isExplicitlyChosen = true)
                        }
                    }
                    lastCommittedWord = expansion.lowercase()
                } else {
                    justCommittedGlide = false
                    lastGlideCommittedLength = 0
                    lastGlideCommittedRaw = null
                    if (!isSnippet) {
                        recordWordCommitted(expansion, isExplicitlyChosen = true)
                    } else {
                        lastCommittedWord = expansion
                    }
                }

                lastAutocorrection = null
                lastUndoneWord = null
                lastClipboardText = null
                lastClipboardImage = null
                justCommittedSpace = true
                composingBuffer.setLength(0)
                updateTrieNextMask()
                playClickFeedback()
                triggerVibration()
                clearPredictionsUi()
                scheduleAsyncPrediction("", lastCommittedWord)
            }
        }

        suggestion1?.setOnClickListener(suggestionClickListener)
        suggestion2?.setOnClickListener(suggestionClickListener)
        suggestion3?.setOnClickListener(suggestionClickListener)
    }

    private fun setOneHandedMode(mode: String) {
        prefOneHandedMode = mode
        getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
            .edit().putString("PREF_ONE_HANDED_MODE", mode).apply()
        applyOneHandedModeVisuals()
        planeOffsetCached = false
        if (::keyboardRoot.isInitialized) {
            keyboardRoot.post { cachePlaneOffset() }
        }
    }

    private fun applyOneHandedModeVisuals() {
        when (prefOneHandedMode) {
            "left" -> {
                oneHandedLeftPanel?.visibility = View.GONE
                oneHandedRightPanel?.visibility = View.VISIBLE
            }
            "right" -> {
                oneHandedLeftPanel?.visibility = View.VISIBLE
                oneHandedRightPanel?.visibility = View.GONE
            }
            else -> {
                oneHandedLeftPanel?.visibility = View.GONE
                oneHandedRightPanel?.visibility = View.GONE
            }
        }
    }

    private fun applyKeyShapeDrawables(view: View) {
        val keyRes = when (prefKeyShape) {
            "borderless" -> R.drawable.bg_key_borderless
            "pill" -> R.drawable.bg_key_circle
            else -> R.drawable.bg_key_sculpted_squircle
        }
        val cmdRes = when (prefKeyShape) {
            "borderless" -> R.drawable.bg_command_borderless
            "pill" -> R.drawable.bg_command_pill
            else -> R.drawable.bg_key_action_sculpted
        }

        val keypadNumIds = listOf(
            R.id.num_key_1, R.id.num_key_2, R.id.num_key_3,
            R.id.num_key_4, R.id.num_key_5, R.id.num_key_6,
            R.id.num_key_7, R.id.num_key_8, R.id.num_key_9,
            R.id.num_key_0, R.id.num_key_comma, R.id.num_key_dot
        )
        for (knid in keypadNumIds) {
            view.findViewById<View>(knid)?.setBackgroundResource(keyRes)
        }

        val commandIds = listOf(
            R.id.key_ai_wand_strip,
            R.id.num_key_clipboard_top, R.id.num_key_mic_top, R.id.num_key_settings_top,
            R.id.num_sym_minus, R.id.num_sym_slash, R.id.num_sym_colon,
            R.id.num_sym_paren_open, R.id.num_sym_paren_close, R.id.num_sym_dollar, R.id.num_sym_percent,
            R.id.num_key_abc, R.id.num_key_backspace, R.id.num_key_enter,
            R.id.btn_action_select_all, R.id.btn_action_copy, R.id.btn_action_cut, R.id.btn_action_paste,
            R.id.btn_clear_clipboard, R.id.btn_close_clipboard,
            R.id.btn_emoji_search_categories, R.id.btn_close_emoji_search
        )
        for (cid in commandIds) {
            view.findViewById<View>(cid)?.setBackgroundResource(cmdRes)
        }
    }

    private fun setShiftState(shifted: Boolean) {
        if (isCapsLock) return
        if (isShifted != shifted) {
            isShifted = shifted
            syncPlaneShiftState()
        }
    }

    private fun handleCharacterClick(baseChar: String) {
        try {
            handleCharacterClickInternal(baseChar)
        } catch (t: Throwable) {
            logServiceCrash("handleCharacterClick", t)
        }
    }

    private fun handleAcceptGhostText() {
        val ic = currentInputConnection ?: return
        val accepted = ghostTextManager.acceptGhostText(ic) { delta -> localEditCount += delta }
        syncGhostPlaneFlag()
        if (accepted != null) {
            triggerVibration(isSpecial = false)
            playClickFeedback(isSpecial = false)
            if (isShifted && !isCapsLock) {
                isShifted = false
                syncPlaneShiftState()
            }
            composingBuffer.setLength(0)
            justCommittedSpace = true
            justCommittedGlide = false
            lastGlideCommittedLength = 0
            lastGlideCommittedRaw = null
            lastAutocorrection = null
            lastUndoneWord = null
            recordWordCommitted(accepted.fullWord, isExplicitlyChosen = true)
            scheduleAsyncPrediction("", accepted.fullWord.lowercase())
        }
    }

    private fun handleCharacterClickInternal(baseChar: String) {
        if (isEmojiSearchMode) {
            emojiSearchQuery += if (isShifted) baseChar.uppercase() else baseChar.lowercase()
            updateEmojiSearchUi()
            return
        }
        val ic = currentInputConnection ?: return
        if (ghostTextManager.hasActiveGhost()) {
            ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
            syncGhostPlaneFlag()
        }
        justCommittedGlide = false
        lastGlideCommittedLength = 0
        lastGlideCommittedRaw = null
        lastAutocorrection = null
        lastUndoneWord = null
        lastClipboardText = null
        hideClipboardPill()

        if (isPunctuation(baseChar) && justCommittedSpace) {
            if ((baseChar == "." || baseChar == "?" || baseChar == "!") &&
                prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)
            ) {
                val sentenceSample = (ic.getTextBeforeCursor(160, 0)?.toString() ?: "").trim()
                if (sentenceSample.length >= 10) {
                    scope.launch(Dispatchers.Default) {
                        predictionEngine.adaptationManager.recordObservedSentence(sentenceSample + baseChar)
                    }
                }
            }
            ic.beginBatchEdit()
            localEditCount++
            ic.deleteSurroundingText(1, 0)
            ic.commitText("$baseChar ", 1)
            ic.endBatchEdit()
            composingBuffer.setLength(0)
            justCommittedSpace = true

            if (baseChar == "." || baseChar == "?") {
                setShiftState(true)
            }
            scheduleAsyncPrediction("")
            return
        }

        justCommittedSpace = false
        val charToCommit = if (isShifted && baseChar.length == 1 && baseChar[0].isLetter()) {
            baseChar.uppercase()
        } else if (baseChar.length == 1 && baseChar[0].isLetter() && !isShifted) {
            baseChar.lowercase()
        } else {
            baseChar
        }

        localEditCount++
        ic.commitText(charToCommit, 1)

        if (isShifted && !isCapsLock) {
            isShifted = false
            syncPlaneShiftState()
        }

        if (charToCommit == "!") {
            if (composingBuffer.isEmpty() || composingBuffer.startsWith("!")) {
                composingBuffer.append("!")
            } else {
                composingBuffer.setLength(0)
            }
        } else {
            val isAllWord = charToCommit.isNotEmpty() && charToCommit.all { isWordChar(it) }
            if (isAllWord) {
                composingBuffer.append(charToCommit)
            } else {
                if ((baseChar == "." || baseChar == "?") &&
                    prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo)
                ) {
                    val sentenceSample = (ic.getTextBeforeCursor(160, 0)?.toString() ?: "").trim()
                    if (sentenceSample.length >= 10) {
                        scope.launch(Dispatchers.Default) {
                            predictionEngine.adaptationManager.recordObservedSentence(sentenceSample)
                        }
                    }
                }
                composingBuffer.setLength(0)
                if (baseChar == "." || baseChar == "?") {
                    setShiftState(true)
                }
            }
        }
        scheduleAsyncPrediction(composingBuffer.toString())
    }

    private fun handleBackspace() {
        try {
            handleBackspaceInternal()
        } catch (t: Throwable) {
            logServiceCrash("handleBackspace", t)
        }
    }

    private fun handleBackspaceInternal() {
        if (isEmojiSearchMode) {
            if (emojiSearchQuery.isNotEmpty()) {
                emojiSearchQuery = emojiSearchQuery.dropLast(1)
                updateEmojiSearchUi()
            }
            return
        }
        val ic = currentInputConnection ?: return
        if (ghostTextManager.hasActiveGhost()) {
            ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
            syncGhostPlaneFlag()
        } else {
            ghostTextManager.clearGhostText(ic)
        }
        justCommittedSpace = false
        lastSpaceTime = 0L

        val selectedText = ic.getSelectedText(0)

        if (justCommittedGlide && lastGlideCommittedLength > 0 && selectedText.isNullOrEmpty()) {
            val deleteLen = lastGlideCommittedLength
            justCommittedGlide = false
            lastGlideCommittedLength = 0
            lastGlideCommittedRaw = null
            ic.beginBatchEdit()
            localEditCount++
            ic.deleteSurroundingText(deleteLen, 0)
            ic.endBatchEdit()
            composingBuffer.setLength(0)
            lastCommittedWord = secondLastCommittedWord
            secondLastCommittedWord = null
            scheduleAsyncPrediction("")
            return
        }

        val autoUndo = lastAutocorrection
        if (autoUndo != null) {
            lastAutocorrection = null
            lastUndoneWord = autoUndo.originalWord

            if (!isIncognitoActive && isWordLearningEnabled && !isPrivateOrPassword(currentInputEditorInfo)) {
                val orig = autoUndo.originalWord
                val corr = autoUndo.correctedWord
                scope.launch(Dispatchers.Default) {
                    predictionEngine.recordRejectedCorrection(orig, corr)
                }
            }

            ic.beginBatchEdit()
            localEditCount++
            val deleteLen = autoUndo.correctedWord.length + 1
            ic.deleteSurroundingText(deleteLen, 0)
            ic.commitText(autoUndo.originalWord, 1)
            ic.endBatchEdit()

            composingBuffer.setLength(0)
            composingBuffer.append(autoUndo.originalWord)
            scheduleAsyncPrediction(composingBuffer.toString())
            return
        }

        lastAutocorrection = null
        localEditCount++
        if (selectedText.isNullOrEmpty()) {
            ic.deleteSurroundingText(1, 0)
            if (composingBuffer.isNotEmpty()) {
                composingBuffer.deleteCharAt(composingBuffer.length - 1)
            } else {
                syncComposingBufferFromIme()
            }
        } else {
            ic.commitText("", 1)
            composingBuffer.setLength(0)
        }
        scheduleAsyncPrediction(composingBuffer.toString())
    }

    private fun deleteWordBeforeCursor(): String {
        val ic = currentInputConnection ?: return ""
        if (ghostTextManager.hasActiveGhost()) {
            ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
            syncGhostPlaneFlag()
        }
        justCommittedGlide = false
        lastGlideCommittedLength = 0
        lastGlideCommittedRaw = null
        localEditCount++
        if (composingBuffer.isNotEmpty()) {
            val deleted = composingBuffer.toString()
            val len = composingBuffer.length
            composingBuffer.setLength(0)
            ic.deleteSurroundingText(len, 0)
            scheduleAsyncPrediction("")
            return deleted
        }
        val text = ic.getTextBeforeCursor(50, 0)?.toString() ?: ""
        if (text.isEmpty()) {
            ic.deleteSurroundingText(1, 0)
            return ""
        }
        var i = text.length - 1
        while (i >= 0 && text[i].isWhitespace()) i--
        while (i >= 0 && !text[i].isWhitespace()) i--
        val deleteCount = text.length - 1 - i
        val deleted = if (deleteCount > 0) text.substring(text.length - deleteCount) else ""
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        scheduleAsyncPrediction("")
        return deleted
    }

    private fun showUndoDeletePill(deletedText: String) {
        if (!prefUndoDelete || deletedText.isBlank()) return
        lastSwipeDeletedText = deletedText
        val preview = if (deletedText.length > 8) deletedText.take(7) + "…" else deletedText
        updateSuggestionView(suggestion1, "")
        updateSuggestionView(suggestion2, "↩ Desfazer \"$preview\"")
        updateSuggestionView(suggestion3, "")
        updateTopStripVisibility()

        undoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        undoDismissRunnable = Runnable {
            if (suggestion2?.text?.startsWith("↩ Desfazer") == true) {
                lastSwipeDeletedText = null
                clearPredictionsUi()
            }
        }
        mainHandler.postDelayed(undoDismissRunnable!!, 4500L)
    }

    private fun handleEnter() {
        val ic = currentInputConnection
        if (ghostTextManager.hasActiveGhost()) {
            ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
            syncGhostPlaneFlag()
        }
        if (prefAdaptiveAiEvolution && !isIncognitoActive && !isPrivateOrPassword(currentInputEditorInfo) && ic != null) {
            val sentenceSample = (ic.getTextBeforeCursor(160, 0)?.toString() ?: "").trim()
            if (sentenceSample.length >= 10) {
                scope.launch(Dispatchers.Default) {
                    predictionEngine.adaptationManager.recordObservedSentence(sentenceSample)
                }
            }
        }
        lastAutocorrection = null
        lastUndoneWord = null
        justCommittedGlide = false
        lastGlideCommittedLength = 0
        lastGlideCommittedRaw = null
        lastCommittedWord = null
        secondLastCommittedWord = null
        composingBuffer.setLength(0)
        clearPredictionsUi()
        if (ic == null) return

        val editorInfo = currentInputEditorInfo
        val resolution = com.example.engine.EnterKeyActionResolver.resolve(editorInfo, prefEnterMode)
        if (resolution.tapIsNewline) {
            commitNewline(ic, editorInfo)
            return
        }

        performEditorEnterAction(ic, editorInfo)
    }

    private fun handleEnterLongPress() {
        val ic = currentInputConnection ?: return
        if (ghostTextManager.hasActiveGhost()) {
            ghostTextManager.clearGhostText(ic) { delta -> localEditCount += delta }
            syncGhostPlaneFlag()
        }
        triggerVibration(isSpecial = true)
        playClickFeedback(isSpecial = true)
        lastAutocorrection = null
        lastUndoneWord = null
        justCommittedGlide = false
        lastGlideCommittedLength = 0
        lastGlideCommittedRaw = null
        lastCommittedWord = null
        secondLastCommittedWord = null
        composingBuffer.setLength(0)
        clearPredictionsUi()
        val editorInfo = currentInputEditorInfo
        val resolution = com.example.engine.EnterKeyActionResolver.resolve(editorInfo, prefEnterMode)
        if (resolution.longPressIsNewline) {
            commitNewline(ic, editorInfo)
        } else {
            performEditorEnterAction(ic, editorInfo)
        }
    }

    private fun commitNewline(ic: InputConnection, editorInfo: EditorInfo?) {
        localEditCount++
        ic.commitText("\n", 1)
        justCommittedSpace = false
        if (shouldAutoCapitalize(editorInfo)) {
            setShiftState(true)
        }
    }

    private fun performEditorEnterAction(ic: InputConnection, editorInfo: EditorInfo?) {
        localEditCount++
        if (editorInfo != null) {
            val actionId = editorInfo.actionId
            val imeOptions = editorInfo.imeOptions
            val actionMasked = imeOptions and EditorInfo.IME_MASK_ACTION
            if (actionId != 0) {
                ic.performEditorAction(actionId)
            } else if (actionMasked != EditorInfo.IME_ACTION_NONE && actionMasked != EditorInfo.IME_ACTION_UNSPECIFIED) {
                ic.performEditorAction(actionMasked)
            } else {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun playClickFeedback(isSpecial: Boolean = false) {
        if (!prefSoundFeedback) return
        if (::acousticSoundEngine.isInitialized) {
            acousticSoundEngine.playSound(isSpecialKey = isSpecial)
        }
    }

    private fun triggerVibration(isSpecial: Boolean = false) {
        if (!prefHapticFeedback || prefHapticDurationMs <= 0) return
        if (::hapticEngine.isInitialized) {
            val anchor = tesseraKeyPlane ?: if (::keyboardRoot.isInitialized) keyboardRoot else null
            if (isSpecial) hapticEngine.performSpecialKey(anchor) else hapticEngine.performKeyPress(anchor)
        }
    }

    private fun showKeyPopupForRect(char: String, visualRect: RectF) {
        if (!prefKeyPopup) return
        if (!::previewPopup.isInitialized || !::previewPopupText.isInitialized) return
        if (!planeOffsetCached) cachePlaneOffset()

        previewPopupText.text = char
        previewPopupText.setTextColor(if (currentTheme == "Light") Color.parseColor("#1C1917") else Color.WHITE)
        previewPopup.background = getPopupBackground(this)

        val density = resources.displayMetrics.density
        val popupWidth = if (previewPopup.width > 0) previewPopup.width else (54 * density).toInt()
        val popupHeight = if (previewPopup.height > 0) previewPopup.height else (58 * density).toInt()

        val rootWidth = if (::keyboardRoot.isInitialized && keyboardRoot.width > 0) keyboardRoot.width else resources.displayMetrics.widthPixels
        val minX = 4 * density
        val maxX = (rootWidth - popupWidth - (4 * density)).toFloat()
        val x = planeOffsetX + visualRect.left
        val y = planeOffsetY + visualRect.top
        val targetX = (x + (visualRect.width() - popupWidth) / 2f).coerceIn(minX, maxX.coerceAtLeast(minX))

        previewPopup.translationX = targetX
        previewPopup.translationY = (y - popupHeight - (6 * density)).coerceAtLeast(2 * density)
        previewPopup.alpha = 1f
        previewPopup.visibility = View.VISIBLE
    }

    private fun hideKeyPopup() {
        if (::previewPopup.isInitialized && previewPopup.visibility != View.GONE) {
            previewPopup.visibility = View.GONE
        }
    }

    private fun startWaveAnimation(view: View) {
        waveJob?.cancel()
        waveJob = scope.launch(Dispatchers.Main) {
            val bars = listOf(
                view.findViewById<View>(R.id.wave_bar_1),
                view.findViewById<View>(R.id.wave_bar_2),
                view.findViewById<View>(R.id.wave_bar_3),
                view.findViewById<View>(R.id.wave_bar_4),
                view.findViewById<View>(R.id.wave_bar_5)
            )
            var time = 0f
            while (voiceRoot.visibility == View.VISIBLE) {
                time += 0.2f
                bars.forEachIndexed { index, bar ->
                    if (bar != null) {
                        val scale = 1f + 0.8f * kotlin.math.sin((time + index).toDouble()).toFloat()
                        bar.scaleY = scale.coerceIn(0.4f, 1.8f)
                    }
                }
                delay(32)
            }
            for (bar in bars) {
                bar?.animate()?.scaleY(1.0f)?.setDuration(150)?.start()
            }
        }
    }

    private fun startListening() {
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { voiceText?.text = "Ouvindo..." }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {
                    val scale = 1.0f + (rmsdB / 10f).coerceIn(0f, 1f)
                    voiceRoot.findViewById<View>(R.id.voice_pulse_bg)?.animate()?.scaleX(scale)?.scaleY(scale)?.setDuration(50)?.start()
                }
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { voiceText?.text = "Processando..." }
                override fun onError(error: Int) {
                    voiceText?.text = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Não entendi"
                        SpeechRecognizer.ERROR_NETWORK -> "Erro de rede"
                        SpeechRecognizer.ERROR_AUDIO -> "Erro de áudio"
                        else -> "Erro: $error"
                    }
                    isListening = false
                    scope.launch(Dispatchers.Main) {
                        delay(1500)
                        if (!isListening && voiceRoot.visibility == View.VISIBLE) {
                            stopListening()
                            voiceRoot.visibility = View.GONE
                            keyboardRoot.visibility = View.VISIBLE
                        }
                    }
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        val text = matches[0]
                        localEditCount++
                        composingBuffer.setLength(0)
                        currentInputConnection?.commitText("$text ", 1)
                        voiceText?.text = text
                    }
                    isListening = false
                    scope.launch(Dispatchers.Main) {
                        delay(1000)
                        if (!isListening && voiceRoot.visibility == View.VISIBLE) {
                            stopListening()
                            voiceRoot.visibility = View.GONE
                            keyboardRoot.visibility = View.VISIBLE
                        }
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        voiceText?.text = matches[0]
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        try {
            speechRecognizer?.startListening(intent)
            isListening = true
            voiceText?.text = "Preparando..."
        } catch (_: Exception) {
            Toast.makeText(this, "Reconhecimento de voz não disponível", Toast.LENGTH_SHORT).show()
            voiceRoot.visibility = View.GONE
            keyboardRoot.visibility = View.VISIBLE
        }
    }

    private fun stopListening() {
        speechRecognizer?.stopListening()
        isListening = false
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (::clipboardHistoryRoot.isInitialized && clipboardHistoryRoot.visibility == View.VISIBLE) {
                hideClipboardHistory()
                return true
            }
            if (::cursorPadRoot.isInitialized && cursorPadRoot.visibility == View.VISIBLE) {
                hideCursorPad()
                return true
            }
            if (::emojiRoot.isInitialized && emojiRoot.visibility == View.VISIBLE) {
                emojiRoot.visibility = View.GONE
                if (::keyboardRoot.isInitialized) keyboardRoot.visibility = View.VISIBLE
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::acousticSoundEngine.isInitialized) {
            acousticSoundEngine.release()
        }
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboardListener?.let { cm?.removePrimaryClipChangedListener(it) }
        } catch (_: Exception) {}
        unregisterScreenshotObserver()
        clipboardDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        aiUndoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        aiInfoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        undoDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        clipboardCheckJob?.cancel()
        predictionJob?.cancel()
        aiWatcherJob?.cancel()
        waveJob?.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        serviceJob.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
    }

    private fun getPopupBackground(context: Context): Drawable {
        val prefs = context.getSharedPreferences("StitchPrefs", Context.MODE_PRIVATE)
        val style = prefs.getString("PREF_POPUP_STYLE", "dark_glass") ?: "dark_glass"
        val gd = GradientDrawable()
        gd.shape = GradientDrawable.RECTANGLE
        val density = context.resources.displayMetrics.density
        gd.cornerRadius = 18f * density

        if (currentTheme == "Light") {
            gd.setColor(Color.parseColor("#FAF7F4EB"))
            gd.setStroke((1.2f * density).toInt(), Color.parseColor("#DDD8CB"))
            return gd
        }

        when (style) {
            "obsidian" -> {
                gd.setColor(Color.parseColor("#F512151E"))
                gd.setStroke((1.2f * density).toInt(), Color.parseColor("#334155"))
            }
            "neon_cyan" -> {
                gd.setColor(Color.parseColor("#EE0B1E2E"))
                gd.setStroke((1.2f * density).toInt(), Color.parseColor("#00E5FF"))
            }
            "emerald" -> {
                gd.setColor(Color.parseColor("#EE09241B"))
                gd.setStroke((1.2f * density).toInt(), Color.parseColor("#10B981"))
            }
            "purple" -> {
                gd.setColor(Color.parseColor("#EE1E1035"))
                gd.setStroke((1.2f * density).toInt(), Color.parseColor("#A855F7"))
            }
            "amber" -> {
                gd.setColor(Color.parseColor("#EE29160B"))
                gd.setStroke((1.2f * density).toInt(), Color.parseColor("#F59E0B"))
            }
            else -> {
                gd.setColor(Color.parseColor("#F21E232E"))
                gd.setStroke((1.2f * density).toInt(), Color.parseColor("#38BDF8"))
            }
        }
        return gd
    }
}