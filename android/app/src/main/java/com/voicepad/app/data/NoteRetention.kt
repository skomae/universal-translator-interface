package com.voicepad.app.data

import android.content.Context
import androidx.core.content.edit

/**
 * How long a conversation keeps its recording, before [AudioRetention] lets the
 * sweep delete the WAV. The note itself is never removed.
 *
 * Kept in the same `settings` preferences as the rest of the app's device-level
 * settings (the model folder, the chosen engine), not in the conversation's own,
 * so the sweep can run at startup before any conversation exists. The default is
 * [AudioRetention.Age.OFF]: an upgrade never deletes anything until the user
 * chooses an age.
 */
object NoteRetention {
    private const val PREFS = "settings"
    private const val KEY_AGE = "audioRetentionAge"

    /**
     * Where the first version of this setting lived, when the same choices were
     * about deleting whole conversations. Read only, so a chosen limit isn't
     * silently dropped by the upgrade: the nearest age on offer carries over,
     * and it now takes only the recording.
     */
    private const val KEY_LEGACY_PRESET = "retentionPreset"

    fun load(context: Context): AudioRetention.Age {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_AGE, null)
            ?.let { runCatching { AudioRetention.Age.valueOf(it) }.getOrNull() }
            ?.let { return it }
        return when (prefs.getString(KEY_LEGACY_PRESET, null)) {
            "DAY" -> AudioRetention.Age.HOURS_24
            "WEEK" -> AudioRetention.Age.DAYS_7
            // 1 month, 1 year and custom days have no counterpart now that the
            // longest age on offer is 30 days; that is the closest, and only the
            // recording goes either way.
            "MONTH", "YEAR", "CUSTOM" -> AudioRetention.Age.DAYS_30
            else -> AudioRetention.Age.OFF
        }
    }

    fun save(context: Context, age: AudioRetention.Age) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_AGE, age.name)
            remove(KEY_LEGACY_PRESET)
        }
    }
}
