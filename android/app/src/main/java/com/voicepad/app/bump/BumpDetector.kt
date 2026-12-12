package com.voicepad.app.bump

import kotlin.math.abs

/**
 * Feels the bump: a jolt on the accelerometer, distinct from walking, talking
 * or setting the phone down.
 *
 * The signal is the accelerometer's magnitude (gravity included, so a phone at
 * rest sits near 9.8 m/s²) minus a slow baseline of itself. A knock sends the
 * magnitude well past 20 m/s² for a few milliseconds, and the baseline — which
 * moves at ~2 % a sample — barely notices, so what's left is the jolt alone.
 *
 * One bump is one event: after reporting, the detector stays quiet for
 * [debounceMs], so the second half of a two-phone knock doesn't pair two
 * rooms. Pure Kotlin, so synthetic samples can be tested without a phone.
 */
class BumpDetector(
    /** How far above the baseline, in m/s², a knock has to go. */
    private val threshold: Float = 14f,
    /** How long after one jolt another can't count (one bump = one event). */
    private val debounceMs: Long = 1_500,
    /** How fast the baseline follows the phone (per sample). */
    private val baselineAlpha: Float = 0.02f,
) {
    /** A recognised bump: [atMs] on this phone's clock, [magnitude] the sample that tripped it. */
    data class Jolt(val atMs: Long, val magnitude: Float)

    /** Gravity at rest; also the baseline until the first sample arrives. */
    private var baseline = 9.81f
    private var lastJoltAt = Long.MIN_VALUE

    /**
     * One accelerometer sample. Returns the bump it completed, or null — most
     * samples are just the phone being a phone.
     */
    fun onSample(magnitude: Float, atMs: Long): Jolt? {
        if (!magnitude.isFinite()) return null
        val signal = abs(magnitude - baseline)
        // The baseline lags: a knock is over before it can swallow the spike.
        baseline += baselineAlpha * (magnitude - baseline)
        if (signal < threshold) return null
        if (lastJoltAt != Long.MIN_VALUE && atMs - lastJoltAt < debounceMs) return null
        lastJoltAt = atMs
        // The first sample over the line is the bump: send it now, don't wait for
        // the peak — the relay matches on when the message arrives.
        return Jolt(atMs, magnitude)
    }

    /**
     * A knock that didn't happen: [strength] m/s² above the baseline, fed through
     * exactly the same test as a real sample so the threshold and the debounce
     * still decide. Debug builds only (see `MainActivity`'s `--es bumpfire`): one
     * phone can then play both parts in a live integration test.
     */
    fun synthetic(strength: Float, atMs: Long): Jolt? = onSample(baseline + strength, atMs)

    /** The baseline this detector is tracking, for tests and logs (m/s²). */
    val restingBaseline: Float get() = baseline

    /** Forget the debounce (a new session starts clean). */
    fun reset() {
        lastJoltAt = Long.MIN_VALUE
        baseline = 9.81f
    }
}
