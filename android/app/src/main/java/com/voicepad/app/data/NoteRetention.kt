package com.voicepad.app.data

import android.content.Context
import androidx.core.content.edit

/**
 * How long conversations are kept before [NoteStore.cleanupExpired] removes the
 * unstarred ones.
 *
 * Kept in the same `settings` preferences as the rest of the app's device-level
 * settings (the model folder, the chosen engine), not in the conversation's own,
 * so cleanup can run at startup before any conversation exists. The default is
 * [Preset.OFF]: an upgrade never deletes anything until the user chooses a
 * retention time.
 */
object NoteRetention {
    /** The offers in the settings sheet; [CUSTOM] uses [Config.customDays]. */
    enum class Preset(val days: Long?) {
        OFF(null),
        DAY(1),
        WEEK(7),
        MONTH(30),
        YEAR(365),
        CUSTOM(null),
    }

    data class Config(val preset: Preset = Preset.OFF, val customDays: Long = 90) {
        /** What to pass to [NoteStore.cleanupExpired]; null means keep everything. */
        val days: Long? get() = if (preset == Preset.CUSTOM) effectiveCustomDays else preset.days

        val effectiveCustomDays: Long get() = customDays.coerceIn(MIN_CUSTOM_DAYS, MAX_CUSTOM_DAYS)
    }

    const val MIN_CUSTOM_DAYS = 1L
    /** A hundred years: anything longer is the same as off. */
    const val MAX_CUSTOM_DAYS = 36_500L
    const val DEFAULT_CUSTOM_DAYS = 90L

    private const val PREFS = "settings"
    private const val KEY_PRESET = "retentionPreset"
    private const val KEY_CUSTOM_DAYS = "retentionCustomDays"

    fun load(context: Context): Config {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val preset = prefs.getString(KEY_PRESET, null)
            ?.let { runCatching { Preset.valueOf(it) }.getOrNull() }
            ?: Preset.OFF
        return Config(preset, prefs.getLong(KEY_CUSTOM_DAYS, DEFAULT_CUSTOM_DAYS))
    }

    fun save(context: Context, config: Config) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_PRESET, config.preset.name)
            putLong(KEY_CUSTOM_DAYS, config.customDays.coerceIn(MIN_CUSTOM_DAYS, MAX_CUSTOM_DAYS))
        }
    }
}
