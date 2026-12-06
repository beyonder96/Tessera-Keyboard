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
}
