package com.example

import android.content.Context
import android.content.res.XmlResourceParser
import android.graphics.RectF
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.example.engine.PredictionEngine
import com.example.manager.ClipboardHistoryManager
import com.example.manager.ClipboardImageStore
import com.example.manager.InlineAutofillManager
import com.example.ui.keyboard.DynamicThemeResolver
import com.example.ui.keyboard.TesseraKeyPlaneView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TesseraUpgradeTest {

    @Test
    fun testClipboardHistoryImageEntriesPinAndClear() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ClipboardImageStore(context)
        val manager = ClipboardHistoryManager(context, store)
        manager.clearUnpinned()

        val img1 = manager.addImageEntry("shot_1.png", "image/png", isScreenshot = true, sourceKey = "ms:101:1")
        val img2 = manager.addImageEntry("shot_2.png", "image/png", isScreenshot = false, sourceKey = "cb:202")
        assertNotNull(img1)
        assertNotNull(img2)
        assertTrue(manager.hasSourceKey("ms:101:1"))

        // Duplicate sourceKey updates timestamp instead of creating duplicate entry
        val dup = manager.addImageEntry("shot_1_dup.png", "image/png", isScreenshot = true, sourceKey = "ms:101:1")
        assertNotNull(dup)
        assertEquals(2, manager.getEntries().count { it.isImage })

        // Pin img1 and clear unpinned
        manager.togglePin(img1!!.id)
        manager.clearUnpinned()

        val remaining = manager.getEntries()
        assertEquals(1, remaining.size)
        assertTrue(remaining[0].isImage)
        assertTrue(remaining[0].isPinned)
        assertTrue(remaining[0].isScreenshot)
    }

    @Test
    fun testKeyPlaneQwertyVsAbnt2AndBounds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val plane = TesseraKeyPlaneView(context)
        plane.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.AT_MOST)
        )
        plane.layout(0, 0, 1080, plane.measuredHeight)

        // Default clean QWERTY: no dedicated 'ç' key
        plane.useAbnt2Layout = false
        val qwertyBounds = plane.getKeyBoundsMap()
        assertTrue(qwertyBounds.containsKey('a'))
        assertTrue(qwertyBounds.containsKey('l'))
        assertFalse(qwertyBounds.containsKey('ç'))

        // ABNT2 enabled: dedicated 'ç' key appears
        plane.useAbnt2Layout = true
        val abntBounds = plane.getKeyBoundsMap()
        assertTrue(abntBounds.containsKey('ç'))
        assertTrue(abntBounds['ç']!!.width() > 0)
    }

    @Test
    fun testPredictionEngineSelectiveCacheInvalidation() {
        val engine = PredictionEngine()
        val beforeUnrelated = engine.getPredictions("ca")
        assertTrue(beforeUnrelated.isNotEmpty())

        engine.getPredictions("xyz")
        engine.learnWord("xyzw")

        val afterLearned = engine.getPredictions("xyz")
        assertTrue(afterLearned.contains("xyzw"))
        // Unrelated prefix remains intact
        assertEquals(beforeUnrelated, engine.getPredictions("ca"))
    }

    @Test
    fun testInlineAutofillRequestAndMethodXmlConfig() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = InlineAutofillManager(context)
        val palette = DynamicThemeResolver.resolve(context, "Dark")
        val request = manager.createRequest(Bundle(), palette)
        assertNotNull(request)
        assertTrue(request!!.maxSuggestionCount >= 4)

        // Verify res/xml/method.xml declares supportsInlineSuggestions=true
        val parser = context.resources.getXml(R.xml.method)
        var foundSupportsInline = false
        var eventType = parser.eventType
        while (eventType != XmlResourceParser.END_DOCUMENT) {
            if (eventType == XmlResourceParser.START_TAG && parser.name == "input-method") {
                for (i in 0 until parser.attributeCount) {
                    if (parser.getAttributeName(i) == "supportsInlineSuggestions" &&
                        parser.getAttributeValue(i) == "true"
                    ) {
                        foundSupportsInline = true
                    }
                }
            }
            eventType = parser.next()
        }
        assertTrue("method.xml must enable android:supportsInlineSuggestions=\"true\"", foundSupportsInline)
    }

    @Test
    fun testKeyPlaneCommaOverrideForEmailAndUri() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val plane = TesseraKeyPlaneView(context)
        plane.layout(0, 0, 1080, 600)

        var emitted: String? = null
        plane.listener = object : TesseraKeyPlaneView.KeyPlaneListener {
            override fun onChar(char: String) { emitted = char }
            override fun onBackspace() {}
            override fun onBackspaceWordDelete() {}
            override fun onBackspaceSwipeRestore() {}
            override fun onBackspaceSwipeCommit() {}
            override fun onSpace() {}
            override fun onEnter() {}
            override fun onShiftClick(isDoubleClick: Boolean) {}
            override fun onModeToggle() {}
            override fun onExtendedModeToggle() {}
            override fun onFlickUp(char: String) {}
            override fun onSpaceTrackpad(deltaSteps: Int, isSelecting: Boolean) {}
            override fun onGlideStart(x: Float, y: Float) {}
            override fun onGlideMove(x: Float, y: Float, time: Long) {}
            override fun onGlideEnd() {}
            override fun onKeyTouchDown(isSpecialKey: Boolean) {}
            override fun onAccentSelectedTick() {}
            override fun onOpenEmoji() {}
            override fun onSwipeDownHide() {}
            override fun onKeyPreviewShow(label: String, visualRect: RectF) {}
            override fun onKeyPreviewHide() {}
        }

        plane.commaOverrideChar = "@"
        // Comma key sits in row 4 between x = 14.5%..24.5% of 1080 => ~210f, y near bottom => ~540f
        val down = android.view.MotionEvent.obtain(0L, 0L, android.view.MotionEvent.ACTION_DOWN, 210f, 540f, 0)
        val up = android.view.MotionEvent.obtain(0L, 20L, android.view.MotionEvent.ACTION_UP, 210f, 540f, 0)
        plane.onTouchEvent(down)
        plane.onTouchEvent(up)
        assertEquals("@", emitted)
    }

    @Test
    fun testClipboardImageStoreMimeNormalizationAndTranscoding() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ClipboardImageStore(context)

        assertEquals("image/jpeg", store.normalizeConcreteMimeType("image/jpg"))
        assertEquals("image/png", store.normalizeConcreteMimeType("image/PNG; charset=utf-8"))
        assertNull(store.normalizeConcreteMimeType("image/*"))
        assertNull(store.normalizeConcreteMimeType("text/plain"))

        // Create a real PNG image file and ingest it with wildcard "image/*"
        val sampleBmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        val sourceFile = java.io.File(context.cacheDir, "test_screenshot_source.png")
        java.io.FileOutputStream(sourceFile).use { out ->
            sampleBmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        sampleBmp.recycle()

        val ingested = store.ingestFromUri(
            sourceUri = android.net.Uri.fromFile(sourceFile),
            mimeType = "image/*",
            isScreenshot = true,
            sourceKey = "test:shot"
        )
        assertNotNull(ingested)
        assertEquals("image/png", ingested!!.mimeType)
        assertTrue(ingested.fileName.endsWith(".png"))

        // Direct match when app accepts image/*
        val wildcardPrepared = store.prepareForSupportedMimes(
            fileName = ingested.fileName,
            currentMimeType = ingested.mimeType,
            supportedMimes = arrayOf("image/*")
        )
        assertNotNull(wildcardPrepared)
        assertEquals("image/png", wildcardPrepared!!.mimeType)

        // Automatic transcoding when app only accepts image/jpeg
        val jpegPrepared = store.prepareForSupportedMimes(
            fileName = ingested.fileName,
            currentMimeType = ingested.mimeType,
            supportedMimes = arrayOf("image/jpeg")
        )
        assertNotNull(jpegPrepared)
        assertEquals("image/jpeg", jpegPrepared!!.mimeType)
        assertNotEquals(ingested.contentUri, jpegPrepared.contentUri)

        store.deleteFile(ingested.fileName)
        sourceFile.delete()
    }
}
