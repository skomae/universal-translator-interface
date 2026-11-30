package com.voicepad.app.transmit

/**
 * What one keyboard send did, so the UI can tell the user instead of guessing.
 *
 * A boot keyboard can only type the keys a US layout has. Notes dictated in
 * Chinese, Japanese or Korean therefore arrive here as text with no keystrokes
 * at all, and the caller must be able to see that and say so — silently typing
 * nothing is the one failure this app refuses to have.
 */
enum class TypeOutcome {
    /** Every character went out. */
    TYPED,

    /** Some characters went out; the rest have no US keyboard key. */
    PARTLY_TYPEABLE,

    /** Nothing could be typed: the text is entirely outside the US layout. */
    NOTHING_TYPEABLE,

    /** Another send is still typing; nothing was sent. */
    BUSY,

    /** The computer disconnected (or the keyboard stopped) mid-send. */
    INTERRUPTED,

    /** No registered keyboard or no connected host. */
    UNAVAILABLE,
}

/** [typed] counts keystrokes actually sent; [dropped] counts characters with no key. */
data class TypeResult(
    val outcome: TypeOutcome,
    val typed: Int = 0,
    val dropped: Int = 0,
) {
    /** Whether the send ran to its end (vs. being refused or cut short). */
    val finished: Boolean
        get() = outcome == TypeOutcome.TYPED ||
            outcome == TypeOutcome.PARTLY_TYPEABLE ||
            outcome == TypeOutcome.NOTHING_TYPEABLE
}

/**
 * How fast a host takes keystrokes. Computers poll a Bluetooth keyboard quickly;
 * phones — an iPhone above all — poll on a longer interval and drop a key whose
 * down and up reports fall inside one interval, so they need a slower pace.
 */
enum class TypePace(val downUpMs: Long, val keyGapMs: Long) {
    /** About 75 keys a second. */
    COMPUTER(5, 8),

    /** About 22 keys a second: slow enough for a phone host to see every press. */
    PHONE(20, 25),
    ;

    /** Milliseconds this pace needs to type [strokes] keys, excluding the Bluetooth stack. */
    fun durationMs(strokes: Int): Long = strokes * (downUpMs + keyGapMs)
}

/** A text ready to be sent: what to press, what cannot be pressed, and how fast. */
data class TypingPlan(
    val strokes: List<HidKeyMap.Stroke>,
    val dropped: String,
    val pace: TypePace,
) {
    /** Characters with no US keyboard key (an emoji counts once, not once per surrogate). */
    val droppedCount: Int get() = dropped.codePointCount(0, dropped.length)

    val empty: Boolean get() = strokes.isEmpty()

    /** Roughly how long the send will take, for progress and pacing decisions. */
    fun estimateMs(): Long = pace.durationMs(strokes.size)
}

/** Turns text into a [TypingPlan]; pure so the pacing and the limits are unit-tested. */
object Typing {
    /** Phones need the slower pace; everything else (laptops, tablets, TVs) the fast one. */
    fun paceFor(hostIsPhone: Boolean): TypePace = if (hostIsPhone) TypePace.PHONE else TypePace.COMPUTER

    /**
     * Plans [text] at [pace]. Characters a US keyboard cannot produce are
     * reported in [TypingPlan.dropped] rather than silently discarded, and a
     * blank plan stays blank instead of sending stray reports.
     */
    fun plan(text: String, pace: TypePace = TypePace.COMPUTER): TypingPlan {
        val mapped = HidKeyMap.map(text)
        return TypingPlan(mapped.strokes, mapped.dropped, pace)
    }
}
