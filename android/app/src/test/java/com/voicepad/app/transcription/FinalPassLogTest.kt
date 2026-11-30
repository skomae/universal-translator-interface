package com.voicepad.app.transcription

import com.voicepad.app.data.Note
import com.voicepad.app.data.Revision
import com.voicepad.app.data.RevisionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FinalPassLogTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun log() = FinalPassLog(tmp.newFile("log.jsonl").also { it.delete() })

    @Test
    fun verdictSidesWithTheCloserText() {
        val live = "send the report to Jon by Friday"
        val final = "send the report to John by Friday"
        assertEquals("final", FinalPassLog.verdict(live, final, "Send the report to John by Friday.")!!.closer)
        assertEquals("live", FinalPassLog.verdict(live, final, "send the report to Jon by Friday!")!!.closer)
        // Both equally wrong.
        assertEquals("tie", FinalPassLog.verdict(live, final, "send the memo to Jo by Friday")!!.closer)
        // The models agreed: nothing to learn.
        assertNull(FinalPassLog.verdict("Hello there.", "hello there", "Hello there, Sam."))
    }

    @Test
    fun verdictWorksOnChinese() {
        // Without splitting characters each sentence would be one "word".
        val verdict = FinalPassLog.verdict("我们明天去北京", "我们明天去背景", "我们明天去北京吧")!!
        assertEquals("live", verdict.closer)
        assertTrue(verdict.liveScore > 0.8)
    }

    @Test
    fun countsOutcomesAndCorrections() {
        val log = log()
        log.pass("a", FinalPassLog.POLISHED, null, 10.0, 6, "one two three four five six", "Parakeet v3",
            final = "one two three four five sixes", elapsedMs = 4000)
        log.pass("b", FinalPassLog.KEPT, "too slow", 20.0, 40, "x", "Parakeet v3", final = "y", elapsedMs = 14000)
        log.pass("c", FinalPassLog.SKIPPED, "too short", 1.0, 1, "hi", "Parakeet v3")

        // The user fixes note a back towards the live text, through two edits; the latest one counts.
        val noteA = Note(
            audioFileName = null,
            revisions = listOf(
                Revision(text = "one two three four five six", source = RevisionSource.TRANSCRIPTION),
                Revision(text = "one two three four five sixes", source = RevisionSource.RETRANSCRIPTION,
                    engine = Qwen3AsrEngine.DISPLAY_NAME),
                Revision(text = "one two three four five sixes!", source = RevisionSource.EDIT),
            ),
        )
        log.userCorrected(noteA)
        log.userCorrected(noteA.copy(revisions = noteA.revisions +
            Revision(text = "one two three four five six", source = RevisionSource.EDIT)))

        val stats = log.stats.value
        assertEquals(3, stats.passes)
        assertEquals(1, stats.polished)
        assertEquals(1, stats.kept)
        assertEquals(1, stats.skipped)
        assertEquals(mapOf("too slow" to 1), stats.keptReasons)
        // Timeouts are left out of the speed: 4 s for 10 s of audio.
        assertEquals(0.4, stats.speed!!, 1e-9)
        assertEquals(1, stats.liveCloser)
        assertEquals(0, stats.finalCloser)
        // Survives a restart.
        assertEquals(stats, FinalPassStats.of(log.read()))
    }

    @Test
    fun usesTheLoggedFinalTextWhenTheLiveTextWasKept() {
        val log = log()
        log.pass("n", FinalPassLog.KEPT, "the final pass has under half the live words", 8.0, 10,
            "please call Anna at noon tomorrow okay", "Parakeet v3", final = "please call Ana", elapsedMs = 3000)
        val note = Note(
            audioFileName = null,
            revisions = listOf(
                Revision(text = "please call Anna at noon tomorrow okay", source = RevisionSource.TRANSCRIPTION),
                Revision(text = "please call Anna at noon tomorrow, okay?", source = RevisionSource.EDIT),
            ),
        ).let { it.copy(id = "n") }
        log.userCorrected(note)
        assertEquals(1, log.stats.value.liveCloser)
    }
}
