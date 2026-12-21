package com.example

import com.example.engine.KeyRect
import com.example.engine.ParticipativeAiEngine
import com.example.engine.PredictionEngine
import com.example.engine.TrajectoryPoint
import com.example.engine.TrieDictionary
import com.example.manager.GhostTextManager
import com.example.manager.UserAdaptationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeAndAdaptiveEngineTest {

    private fun buildQwertyKeyBounds(): Map<Char, KeyRect> {
        val keyBounds = mutableMapOf<Char, KeyRect>()
        val r1 = "qwertyuiop"
        for (i in r1.indices) {
            val left = i * 40
            keyBounds[r1[i]] = KeyRect(left, 0, left + 40, 55)
        }
        val r2 = "asdfghjklç"
        for (i in r2.indices) {
            val left = i * 40
            keyBounds[r2[i]] = KeyRect(left, 55, left + 40, 110)
        }
        val r3 = "zxcvbnm"
        for (i in r3.indices) {
            val left = i * 40 + 40
            keyBounds[r3[i]] = KeyRect(left, 110, left + 40, 165)
        }
        return keyBounds
    }

    private fun buildSwipeTrajectory(
        word: String,
        keyBounds: Map<Char, KeyRect>,
        stepMs: Long = 35L
    ): List<TrajectoryPoint> {
        val pts = mutableListOf<TrajectoryPoint>()
        var time = 1000L
        val chars = word.lowercase().toList()
        for (idx in chars.indices) {
            val cur = keyBounds[chars[idx]] ?: continue
            if (idx > 0 && chars[idx] == chars[idx - 1]) {
                // Simulate corner dwell on consecutive double letters (e.g., "rr", "ss")
                repeat(3) {
                    pts.add(TrajectoryPoint(cur.cx, cur.cy, time))
                    time += stepMs
                }
                continue
            }
            if (pts.isEmpty()) {
                pts.add(TrajectoryPoint(cur.cx, cur.cy, time))
                time += stepMs
            } else {
                val prev = pts.last()
                val steps = 4
                for (s in 1..steps) {
                    val t = s.toFloat() / steps
                    val x = prev.x + (cur.cx - prev.x) * t
                    val y = prev.y + (cur.cy - prev.y) * t
                    pts.add(TrajectoryPoint(x, y, time))
                    time += stepMs / steps
                }
                // Brief anchor settle
                pts.add(TrajectoryPoint(cur.cx, cur.cy, time))
                time += stepMs
            }
        }
        return pts
    }

    @Test
    fun testSwipeRepeatedNonAdjacentLetters() {
        val engine = PredictionEngine()
        val bounds = buildQwertyKeyBounds()

        val casaCandidates = engine.getSwipePredictionsWithKeyRects(
            buildSwipeTrajectory("casa", bounds), bounds
        )
        assertTrue("Expected 'casa' in $casaCandidates", casaCandidates.contains("casa"))

        val comoCandidates = engine.getSwipePredictionsWithKeyRects(
            buildSwipeTrajectory("como", bounds), bounds
        )
        assertTrue("Expected 'como' in $comoCandidates", comoCandidates.contains("como"))

        val paraCandidates = engine.getSwipePredictionsWithKeyRects(
            buildSwipeTrajectory("para", bounds), bounds
        )
        assertTrue("Expected 'para' in $paraCandidates", paraCandidates.contains("para"))
    }

    @Test
    fun testSwipeConsecutiveDoubleLettersAndTailWords() {
        val engine = PredictionEngine()
        val bounds = buildQwertyKeyBounds()

        val carroCandidates = engine.getSwipePredictionsWithKeyRects(
            buildSwipeTrajectory("carro", bounds), bounds
        )
        assertTrue("Expected 'carro' in $carroCandidates", carroCandidates.contains("carro"))

        val issoCandidates = engine.getSwipePredictionsWithKeyRects(
            buildSwipeTrajectory("isso", bounds), bounds
        )
        assertTrue("Expected 'isso' in $issoCandidates", issoCandidates.contains("isso"))

        val obrigadoCandidates = engine.getSwipePredictionsWithKeyRects(
            buildSwipeTrajectory("obrigado", bounds), bounds
        )
        assertTrue("Expected 'obrigado' in $obrigadoCandidates", obrigadoCandidates.contains("obrigado"))

        val trabalhoCandidates = engine.getSwipePredictionsWithKeyRects(
            buildSwipeTrajectory("trabalho", bounds), bounds
        )
        assertTrue("Expected 'trabalho' in $trabalhoCandidates", trabalhoCandidates.contains("trabalho"))
    }

    @Test
    fun testTrieBestFirstOvercomesAlphabeticalCutoff() {
        val trie = TrieDictionary()
        // Insert 220 low-frequency words alphabetically before "palavra"
        for (i in 0 until 220) {
            val suffix = "${'a' + (i / 26)}${'a' + (i % 26)}x"
            trie.insert("pa$suffix", frequency = 10)
        }
        trie.insert("palavra", frequency = 245)

        val top = trie.findTopSuggestions("pa", maxCount = 3)
        assertEquals("palavra", top.firstOrNull())
    }

    @Test
    fun testTrieJoinedWordSplitting() {
        val trie = TrieDictionary()
        trie.insert("bom", 230)
        trie.insert("dia", 235)
        trie.insert("boa", 225)
        trie.insert("tarde", 220)

        val bomDia = trie.findFuzzySuggestions("bomdia", maxCount = 3)
        assertTrue("Expected 'bom dia' in $bomDia", bomDia.contains("bom dia"))

        val boaTarde = trie.findFuzzySuggestions("boatarde", maxCount = 3)
        assertTrue("Expected 'boa tarde' in $boaTarde", boaTarde.contains("boa tarde"))
    }

    @Test
    fun testUserAdaptationEvolutionAndPrivacyGuard() {
        val adapt = UserAdaptationManager(context = null)

        // 1. Word promotion
        adapt.recordCommittedWord("kubernetess", isExplicitlyChosen = true)
        assertTrue(adapt.getPromotedWords().containsKey("kubernetess"))

        // 2. Bigram & Trigram learning
        adapt.recordTransition("eu", "vou", "descansar")
        adapt.recordTransition("eu", "vou", "descansar")
        val next = adapt.getContextualNextWords("vou", "eu", maxCount = 3)
        assertEquals("descansar", next.firstOrNull())
        assertTrue(adapt.getContextTransitionBoost("descansar", "vou", "eu") > 0f)

        // 3. Rejection suppression threshold (>= 2 undos)
        adapt.recordRejectedCorrection("vc", "você")
        assertFalse(adapt.isAutocorrectSuppressed("vc", "você"))
        adapt.recordRejectedCorrection("vc", "você")
        assertTrue(adapt.isAutocorrectSuppressed("vc", "você"))

        // 4. AI Writing Style evolution
        adapt.recordObservedSentence("vc ta bem hj")
        adapt.recordObservedSentence("blz mano vou la")
        adapt.recordObservedSentence("tbm quero ver isso")
        adapt.recordAiOutcome(accepted = true, originalLen = 25, suggestedLen = 20)
        val directive = adapt.buildAiStyleDirective()
        assertNotNull(directive)
        assertTrue(directive!!.isNotBlank())

        // 5. Incognito / disabled guard must block all learning
        adapt.isEnabled = false
        adapt.recordCommittedWord("segredo", isExplicitlyChosen = true)
        adapt.recordTransition("senha", "privada", "secreta")
        assertFalse(adapt.getPromotedWords().containsKey("segredo"))
        assertTrue(adapt.getContextualNextWords("privada", "senha").isEmpty())
        assertNull(adapt.buildAiStyleDirective())
    }

    @Test
    fun testPredictionEngineSuppressesRejectedAutocorrect() {
        val engine = PredictionEngine()
        assertEquals("você", engine.getTopAutocorrect("voce"))

        engine.recordRejectedCorrection("voce", "você")
        engine.recordRejectedCorrection("voce", "você")

        assertNull(engine.getTopAutocorrect("voce"))
    }

    @Test
    fun testGhostTextManagerLifecycle() {
        val ghost = GhostTextManager()
        assertFalse(ghost.isEnabled)

        ghost.updateGhostText(null, "obrig", "obrigado")
        assertFalse(ghost.hasActiveGhost())

        ghost.isEnabled = true
        ghost.updateGhostText(null, "obrig", "obrigado")
        assertTrue(ghost.hasActiveGhost())
        assertEquals("ado", ghost.currentGhostText)
        assertEquals("obrigado", ghost.activeFullWord)

        // Plain space must strip cleanly and never hijack normal space insertion
        assertFalse(ghost.onSpaceClicked(null))
        assertFalse(ghost.hasActiveGhost())

        // Quick right-swipe confirms ghost suffix
        ghost.updateGhostText(null, "obrig", "obrigado")
        val accepted = ghost.acceptGhostText(null)
        assertNotNull(accepted)
        assertEquals("obrigado", accepted?.fullWord)
        assertEquals("ado", accepted?.suffix)
        assertFalse(ghost.hasActiveGhost())
    }

    @Test
    fun testParticipativeAiPromptIncludesStyleDirectiveWhenProvided() {
        val promptWithStyle = ParticipativeAiEngine.buildSystemPrompt(
            com.example.engine.AiIntentMode.GRAMMAR_CORRECTION,
            styleDirective = "Mantenha as respostas concisas."
        )
        assertTrue(promptWithStyle.contains("Mantenha as respostas concisas."))

        val biblePrompt = ParticipativeAiEngine.buildSystemPrompt(
            com.example.engine.AiIntentMode.BIBLE_VERSE_LOOKUP,
            styleDirective = "Mantenha as respostas concisas."
        )
        assertFalse(biblePrompt.contains("Mantenha as respostas concisas."))
    }

    @Test
    fun testSpacebarDoesNotTriggerAccidentalPeriodOnRightThumbZone() {
        val totalWidth = 1080f
        val density = 3.0f
        val marginX = 2.6f * density
        val marginY = 3.2f * density
        val rTop = 450f
        val rBottom = 600f
        val midY = 525f

        val modeW = totalWidth * 0.130f
        val commaW = totalWidth * 0.085f
        val enterW = totalWidth * 0.145f
        val periodW = totalWidth * 0.085f
        val spaceW = totalWidth - (modeW + commaW + enterW + periodW) // 55.5% -> 599.4px
        val extraGap = 1.8f * density

        val modeLeft = 0f
        val commaLeft = modeW
        val spaceLeft = commaLeft + commaW
        val periodLeft = spaceLeft + spaceW
        val enterLeft = periodLeft + periodW

        val row4Candidates = listOf(
            com.example.engine.SpatialHitboxResolver.HitboxCandidate(
                modeLeft, rTop, commaLeft, rBottom,
                modeLeft + marginX, rTop + marginY, commaLeft - marginX, rBottom - marginY
            ),
            com.example.engine.SpatialHitboxResolver.HitboxCandidate(
                commaLeft, rTop, spaceLeft, rBottom,
                commaLeft + marginX, rTop + marginY, spaceLeft - marginX, rBottom - marginY,
                charValue = ","
            ),
            com.example.engine.SpatialHitboxResolver.HitboxCandidate(
                spaceLeft, rTop, periodLeft + extraGap, rBottom,
                spaceLeft + marginX, rTop + marginY, periodLeft - marginX, rBottom - marginY,
                isSpace = true
            ),
            com.example.engine.SpatialHitboxResolver.HitboxCandidate(
                periodLeft + extraGap, rTop, enterLeft, rBottom,
                periodLeft + marginX + extraGap, rTop + marginY, enterLeft - marginX, rBottom - marginY,
                charValue = "."
            ),
            com.example.engine.SpatialHitboxResolver.HitboxCandidate(
                enterLeft, rTop, totalWidth, rBottom,
                enterLeft + marginX, rTop + marginY, totalWidth - marginX, rBottom - marginY
            )
        )

        // 1. Every point across the right third of the Spacebar (under N and M) MUST resolve to Space (idx 2)
        for (tapX in listOf(680f, 720f, 760f, 800f, 822f)) {
            val resolvedIdle = com.example.engine.SpatialHitboxResolver.resolveCandidateIndex(
                x = tapX, y = midY, candidates = row4Candidates, protectSpaceFromPunctuation = false
            )
            assertEquals("Expected Space at x=$tapX (idle)", 2, resolvedIdle)
        }

        // 2. Seam and left rim between Space and '.' while composing a word MUST resolve to Space (idx 2)
        for (tapX in listOf(826f, 836f, 848f)) {
            val resolvedMidWord = com.example.engine.SpatialHitboxResolver.resolveCandidateIndex(
                x = tapX, y = midY, candidates = row4Candidates, protectSpaceFromPunctuation = true
            )
            assertEquals("Expected Space protection at x=$tapX (mid-word)", 2, resolvedMidWord)
        }

        // 3. Deliberate tap on the body/center of '.' (around x=880f) STILL resolves to '.' (idx 3)
        val deliberatePeriod = com.example.engine.SpatialHitboxResolver.resolveCandidateIndex(
            x = 882f, y = midY, candidates = row4Candidates, protectSpaceFromPunctuation = true
        )
        assertEquals(3, deliberatePeriod)

        // 4. Standard equal-width letter keys keep exact Voronoi + lexical bitmask biasing
        val letterPair = listOf(
            com.example.engine.SpatialHitboxResolver.HitboxCandidate(0f, 0f, 100f, 100f, 0f, 0f, 100f, 100f, charValue = "a"),
            com.example.engine.SpatialHitboxResolver.HitboxCandidate(100f, 0f, 200f, 100f, 100f, 0f, 200f, 100f, charValue = "b")
        )
        assertEquals(1, com.example.engine.SpatialHitboxResolver.resolveCandidateIndex(104f, 50f, letterPair, validNextCharsMask = 0, isAdaptiveEnabled = true))
        assertEquals(0, com.example.engine.SpatialHitboxResolver.resolveCandidateIndex(104f, 50f, letterPair, validNextCharsMask = 1, isAdaptiveEnabled = true))
    }

    @Test
    fun testEnterKeyActionResolverAutoSendAndNewline() {
        val textSingle = android.view.inputmethod.EditorInfo.TYPE_CLASS_TEXT
        val textMulti = android.view.inputmethod.EditorInfo.TYPE_CLASS_TEXT or
            android.view.inputmethod.EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE

        // 1. Auto mode: single-line Search -> tap executes Search, hold inserts newline
        val singleSearch = com.example.engine.EnterKeyActionResolver.resolve(
            inputType = textSingle,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH,
            actionId = 0,
            mode = com.example.engine.EnterBehaviorMode.AUTO
        )
        assertFalse(singleSearch.tapIsNewline)
        assertTrue(singleSearch.longPressIsNewline)

        // 2. Auto mode: multiline notes / email body (IME_ACTION_NONE) -> tap inserts newline
        val multiNotes = com.example.engine.EnterKeyActionResolver.resolve(
            inputType = textMulti,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NONE,
            actionId = 0,
            mode = com.example.engine.EnterBehaviorMode.AUTO
        )
        assertTrue(multiNotes.tapIsNewline)
        assertFalse(multiNotes.longPressIsNewline)

        // 3. Auto mode: multiline chat with IME_ACTION_SEND -> tap sends, hold inserts newline
        val multiChatSend = com.example.engine.EnterKeyActionResolver.resolve(
            inputType = textMulti,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND,
            actionId = 0,
            mode = com.example.engine.EnterBehaviorMode.AUTO
        )
        assertFalse(multiChatSend.tapIsNewline)
        assertTrue(multiChatSend.longPressIsNewline)

        // 4. Auto mode: chat with IME_FLAG_NO_ENTER_ACTION + IME_ACTION_SEND -> tap inserts newline, hold sends
        val noEnterWithSend = com.example.engine.EnterKeyActionResolver.resolve(
            inputType = textMulti,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND or
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            actionId = 0,
            mode = com.example.engine.EnterBehaviorMode.AUTO
        )
        assertTrue(noEnterWithSend.tapIsNewline)
        assertFalse(noEnterWithSend.longPressIsNewline)

        // 5. SEND_FIRST mode: multiline notes without explicit action still prefers action on tap
        val sendFirstNotes = com.example.engine.EnterKeyActionResolver.resolve(
            inputType = textMulti,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NONE,
            actionId = 0,
            mode = com.example.engine.EnterBehaviorMode.SEND_FIRST
        )
        assertFalse(sendFirstNotes.tapIsNewline)
        assertTrue(sendFirstNotes.longPressIsNewline)

        // 6. NEWLINE_FIRST mode: even with IME_ACTION_SEND, tap inserts newline and hold sends
        val newlineFirstChat = com.example.engine.EnterKeyActionResolver.resolve(
            inputType = textMulti,
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND,
            actionId = 0,
            mode = com.example.engine.EnterBehaviorMode.NEWLINE_FIRST
        )
        assertTrue(newlineFirstChat.tapIsNewline)
        assertFalse(newlineFirstChat.longPressIsNewline)

        // 7. Legacy pref migration
        assertEquals(
            com.example.engine.EnterBehaviorMode.AUTO,
            com.example.engine.EnterBehaviorMode.fromPref(null, legacyEnterNewline = false)
        )
        assertEquals(
            com.example.engine.EnterBehaviorMode.NEWLINE_FIRST,
            com.example.engine.EnterBehaviorMode.fromPref(null, legacyEnterNewline = true)
        )
    }
}
