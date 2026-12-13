package com.voicepad.app.bump

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Recognising a knock on the accelerometer: one bump, one event — not one per
 * sample, and not one for walking, talking, or a phone resting on a table.
 */
class BumpDetectorTest {
    private val detector = BumpDetector()

    /** A phone at rest: gravity only. */
    private fun rest(detector: BumpDetector, samples: Int = 50, atMs: Long = 0L, magnitude: Float = 9.81f) {
        repeat(samples) { i -> detector.onSample(magnitude, atMs + i * 5L) }
    }

    @Test fun aPhoneAtRestNeverBumps() {
        repeat(500) { i -> assertNull(detector.onSample(9.81f, i * 5L)) }
    }

    @Test fun aKnockIsOneJoltAtTheMomentItHappened() {
        rest(detector)
        val jolt = detector.onSample(26.5f, 1_000)
        assertNotNull(jolt)
        assertEquals(1_000L, jolt!!.atMs)
        assertEquals(26.5f, jolt.magnitude, 0.01f)
    }

    @Test fun oneBumpIsOneEventNotARunOfThem() {
        rest(detector)
        assertNotNull(detector.onSample(30f, 1_000))
        // The phone keeps ringing from the same knock, and a second sample arrives
        // within the debounce: still one bump.
        assertNull(detector.onSample(31f, 1_010))
        assertNull(detector.onSample(28f, 1_400))
        // ... and once the debounce is over, another knock counts again.
        assertNotNull(detector.onSample(30f, 2_600))
    }

    @Test fun shakingOrRidingDoesntCountAsBumping() {
        // A sustained high-g reading (a vibrating table) raises the baseline, so it
        // reports once and then stops: only a sudden knock is a bump.
        rest(detector)
        var jolts = 0
        for (i in 0 until 400) {
            if (detector.onSample(25f, 1_000 + i * 20L) != null) jolts++
        }
        assertEquals(1, jolts)
    }

    @Test fun walkingIsBelowTheThreshold() {
        // Steps peak around 15 m/s² but only for a moment, and the baseline rides them.
        var jolts = 0
        for (i in 0 until 600) {
            val magnitude = if (i % 40 < 8) 14.5f else 9.81f
            if (detector.onSample(magnitude, i * 20L) != null) jolts++
        }
        assertEquals(0, jolts)
    }

    @Test fun theThresholdIsTunableForATapOrAShove() {
        val gentle = BumpDetector(threshold = 4f, debounceMs = 100)
        rest(gentle)
        assertNotNull(gentle.onSample(14f, 1_000))
        val hard = BumpDetector(threshold = 40f)
        rest(hard)
        assertNull(hard.onSample(30f, 1_000))
    }

    @Test fun nonsenseSamplesAreIgnored() {
        rest(detector)
        assertNull(detector.onSample(Float.NaN, 1_000))
        assertNull(detector.onSample(Float.POSITIVE_INFINITY, 1_005))
        // ... and the next real knock still works.
        assertNotNull(detector.onSample(30f, 1_100))
    }

    @Test fun aSyntheticKnockTakesTheSamePathAsARealOne() {
        // The debug hook (`--es bumpfire`) feeds the detector, not the session: the
        // threshold and the debounce still decide, exactly as for a real sample.
        val detector = BumpDetector()
        rest(detector)
        val jolt = detector.synthetic(18f, 1_000)
        assertNotNull(jolt)
        // 18 m/s² above rest, reported as the sample a real accelerometer would have given.
        assertEquals(9.81f + 18f, jolt!!.magnitude, 0.3f)
        // Inside the debounce, nothing.
        assertNull(detector.synthetic(18f, 1_100))
        // Below the threshold, nothing (even long after the last jolt).
        assertNull(detector.synthetic(6f, 4_000))
        // And a real-strength knock later still counts.
        assertNotNull(detector.synthetic(18f, 5_000))
    }

    @Test fun aResetForgetsTheLastBump() {
        rest(detector)
        assertNotNull(detector.onSample(30f, 1_000))
        assertNull(detector.onSample(30f, 1_100))
        detector.reset()
        assertNotNull(detector.onSample(30f, 1_120))
    }
}
