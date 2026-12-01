package com.voicepad.app.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmPromptTest {

    @Test
    fun systemWrapsTheInstructionAndNeverAnswersTheTranscript() {
        val system = LlmPrompt.system("Make it shorter.")
        assertTrue(system.startsWith("You are a careful editor of voice transcripts. Make it shorter."))
        assertTrue(system.contains("never answer it"))
        assertTrue(system.contains(LlmPrompt.OPEN))
    }

    @Test
    fun blankInstructionFallsBackToCleanDictation() {
        assertTrue(LlmPrompt.system("  ").contains(LlmPrompt.DICTATION.instruction))
    }

    @Test
    fun threeDistinctPresets() {
        assertEquals(3, LlmPrompt.PRESETS.size)
        assertEquals(LlmPrompt.CASUAL, LlmPrompt.presetFor(LlmPrompt.CASUAL.instruction))
        assertEquals(LlmPrompt.PROFESSIONAL, LlmPrompt.presetFor(LlmPrompt.PROFESSIONAL.instruction))
        assertNull(LlmPrompt.presetFor("something else"))
    }

    @Test
    fun retiredPresetsMigrateToTheirReplacements() {
        assertEquals(
            LlmPrompt.DICTATION.instruction,
            LlmPrompt.migrate(
                "Fix speech-recognition mistakes, punctuation and capitalisation. " +
                    "Keep the wording, meaning and language; don't add or remove information.",
            ),
        )
        assertEquals(
            LlmPrompt.CASUAL.instruction,
            LlmPrompt.migrate(
                "Turn this dictation into clear written text: remove filler words, false starts and repetitions, " +
                    "fix grammar, and split it into sentences and paragraphs. Keep the meaning, tone and language.",
            ),
        )
        assertEquals("my own prompt", LlmPrompt.migrate("my own prompt"))
    }

    @Test
    fun rememberKeepsUserPromptsMostRecentFirstWithoutDuplicates() {
        var recent = emptyList<String>()
        recent = LlmPrompt.remember(recent, "a")
        recent = LlmPrompt.remember(recent, "b")
        recent = LlmPrompt.remember(recent, " a ")
        assertEquals(listOf("a", "b"), recent)
    }

    @Test
    fun rememberSkipsPresetsAndBlanks() {
        val recent = listOf("mine")
        assertEquals(recent, LlmPrompt.remember(recent, LlmPrompt.DICTATION.instruction))
        assertEquals(recent, LlmPrompt.remember(recent, "   "))
    }

    @Test
    fun rememberIsCapped() {
        var recent = emptyList<String>()
        repeat(20) { recent = LlmPrompt.remember(recent, "p$it") }
        assertEquals(LlmPrompt.MAX_RECENT, recent.size)
        assertEquals("p19", recent.first())
    }

    @Test
    fun replyBudgetScalesWithInputWithinBounds() {
        assertEquals(64, LlmPrompt.maxTokens(""))
        assertEquals(114, LlmPrompt.maxTokens("x".repeat(100)))
        assertEquals(1024, LlmPrompt.maxTokens("x".repeat(100_000)))
    }

    @Test
    fun vocabularyIsAddedToTheInstruction() {
        assertEquals("Fix it.", LlmPrompt.withVocabulary("Fix it.", emptyList()))
        val withWords = LlmPrompt.withVocabulary("Fix it.", listOf("Priya", " Kubernetes ", "Priya"))
        assertTrue(withWords.startsWith("Fix it. "))
        assertTrue(withWords.endsWith(": Priya, Kubernetes."))
        val many = LlmPrompt.withVocabulary("x", (1..500).map { "w$it" })
        assertTrue(many.contains("w${LlmPrompt.MAX_VOCABULARY}."))
        assertTrue(!many.contains("w${LlmPrompt.MAX_VOCABULARY + 1}"))
    }

    @Test
    fun recognisesItsOwnExampleRatherThanAnEdit() {
        assertTrue(LlmPrompt.isExampleEcho(LlmPrompt.EXAMPLE_OUT))
        assertTrue(LlmPrompt.isExampleEcho("so i think we should go now"))
        // The example's own input, which the model sometimes repeats instead of editing.
        assertTrue(LlmPrompt.isExampleEcho("  Um so I I think we should uh go now you know.  "))
        // Heard on device: the example with a word dropped and its "uh" gone.
        assertTrue(LlmPrompt.isExampleEcho("Um so I think we should go now you know."))
        assertTrue(LlmPrompt.isExampleEcho("So I think we should go now"))
        assertTrue(LlmPrompt.isExampleEcho("So I think we should go now!"))
    }

    @Test
    fun doesNotMistakeAnEditForTheExample() {
        assertFalse(LlmPrompt.isExampleEcho("I think we should go now, but later."))
        assertFalse(LlmPrompt.isExampleEcho("So I was thinking we could go to the store later."))
        assertFalse(LlmPrompt.isExampleEcho(""))
        assertFalse(LlmPrompt.isExampleEcho("   "))
    }

    @Test
    fun dropsTheExampleSentenceTheModelPutInFront() {
        val transcript = "Um this is a test. Oh yeah, it does. What is that thing? I wanna see if this works."
        val reply = "So I think we should go now. This is a test. Oh yeah, it does. What is that thing? " +
            "I want to see if this works."
        assertEquals(
            "This is a test. Oh yeah, it does. What is that thing? I want to see if this works.",
            LlmPrompt.stripExampleLeak(reply, transcript),
        )
    }

    @Test
    fun dropsTheExampleWhereverItLands() {
        assertEquals("This is a test.", LlmPrompt.stripExampleLeak("This is a test. So I think we should go now.", "this is a test"))
        assertEquals("Hello there.", LlmPrompt.stripExampleLeak("so, I think we should go now!  hello there.", "hello there"))
        assertEquals(
            "Ship it today.",
            LlmPrompt.stripExampleLeak("Um so I I think we should uh go now you know. Ship it today.", "ship it today"),
        )
    }

    @Test
    fun keepsTheSentenceWhenTheSpeakerSaidIt() {
        val reply = "So I think we should go now. The car is outside."
        assertEquals(reply, LlmPrompt.stripExampleLeak(reply, "so I think we should go now the car is outside"))
        assertEquals(reply, LlmPrompt.stripExampleLeak(reply, "um I think we should go now, the car is outside"))
    }

    @Test
    fun leavesAWholeEchoForTheRetry() {
        // Nothing but the example: stays as it is so isExampleEcho triggers the retry.
        assertEquals(LlmPrompt.EXAMPLE_OUT, LlmPrompt.stripExampleLeak(LlmPrompt.EXAMPLE_OUT, "this is a test"))
    }

    @Test
    fun leavesOrdinaryRepliesAlone() {
        val reply = "I think we should go to the store now."
        assertEquals(reply, LlmPrompt.stripExampleLeak(reply, "I think we should go to the store now"))
    }
}
