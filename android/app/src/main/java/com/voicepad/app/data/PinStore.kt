package com.voicepad.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * One pinned phrase: a turn worth finding again ("Where is the toilet?",
 * "I'm allergic to peanuts"). It keeps its own copy of the text, so it
 * outlives the conversation it came from being deleted or cleaned up.
 *
 * The shape is shared with the Windows app (docs/pins.md): keep the two in step.
 */
@Serializable
data class PhrasePin(
    val id: String = UUID.randomUUID().toString(),
    /** The conversation (note) it was pinned from; null when pinned from nowhere in particular. */
    val noteId: String? = null,
    /** Index of the turn in that conversation's transcript, or null if it isn't known. */
    val turnIndex: Int? = null,
    /** What was said, as spoken. */
    val original: String,
    /** ISO code of [original], e.g. "zh". */
    val language: String,
    /** The translation, when there is one. */
    val translation: String? = null,
    /** ISO code of [translation], e.g. "en". */
    val target: String? = null,
    /** Pinyin (or other Latin letters) for whichever side isn't written in Latin letters. */
    val romanization: String? = null,
    val pinnedAt: Long = System.currentTimeMillis(),
) {
    /** True when this pin holds the same words as [other], whichever way round they were said. */
    fun sameWords(original: String, translation: String?): Boolean {
        fun norm(s: String?) = s?.trim()?.lowercase().orEmpty()
        val a = norm(this.original) to norm(this.translation)
        val b = norm(original) to norm(translation)
        return a == b || a == (b.second to b.first)
    }

    /** Whether [query] appears in any of its text (case-insensitive; pinyin without tone marks matches too). */
    fun matches(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return listOfNotNull(original, translation, romanization).any { it.contains(q, ignoreCase = true) } ||
            romanization?.let { PinSearch.plain(it).contains(PinSearch.plain(q)) } == true
    }
}

/** Search helpers that don't depend on Android. */
object PinSearch {
    /** Lower case without tone marks or spaces: "nǐ hǎo" → "nihao", so "nihao" finds it. */
    fun plain(text: String): String =
        java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
            .filter { it.isLetterOrDigit() && Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
}

/**
 * The pinned phrases, as `pins.json` beside `notes.json`, written whole and
 * atomically on every change (it stays small: one line per pin).
 */
class PinStore(baseDir: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(baseDir, "pins.json")

    private val _pins = MutableStateFlow(load())
    /** Newest first. */
    val pins: StateFlow<List<PhrasePin>> = _pins.asStateFlow()

    /** The pin holding these words, if they're pinned already. */
    fun find(original: String, translation: String?): PhrasePin? =
        _pins.value.firstOrNull { it.sameWords(original, translation) }

    /** Pins [pin] unless the same words are pinned already; returns the pin that holds them. */
    fun pin(pin: PhrasePin): PhrasePin {
        find(pin.original, pin.translation)?.let { return it }
        mutate { listOf(pin) + it }
        return pin
    }

    fun unpin(id: String) = mutate { list -> list.filterNot { it.id == id } }

    /** Pins the words if they aren't pinned, unpins them if they are. Returns true when now pinned. */
    fun toggle(pin: PhrasePin): Boolean {
        val existing = find(pin.original, pin.translation)
        return if (existing != null) {
            unpin(existing.id)
            false
        } else {
            pin(pin)
            true
        }
    }

    @Synchronized
    private fun mutate(transform: (List<PhrasePin>) -> List<PhrasePin>) {
        val updated = transform(_pins.value).sortedByDescending { it.pinnedAt }
        save(updated)
        _pins.value = updated
    }

    private fun load(): List<PhrasePin> {
        for (candidate in listOf(file, File(file.path + ".bak"))) {
            if (!candidate.exists()) continue
            try {
                return json.decodeFromString<List<PhrasePin>>(candidate.readText()).sortedByDescending { it.pinnedAt }
            } catch (_: Exception) {
                // Corrupt: fall through to the backup rather than losing every pin.
            }
        }
        return emptyList()
    }

    private fun save(pins: List<PhrasePin>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { out ->
            out.write(json.encodeToString(pins).toByteArray())
            out.fd.sync()
        }
        val bak = File(file.path + ".bak")
        if (file.exists()) {
            bak.delete()
            file.renameTo(bak)
        }
        check(tmp.renameTo(file)) { "Could not save pins." }
    }
}
