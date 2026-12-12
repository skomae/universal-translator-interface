package com.voicepad.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Retention on the store: the WAV goes, the note and its words stay. */
class NoteStoreAudioRetentionTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = 1_700_000_000_000L
    private fun hours(n: Long) = n * AudioRetention.HOUR_MS

    private fun store() = NoteStore(tmp.root)

    private fun audio(s: NoteStore, name: String): File =
        File(s.recordingsDir, name).apply { writeText("wav") }

    private fun storeWithNote(
        id: String = "note",
        createdAt: Long,
        audioFileName: String = "note.wav",
        text: String = "the conversation",
        pinned: Boolean = false,
        starred: Boolean = false,
        status: TranscriptionStatus = TranscriptionStatus.DONE,
    ): NoteStore {
        val s = store()
        s.add(
            Note(
                id = id,
                createdAt = createdAt,
                audioFileName = audioFileName,
                pinned = pinned,
                starred = starred,
                status = status,
                revisions = listOf(Revision(text = text, source = RevisionSource.TRANSCRIPTION)),
            )
        )
        return s
    }

    @Test
    fun `old audio goes, and the note keeps every word`() {
        val s = storeWithNote(createdAt = now - hours(30))
        val wav = audio(s, "note.wav")

        assertEquals(1, s.deleteAgedAudio(AudioRetention.Age.HOURS_24, now))

        assertFalse(wav.exists())
        val note = s.note("note")!!
        assertNull(note.audioFileName)
        assertEquals("the conversation", note.currentText)
        // The deletion is saved, so a restart sees the freed note, not the file again.
        assertEquals("the conversation", store().note("note")!!.currentText)
        assertNull(store().note("note")!!.audioFileName)
    }

    @Test
    fun `off deletes nothing`() {
        val s = storeWithNote(createdAt = now - hours(24 * 400))
        val wav = audio(s, "note.wav")

        assertEquals(0, s.deleteAgedAudio(AudioRetention.Age.OFF, now))

        assertTrue(wav.exists())
        assertEquals("note.wav", s.note("note")!!.audioFileName)
    }

    @Test
    fun `immediately takes the recording of a session just saved`() {
        val s = storeWithNote(createdAt = now)
        val wav = audio(s, "note.wav")

        assertEquals(1, s.deleteAgedAudio(AudioRetention.Age.NOW, now))

        assertFalse(wav.exists())
        assertTrue(s.note("note") != null)
    }

    @Test
    fun `only the notes past the age lose their recording`() {
        val s = store()
        s.add(Note(id = "old", createdAt = now - hours(30), audioFileName = "old.wav",
            revisions = listOf(Revision(text = "old words", source = RevisionSource.TRANSCRIPTION))))
        s.add(Note(id = "fresh", createdAt = now - hours(2), audioFileName = "fresh.wav",
            revisions = listOf(Revision(text = "fresh words", source = RevisionSource.TRANSCRIPTION))))
        val oldWav = audio(s, "old.wav")
        val freshWav = audio(s, "fresh.wav")

        assertEquals(1, s.deleteAgedAudio(AudioRetention.Age.HOURS_24, now))

        assertFalse(oldWav.exists())
        assertTrue(freshWav.exists())
        assertEquals(2, s.notes.value.size)
    }

    @Test
    fun `a starred conversation keeps its recording`() {
        val s = storeWithNote(createdAt = now - hours(24 * 400), starred = true)
        val wav = audio(s, "note.wav")

        assertEquals(0, s.deleteAgedAudio(AudioRetention.Age.NOW, now))

        assertTrue(wav.exists())
    }
}
