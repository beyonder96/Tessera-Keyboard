package com.example.manager

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.inline.InlineContentView
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import com.example.R
import com.example.ui.keyboard.KeyboardPalette
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Manages Android 11+ (API 30+) Inline Autofill suggestions so Google Password Manager,
 * Google Wallet (cards), addresses, and SMS OTP codes appear natively inside the
 * Tessera Keyboard top strip.
 */
class InlineAutofillManager(private val context: Context) {

    private val inflateExecutor: Executor = Executors.newSingleThreadExecutor()
    private var activeGeneration = 0L
    private var hasActiveSuggestions = false

    fun hasSuggestions(): Boolean = hasActiveSuggestions

    @RequiresApi(Build.VERSION_CODES.R)
    fun createRequest(uiExtras: Bundle, palette: KeyboardPalette): InlineSuggestionsRequest? {
        return try {
            val density = context.resources.displayMetrics.density
            val minWidth = (40f * density).toInt()
            val maxWidth = (280f * density).toInt()
            val minHeight = (32f * density).toInt()
            val maxHeight = (38f * density).toInt()

            val stylesBundle = buildStylesBundle(palette, density)
            val spec = InlinePresentationSpec.Builder(
                Size(minWidth, minHeight),
                Size(maxWidth, maxHeight)
            ).setStyle(stylesBundle).build()

            val specs = ArrayList<InlinePresentationSpec>(MAX_SUGGESTION_COUNT)
            for (i in 0 until MAX_SUGGESTION_COUNT) {
                specs.add(spec)
            }

            InlineSuggestionsRequest.Builder(specs)
                .setMaxSuggestionCount(MAX_SUGGESTION_COUNT)
                .setExtras(uiExtras)
                .build()
        } catch (_: Throwable) {
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun buildStylesBundle(palette: KeyboardPalette, density: Float): Bundle {
        val padH = (12f * density).toInt()
        val padV = (4f * density).toInt()
        val iconMargin = (6f * density).toInt()

        val chipBgIcon = Icon.createWithResource(context, R.drawable.bg_autofill_chip).apply {
            setTint(palette.actionKeyBgColor)
        }
        val singleIconBg = Icon.createWithResource(context, R.drawable.bg_autofill_chip).apply {
            setTint(palette.actionKeyBgColor)
        }

        val chipStyle = ViewStyle.Builder()
            .setBackground(chipBgIcon)
            .setPadding(padH, padV, padH, padV)
            .build()

        val singleIconStyle = ViewStyle.Builder()
            .setBackground(singleIconBg)
            .setPadding((8f * density).toInt(), padV, (8f * density).toInt(), padV)
            .build()

        val titleStyle = TextViewStyle.Builder()
            .setTextColor(palette.textColor)
            .setTextSize(13f)
            .build()

        val subtitleStyle = TextViewStyle.Builder()
            .setTextColor(palette.inactiveTextColor)
            .setTextSize(11f)
            .build()

        val startIconStyle = ImageViewStyle.Builder()
            .setLayoutMargin(0, 0, iconMargin, 0)
            .build()

        val endIconStyle = ImageViewStyle.Builder()
            .setLayoutMargin(iconMargin, 0, 0, 0)
            .build()

        val style = InlineSuggestionUi.newStyleBuilder()
            .setChipStyle(chipStyle)
            .setSingleIconChipStyle(singleIconStyle)
            .setTitleStyle(titleStyle)
            .setSubtitleStyle(subtitleStyle)
            .setStartIconStyle(startIconStyle)
            .setEndIconStyle(endIconStyle)
            .build()

        return UiVersions.newStylesBuilder()
            .addStyle(style)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun handleResponse(
        response: InlineSuggestionsResponse,
        scrollView: HorizontalScrollView?,
        scrollableContainer: LinearLayout?,
        pinnedContainer: LinearLayout?,
        onVisibilityChanged: (Boolean) -> Unit
    ) {
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty() || scrollableContainer == null) {
            clear(scrollableContainer, pinnedContainer)
            onVisibilityChanged(false)
            return
        }

        val generation = ++activeGeneration
        scrollableContainer.removeAllViews()
        pinnedContainer?.removeAllViews()
        pinnedContainer?.visibility = View.GONE

        val density = context.resources.displayMetrics.density
        val chipHeight = (34f * density).toInt()
        val chipSpacing = (6f * density).toInt()

        var remaining = suggestions.size
        var addedCount = 0

        for (suggestion in suggestions) {
            inflateSuggestion(
                suggestion = suggestion,
                chipHeight = chipHeight,
                chipSpacing = chipSpacing,
                generation = generation,
                scrollView = scrollView,
                scrollableContainer = scrollableContainer,
                pinnedContainer = pinnedContainer,
                onOneDone = { added ->
                    if (generation != activeGeneration) return@inflateSuggestion
                    if (added) addedCount++
                    remaining--
                    if (remaining <= 0) {
                        hasActiveSuggestions = addedCount > 0
                        onVisibilityChanged(hasActiveSuggestions)
                    }
                }
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun inflateSuggestion(
        suggestion: InlineSuggestion,
        chipHeight: Int,
        chipSpacing: Int,
        generation: Long,
        scrollView: HorizontalScrollView?,
        scrollableContainer: LinearLayout,
        pinnedContainer: LinearLayout?,
        onOneDone: (Boolean) -> Unit
    ) {
        try {
            val size = Size(ViewGroup.LayoutParams.WRAP_CONTENT, chipHeight)
            suggestion.inflate(context, size, inflateExecutor) { contentView: InlineContentView? ->
                scrollableContainer.post {
                    if (generation != activeGeneration || contentView == null) {
                        onOneDone(false)
                        return@post
                    }

                    contentView.setZOrderedOnTop(true)
                    val lp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        chipHeight
                    ).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        marginEnd = chipSpacing
                    }

                    val isPinned = suggestion.info.isPinned
                    if (isPinned && pinnedContainer != null) {
                        pinnedContainer.addView(contentView, lp)
                        pinnedContainer.visibility = View.VISIBLE
                    } else {
                        scrollableContainer.addView(contentView, lp)
                    }

                    scrollView?.let { sv ->
                        updateClipBoundsForScroll(sv, scrollableContainer)
                    }
                    onOneDone(true)
                }
            }
        } catch (_: Throwable) {
            scrollableContainer.post { onOneDone(false) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun bindScrollClipping(scrollView: HorizontalScrollView, container: LinearLayout) {
        scrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            updateClipBoundsForScroll(scrollView, container)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun updateClipBoundsForScroll(scrollView: HorizontalScrollView, container: LinearLayout) {
        val visibleRect = Rect()
        if (!scrollView.getGlobalVisibleRect(visibleRect)) return
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child is InlineContentView) {
                val childRect = Rect()
                if (child.getGlobalVisibleRect(childRect)) {
                    val clip = Rect(
                        (visibleRect.left - childRect.left).coerceAtLeast(0),
                        (visibleRect.top - childRect.top).coerceAtLeast(0),
                        (visibleRect.right - childRect.left).coerceAtMost(child.width),
                        (visibleRect.bottom - childRect.top).coerceAtMost(child.height)
                    )
                    child.clipBounds = clip
                }
            }
        }
    }

    fun clear(scrollableContainer: LinearLayout?, pinnedContainer: LinearLayout?) {
        activeGeneration++
        hasActiveSuggestions = false
        scrollableContainer?.removeAllViews()
        pinnedContainer?.removeAllViews()
        pinnedContainer?.visibility = View.GONE
    }

    companion object {
        private const val MAX_SUGGESTION_COUNT = 6
    }
}
