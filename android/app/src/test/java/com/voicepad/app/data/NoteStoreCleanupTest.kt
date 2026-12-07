package com.voicepad.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Retention: old notes go, starred and in-flight ones stay, and off deletes nothing. */
class NoteStoreCleanupTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = 1_700_000_000_000L
    private fun days(n: Long) = n * NoteStore.MILLIS_PER_DAY

    private fun store() = NoteStore(tmp.root)

    private fun audio(s: NoteStore, name: String): File =
        File(s.recordingsDir, name).apply { writeText("wav") }

    @Test
    fun `off keeps everything, however old`() {
        val s = store()
        s.add(Note(id = "old", createdAt = now - days(400)))

        assertEquals(0, s.cleanupExpired(null, now))
        assertEquals(0, s.cleanupExpired(0, now))
        assertTrue(s.note("old") != null)
    }

    @Test
    fun `notes older than the retention go, audio included`() {
        val s = store()
        val wav = audio(s, "old.wav")
        s.add(Note(id = "old", createdAt = now - days(8), audioFileName = "old.wav"))
        s.add(Note(id = "fresh", createdAt = now - days(6)))

        assertEquals(1, s.cleanupExpired(7, now))

        assertNull(s.note("old"))
        assertFalse(wav.exists())
        assertTrue(s.note("fresh") != null)
    }

    @Test
    fun `starred notes are never removed`() {
        val s = store()
        s.add(Note(id = "kept", createdAt = now - days(400), starred = true))
        s.add(Note(id = "gone", createdAt = now - days(400)))

        assertEquals(1, s.cleanupExpired(1, now))

        assertTrue(s.note("kept") != null)
        assertNull(s.note("gone"))
    }

    @Test
    fun `a note still recording or transcribing is left alone`() {
        val s = store()
        s.add(Note(id = "rec", createdAt = now - days(30), status = TranscriptionStatus.RECORDING))
        s.add(Note(id = "busy", createdAt = now - days(30), status = TranscriptionStatus.IN_PROGRESS))
        s.add(Note(id = "done", createdAt = now - days(30), status = TranscriptionStatus.DONE))

        assertEquals(1, s.cleanupExpired(1, now))

        assertTrue(s.note("rec") != null)
        assertTrue(s.note("busy") != null)
        assertNull(s.note("done"))
    }

    @Test
    fun `pinned notes are not a promise to keep`() {
        val s = store()
        s.add(Note(id = "pinned", createdAt = now - days(30), pinned = true))

        assertEquals(1, s.cleanupExpired(7, now))

        assertNull(s.note("pinned"))
    }

    @Test
    fun `starring survives a restart and can be undone`() {
        val s = store()
        s.add(Note(id = "a", createdAt = now - days(30)))
        s.setStarred("a", true)

        assertTrue(store().note("a")!!.starred)
        assertTrue(store().note("a")!!.starredAt != null)

        store().setStarred("a", false)
        assertFalse(store().note("a")!!.starred)
        assertNull(store().note("a")!!.starredAt)
    }
}
