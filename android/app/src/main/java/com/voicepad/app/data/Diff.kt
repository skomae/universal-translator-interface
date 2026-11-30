package com.voicepad.app.data

/**
 * One piece of a diff between the spoken transcript and the model's rewrite:
 * text kept as-is, text the rewrite dropped, or text the rewrite added.
 */
sealed interface DiffSpan {
    /** Text present in both the original and the rewrite. */
    data class Unchanged(val text: String) : DiffSpan

    /** Text from the original the rewrite dropped. */
    data class Removed(val text: String) : DiffSpan

    /** Text the rewrite added that wasn't in the original. */
    data class Added(val text: String) : DiffSpan
}

/**
 * Word- and character-level diff between two short pieces of text, the kind of
 * transcript and rewrite a note holds.
 */
object TextDiff {
    /**
     * Splits [text] into diff units. Runs of non-whitespace stay whole, with
     * their trailing whitespace attached so the tokens rejoin into the exact
     * source text; each CJK, kana or Hangul character is its own token because
     * those languages do not separate words with spaces.
     */
    fun tokens(text: String): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isWhitespace()) {
                // Attach the whole run to the previous token (leading
                // whitespace stays as its own token) so nothing is lost.
                val start = i
                while (i < text.length && text[i].isWhitespace()) i++
                val ws = text.substring(start, i)
                if (result.isEmpty()) result.add(ws) else result[result.lastIndex] = result.last() + ws
                continue
            }
            if (isCjkChar(c)) {
                result.add(c.toString())
                i++
                continue
            }
            val start = i
            while (i < text.length && !text[i].isWhitespace() && !isCjkChar(text[i])) i++
            result.add(text.substring(start, i))
        }
        return result
    }

    /**
     * Minimal-edit diff of [original] against [rewritten], using an LCS table
     * over the token lists (notes are short, so a full DP table is cheap).
     * A replaced region reads as the removed tokens followed by the added
     * tokens, and adjacent spans of the same kind are collapsed.
     */
    fun diff(original: String, rewritten: String): List<DiffSpan> {
        val a = tokens(original)
        val b = tokens(rewritten)
        if (a == b) return listOf(DiffSpan.Unchanged(original))
        val n = a.size
        val m = b.size
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in 1..n) {
            for (j in 1..m) {
                dp[i][j] = if (a[i - 1] == b[j - 1]) {
                    dp[i - 1][j - 1] + 1
                } else {
                    maxOf(dp[i - 1][j], dp[i][j - 1])
                }
            }
        }
        // Walk the table back to a minimal edit script, preferring inserts on
        // ties so a replacement comes out as removed-then-added after reversal.
        val ops = mutableListOf<DiffSpan>()
        var i = n
        var j = m
        while (i > 0 && j > 0) {
            when {
                a[i - 1] == b[j - 1] -> {
                    ops.add(DiffSpan.Unchanged(a[i - 1]))
                    i--
                    j--
                }
                dp[i][j - 1] >= dp[i - 1][j] -> {
                    ops.add(DiffSpan.Added(b[j - 1]))
                    j--
                }
                else -> {
                    ops.add(DiffSpan.Removed(a[i - 1]))
                    i--
                }
            }
        }
        while (i > 0) {
            ops.add(DiffSpan.Removed(a[i - 1]))
            i--
        }
        while (j > 0) {
            ops.add(DiffSpan.Added(b[j - 1]))
            j--
        }
        ops.reverse()
        return merge(ops)
    }

    /** Collapses adjacent spans of the same kind into one. */
    private fun merge(spans: List<DiffSpan>): List<DiffSpan> {
        val out = mutableListOf<DiffSpan>()
        for (span in spans) {
            val last = out.lastOrNull()
            val merged = when {
                last is DiffSpan.Unchanged && span is DiffSpan.Unchanged -> DiffSpan.Unchanged(last.text + span.text)
                last is DiffSpan.Removed && span is DiffSpan.Removed -> DiffSpan.Removed(last.text + span.text)
                last is DiffSpan.Added && span is DiffSpan.Added -> DiffSpan.Added(last.text + span.text)
                else -> null
            }
            if (merged != null) out[out.lastIndex] = merged else out.add(span)
        }
        return out
    }
}

/** Han, kana and Hangul characters are each a diff token of their own. */
private fun isCjkChar(c: Char): Boolean {
    val cp = c.code
    return cp in 0x4E00..0x9FFF || cp in 0x3040..0x30FF || cp in 0xAC00..0xD7AF
}
