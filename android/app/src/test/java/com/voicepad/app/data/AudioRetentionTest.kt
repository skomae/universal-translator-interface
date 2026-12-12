package com.voicepad.app.data

import com.voicepad.app.data.AudioRetention.Age
import com.voicepad.app.data.AudioRetention.DAY_MS
import com.voicepad.app.data.AudioRetention.HOUR_MS
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which recordings retention may delete: only the ones whose conversation already has its text. */
class AudioRetentionTest {
    private val now = 100 * DAY_MS

    private fun note(
        id: String,
        ageDays: Double = 40.0,
        pinned: Boolean = false,
        starred: Boolean = false,
        status: TranscriptionStatus = TranscriptionStatus.DONE,
        text: String? = "something said",
        audio: String? = "$id.wav",
    ) = Note(
        id = id,
        createdAt = now - (ageDays * DAY_MS).toLong(),
        pinned = pinned,
        starred = starred,
        status = status,
        audioFileName = audio,
        revisions = listOfNotNull(text?.let { Revision(text = it, source = RevisionSource.TRANSCRIPTION) }),
    )

    private fun ids(age: Age, notes: List<Note>, busy: Set<String> = emptySet()) =
        AudioRetention.select(notes, age, now, busy).map { it.id }.toSet()

    @Test
    fun `off lets go of nothing, however old`() {
        assertEquals(emptySet<String>(), ids(Age.OFF, listOf(note("ancient", 4000.0))))
    }

    @Test
    fun `immediately takes every finished conversation, however recent`() {
        val notes = listOf(note("justSaved", 0.0), note("anHourOld", 1.0 / 24))

        assertEquals(setOf("justSaved", "anHourOld"), ids(Age.NOW, notes))
    }

    @Test
    fun `an age only takes notes older than it`() {
        val notes = listOf(
            note("halfHour", 0.5 / 24),
            note("twoHours", 2.0 / 24),
            note("fourHours", 4.0 / 24),
            note("twelveHours", 0.5),
            note("twoDays", 2.0),
            note("eightDays", 8.0),
            note("fortyDays", 40.0),
        )

        assertEquals(setOf("twoHours", "fourHours", "twelveHours", "twoDays", "eightDays", "fortyDays"), ids(Age.HOURS_1, notes))
        assertEquals(setOf("twoDays", "eightDays", "fortyDays"), ids(Age.HOURS_24, notes))
        assertEquals(setOf("eightDays", "fortyDays"), ids(Age.DAYS_7, notes))
        assertEquals(setOf("fortyDays"), ids(Age.DAYS_30, notes))
    }

    @Test
    fun `a recording or a note still transcribing keeps its audio`() {
        val notes = listOf(
            note("recording", status = TranscriptionStatus.RECORDING),
            note("transcribing", status = TranscriptionStatus.IN_PROGRESS),
            // Waiting for, or retrying, a model: the text it would be replaced by isn't there yet.
            note("waiting", status = TranscriptionStatus.PENDING),
            note("failed", status = TranscriptionStatus.FAILED),
            note("done"),
        )

        assertEquals(setOf("done"), ids(Age.NOW, notes))
    }

    @Test
    fun `a note with nothing said keeps its audio`() {
        val notes = listOf(
            // Nobody has transcribed it: a blank note is only believable while its sound is there.
            note("noRevisions", text = null),
            note("blankText", text = ""),
            note("spacesOnly", text = "   "),
            note("spoken"),
        )

        assertEquals(setOf("spoken"), ids(Age.NOW, notes))
    }

    @Test
    fun `a pinned or starred conversation keeps its recording`() {
        val notes = listOf(note("pinned", pinned = true), note("starred", starred = true), note("plain"))

        assertEquals(setOf("plain"), ids(Age.NOW, notes))
    }

    @Test
    fun `a note with no audio file is not a candidate`() {
        assertEquals(emptySet<String>(), ids(Age.NOW, listOf(note("noAudio", audio = null))))
    }

    @Test
    fun `a note the app is busy with is skipped whatever its saved status says`() {
        val notes = listOf(note("busy"), note("idle"))

        assertEquals(setOf("idle"), ids(Age.DAYS_7, notes, busy = setOf("busy")))
    }

    @Test
    fun `selecting never changes a note, and never returns one that would lose its text`() {
        val selected = AudioRetention.select(listOf(note("old")), Age.NOW, now)

        assertEquals("something said", selected.single().currentText)
    }
}
