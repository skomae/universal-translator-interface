package com.voicepad.app.data

/**
 * Which recordings are deleted once their conversation has its text.
 *
 * The transcript is the conversation; the WAV is the part that fills the phone.
 * An hour of 16 kHz mono PCM is about 115 MB, so a phone used for long
 * conversations runs out of storage long before the notes themselves matter:
 * the Retroid held 13.7 GB of them across the two installs. Retention therefore
 * removes only the audio, and every note, its text and its translations stay
 * for good.
 *
 * Pure Kotlin, with no Android type in sight, so the rules can be unit-tested.
 */
object AudioRetention {
    const val HOUR_MS = 60L * 60L * 1000L
    const val DAY_MS = 24 * HOUR_MS

    /** How long a finished conversation keeps its recording. */
    enum class Age(val ms: Long?) {
        /** Keep every recording. The default, so an upgrade deletes nothing unasked. */
        OFF(null),
        /** As soon as the session ends and its text is saved. */
        NOW(0L),
        HOURS_1(HOUR_MS),
        HOURS_3(3 * HOUR_MS),
        HOURS_24(DAY_MS),
        DAYS_7(7 * DAY_MS),
        DAYS_30(30 * DAY_MS),
    }

    /**
     * The notes whose audio [age] lets go of, at [now].
     *
     * Only a finished note that has words and still has audio is a candidate.
     * A recording, or one still waiting for (or failing) its model, keeps its
     * audio because the text it would be replaced by isn't there yet; a blank
     * one keeps it because "no speech" is only believable while the sound it
     * came from is still there; and a pinned or starred one keeps it because
     * the user asked to keep that conversation — pinning is the owner's mark,
     * starring the promise to keep it whole. [busyIds] covers a note some part
     * of the app is writing right now, whatever its saved status says.
     */
    fun select(notes: List<Note>, age: Age, now: Long, busyIds: Set<String> = emptySet()): List<Note> {
        val ageMs = age.ms ?: return emptyList()
        val cutoff = now - ageMs
        return notes.filter { note ->
            note.id !in busyIds &&
                note.status == TranscriptionStatus.DONE &&
                note.audioFileName != null &&
                note.currentText.isNotBlank() &&
                !note.pinned &&
                !note.starred &&
                (ageMs == 0L || note.createdAt < cutoff)
        }
    }
}
