package com.voicepad.app.transcription

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build

/**
 * How much speech-model horsepower this device has. FULL runs the large models
 * (Whisper turbo/small, Parakeet); LITE runs SenseVoice and the small English
 * Whispers only.
 */
enum class CapabilityTier { FULL, LITE }

/**
 * Detects [CapabilityTier] from the device's hardware, and from how fast the
 * running model actually transcribes (real-time factor).
 *
 * The static gate (RAM, cores, ABI) picks the first tier, which is persisted.
 * A slow model — a rolling RTF above [RTF_THRESHOLD] over [RTF_WINDOW]
 * completed turns — can force it down to [CapabilityTier.LITE]. The user can
 * override either way in Settings.
 */
object CapabilityDetector {
    /** Below this much RAM (bytes) a device is treated as weak. ~2.5 GB. */
    const val RAM_THRESHOLD_BYTES = 2_500_000_000L
    /** Fewer than this many cores is weak. */
    const val MIN_CORES = 4
    /** RTF above this (transcription takes more than 1.5x real time) is too slow. */
    const val RTF_THRESHOLD = 1.5
    /** Completed turns whose rolling RTF is averaged before downgrading. */
    const val RTF_WINDOW = 3

    private const val PREFS = "capabilityTier"
    private const val KEY = "tier"

    private val recentRtfs = ArrayDeque<Double>()
    private var lastEngine: EngineChoice? = null

    /**
     * Pure static gate: weak RAM, few cores, or a 32-bit ABI → LITE.
     * [totalRamBytes] <= 0 is unknown and does not force LITE on its own.
     */
    fun detect(totalRamBytes: Long, cores: Int, abis: List<String>): CapabilityTier {
        if (totalRamBytes > 0 && totalRamBytes < RAM_THRESHOLD_BYTES) return CapabilityTier.LITE
        if (cores < MIN_CORES) return CapabilityTier.LITE
        if (abis.none { it == "arm64-v8a" || it == "x86_64" }) return CapabilityTier.LITE
        return CapabilityTier.FULL
    }

    /** Pure RTF decision: the last [RTF_WINDOW] turns were all too slow. */
    fun shouldLockLite(recent: List<Double>): Boolean =
        recent.size >= RTF_WINDOW && recent.takeLast(RTF_WINDOW).average() > RTF_THRESHOLD

    /** Static detection from the running device. */
    fun staticDetect(context: Context): CapabilityTier {
        val am = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        return detect(info.totalMem, Runtime.getRuntime().availableProcessors(), Build.SUPPORTED_ABIS.toList())
    }

    /** The tier now: the persisted value, or the static detection (persisted) on first run. */
    fun current(context: Context): CapabilityTier {
        prefs(context).getString(KEY, null)?.let { stored ->
            runCatching { CapabilityTier.valueOf(stored) }.getOrNull()?.let { return it }
        }
        val detected = staticDetect(context)
        set(context, detected)
        return detected
    }

    fun set(context: Context, tier: CapabilityTier) =
        prefs(context).edit().putString(KEY, tier.name).apply()

    /**
     * Records one completed turn's RTF for [engine]; returns true when the
     * rolling RTF now says this device should drop to [CapabilityTier.LITE].
     * Switching models clears the window, so one model's slowness never
     * downgrades another.
     */
    @Synchronized fun recordRtf(engine: EngineChoice, rtf: Double): Boolean {
        if (engine != lastEngine) {
            recentRtfs.clear()
            lastEngine = engine
        }
        recentRtfs.addLast(rtf)
        while (recentRtfs.size > RTF_WINDOW) recentRtfs.removeFirst()
        return shouldLockLite(recentRtfs.toList())
    }

    /** Forgets the RTF window (a user re-enabling FULL gets a fresh start). */
    @Synchronized fun resetRtf() {
        recentRtfs.clear()
        lastEngine = null
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
