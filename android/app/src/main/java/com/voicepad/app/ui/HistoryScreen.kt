package com.voicepad.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voicepad.app.R
import com.voicepad.app.conversation.HistoryTranscript
import com.voicepad.app.conversation.HistoryTranscript.HistoryTurn
import com.voicepad.app.conversation.PhrasePins
import com.voicepad.app.data.Note
import com.voicepad.app.data.NoteStore
import com.voicepad.app.data.PhrasePin
import com.voicepad.app.data.PinStore
import com.voicepad.app.transcription.DeviceRomanizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Says text aloud: an id (saying the same one again stops it), the text, and its language. */
typealias SayAloud = (id: String, text: String, language: String) -> Unit

private enum class HistoryTab { CONVERSATIONS, PINNED }

/**
 * One conversation, read once off the main thread: its turns, the line that
 * stands for it in the list, and the text search looks through.
 */
@androidx.compose.runtime.Immutable
private class ConversationSummary(
    val note: Note,
    val turns: List<HistoryTurn>,
    val searchText: String,
) {
    val first: HistoryTurn? get() = turns.firstOrNull()
}

/**
 * Every conversation kept on this phone, newest first, grouped by day; the
 * transcript of any one of them; and the pin browser (pinned phrases and
 * pinned conversations, searchable). A phrase opens full screen, big enough
 * to show across a table, with its pinyin and a button to say it.
 */
@Composable
fun HistoryScreen(
    store: NoteStore,
    pins: PinStore,
    onClose: () -> Unit,
    onSay: SayAloud = { _, _, _ -> },
) {
    val notes by store.notes.collectAsStateWithLifecycle()
    val pinned by pins.pins.collectAsStateWithLifecycle()
    // Reading hundreds of transcripts is real work: done once per change, off the main thread.
    val summaries by produceState(initialValue = emptyList<ConversationSummary>(), notes) {
        value = withContext(Dispatchers.Default) {
            notes
                .filter { it.currentText.isNotBlank() || !it.partialText.isNullOrBlank() }
                .sortedByDescending { it.createdAt }
                .map { note ->
                    val text = historyText(note)
                    ConversationSummary(note, HistoryTranscript.pairs(text), text)
                }
        }
    }
    var tab by rememberSaveable { mutableStateOf(HistoryTab.CONVERSATIONS) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var showing by remember { mutableStateOf<PhrasePin?>(null) }
    val open = summaries.firstOrNull { it.note.id == openId }
    // Back closes the big phrase first, then the transcript, then the search, then the history itself.
    BackHandler {
        when {
            showing != null -> showing = null
            openId != null -> openId = null
            searching -> { searching = false; query = "" }
            else -> onClose()
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (open != null) {
            HistoryDetail(
                summary = open,
                audio = store.audioFile(open.note),
                pins = pins,
                pinnedPins = pinned,
                onBack = { openId = null },
                onTogglePinned = { store.setPinned(open.note.id, !open.note.pinned) },
                onToggleStar = { store.setStarred(open.note.id, !open.note.starred) },
                onDelete = { store.delete(open.note.id); openId = null },
                onShow = { showing = it },
                onSay = onSay,
            )
        } else {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                HistoryTopBar(onBack = onClose) {
                    if (searching) {
                        SearchField(query, onChange = { query = it }, modifier = Modifier.weight(1f))
                        IconButton(onClick = { searching = false; query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_clear_search))
                        }
                    } else {
                        Text(
                            stringResource(R.string.history_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, contentDescription = stringResource(R.string.cd_search))
                        }
                    }
                }
                PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                    Tab(
                        selected = tab == HistoryTab.CONVERSATIONS,
                        onClick = { tab = HistoryTab.CONVERSATIONS },
                        text = { Text(stringResource(R.string.history_tab_conversations)) },
                    )
                    val pinnedCount = pinned.size + summaries.count { it.note.pinned }
                    Tab(
                        selected = tab == HistoryTab.PINNED,
                        onClick = { tab = HistoryTab.PINNED },
                        text = {
                            Text(
                                stringResource(R.string.history_tab_pinned) +
                                    if (pinnedCount > 0) " · $pinnedCount" else "",
                            )
                        },
                    )
                }
                when (tab) {
                    HistoryTab.CONVERSATIONS -> ConversationList(
                        summaries = summaries,
                        query = query,
                        onOpen = { openId = it.id },
                        onTogglePinned = { note -> store.setPinned(note.id, !note.pinned) },
                    )
                    HistoryTab.PINNED -> PinBrowser(
                        pinned = pinned,
                        conversations = summaries.filter { it.note.pinned }.sortedByDescending { it.note.pinnedAt ?: 0L },
                        query = query,
                        onShow = { showing = it },
                        onUnpin = { pins.unpin(it.id) },
                        onOpen = { openId = it.id },
                        onUnpinConversation = { store.setPinned(it.id, false) },
                    )
                }
            }
        }
        showing?.let { pin ->
            PhraseCard(
                pin = pin,
                pinned = pinned.any { it.sameWords(pin.original, pin.translation) },
                onTogglePin = { pins.toggle(pin) },
                onSay = onSay,
                canOpenConversation = open == null && pin.noteId != null && summaries.any { it.note.id == pin.noteId },
                onOpenConversation = { openId = pin.noteId; showing = null },
                onDismiss = { showing = null },
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.history_search_hint)) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.height(52.dp),
    )
}

@Composable
private fun ConversationList(
    summaries: List<ConversationSummary>,
    query: String,
    onOpen: (Note) -> Unit,
    onTogglePinned: (Note) -> Unit,
) {
    if (summaries.isEmpty()) {
        EmptyState(stringResource(R.string.history_empty_title), stringResource(R.string.history_empty_hint))
        return
    }
    val shown = remember(summaries, query) {
        if (query.isBlank()) summaries else summaries.filter { it.searchText.contains(query.trim(), ignoreCase = true) }
    }
    if (shown.isEmpty()) {
        EmptyState(stringResource(R.string.history_no_matches, query.trim()), null)
        return
    }
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        var lastDay: String? = null
        for (summary in shown) {
            val day = historyDay(context, summary.note.createdAt)
            if (day != lastDay) {
                lastDay = day
                item(key = "day-$day-${summary.note.id}") { DayHeader(day) }
            }
            item(key = summary.note.id) {
                ConversationRow(summary, onOpen = { onOpen(summary.note) }, onTogglePinned = { onTogglePinned(summary.note) })
            }
        }
    }
}

@Composable
private fun DayHeader(day: String) {
    Text(
        day,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 18.dp, bottom = 4.dp),
    )
}

/** One conversation: when, how long, what was said first (English big), and its pin. */
@Composable
private fun ConversationRow(summary: ConversationSummary, onOpen: () -> Unit, onTogglePinned: () -> Unit) {
    val note = summary.note
    val first = summary.first
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                listOfNotNull(
                    historyTime(note.createdAt),
                    note.durationSeconds.takeIf { it >= 1.0 }?.let { historyDuration(context, it) },
                    summary.turns.size.takeIf { it > 1 }?.let { context.getString(R.string.history_lines, it) },
                ).joinToString("  ·  "),
                style = MaterialTheme.typography.labelMedium,
                color = muted,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                first?.english ?: summary.searchText,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            first?.other?.takeIf { it.isNotBlank() }?.let { other ->
                Spacer(Modifier.height(2.dp))
                Text(other, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        PinIconButton(
            pinned = note.pinned,
            onClick = onTogglePinned,
            pinLabel = stringResource(R.string.cd_pin_conversation),
            unpinLabel = stringResource(R.string.cd_unpin_conversation),
        )
    }
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        modifier = Modifier.padding(start = 16.dp),
    )
}

@Composable
private fun PinIconButton(pinned: Boolean, onClick: () -> Unit, pinLabel: String, unpinLabel: String) {
    IconButton(onClick = onClick) {
        Icon(
            if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
            contentDescription = if (pinned) unpinLabel else pinLabel,
            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun EmptyState(title: String, hint: String?) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (hint != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** The pin browser: pinned phrases (newest first), then pinned conversations. */
@Composable
private fun PinBrowser(
    pinned: List<PhrasePin>,
    conversations: List<ConversationSummary>,
    query: String,
    onShow: (PhrasePin) -> Unit,
    onUnpin: (PhrasePin) -> Unit,
    onOpen: (Note) -> Unit,
    onUnpinConversation: (Note) -> Unit,
) {
    if (pinned.isEmpty() && conversations.isEmpty()) {
        EmptyState(stringResource(R.string.pins_empty_title), stringResource(R.string.pins_empty_hint))
        return
    }
    val phrases = remember(pinned, query) { pinned.filter { it.matches(query) } }
    val shownConversations = remember(conversations, query) {
        if (query.isBlank()) conversations else conversations.filter { it.searchText.contains(query.trim(), ignoreCase = true) }
    }
    if (phrases.isEmpty() && shownConversations.isEmpty()) {
        EmptyState(stringResource(R.string.history_no_matches, query.trim()), null)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (phrases.isNotEmpty()) {
            item(key = "phrases") { DayHeader(stringResource(R.string.pins_phrases) + " · ${phrases.size}") }
            items(phrases, key = { it.id }) { pin -> PhraseRow(pin, onShow = { onShow(pin) }, onUnpin = { onUnpin(pin) }) }
        }
        if (shownConversations.isNotEmpty()) {
            item(key = "conversations") { DayHeader(stringResource(R.string.pins_conversations) + " · ${shownConversations.size}") }
            items(shownConversations, key = { "c-" + it.note.id }) { summary ->
                ConversationRow(summary, onOpen = { onOpen(summary.note) }, onTogglePinned = { onUnpinConversation(summary.note) })
            }
        }
    }
}

/** English first (what you mean), then the other side and its pinyin (what you show). */
@Composable
private fun PhraseRow(pin: PhrasePin, onShow: () -> Unit, onUnpin: () -> Unit) {
    val (english, other) = pin.sides()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onShow)
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(english.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (other != null) {
                Spacer(Modifier.height(2.dp))
                Text(other.text, style = MaterialTheme.typography.bodyLarge, color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                pin.romanization?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = muted.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        PinIconButton(
            pinned = true,
            onClick = onUnpin,
            pinLabel = stringResource(R.string.cd_pin_phrase),
            unpinLabel = stringResource(R.string.cd_unpin_phrase),
        )
    }
    HorizontalDivider(
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        modifier = Modifier.padding(start = 16.dp),
    )
}

/** One side of a phrase: its text and language. */
private data class PinSide(val text: String, val language: String)

/** The English side (or the original, when neither is English) and the other side, if any. */
private fun PhrasePin.sides(): Pair<PinSide, PinSide?> {
    val spoken = PinSide(original, language)
    val translated = translation?.let { PinSide(it, target ?: PhrasePins.guessLanguage(it)) }
    return when {
        translated == null -> spoken to null
        language == "en" -> spoken to translated
        translated.language == "en" -> translated to spoken
        else -> spoken to translated
    }
}

/** One conversation's transcript: English big, the other language small underneath, newest last. */
@Composable
private fun HistoryDetail(
    summary: ConversationSummary,
    audio: File?,
    pins: PinStore,
    pinnedPins: List<PhrasePin>,
    onBack: () -> Unit,
    onTogglePinned: () -> Unit,
    onToggleStar: () -> Unit,
    onDelete: () -> Unit,
    onShow: (PhrasePin) -> Unit,
    onSay: SayAloud,
) {
    val note = summary.note
    val turns = summary.turns
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        HistoryTopBar(onBack = onBack) {
            Column(Modifier.weight(1f)) {
                Text(historyDate(context, note.createdAt), style = MaterialTheme.typography.titleMedium)
                Text(
                    listOfNotNull(
                        note.durationSeconds.takeIf { it >= 1.0 }?.let { historyDuration(context, it) },
                        context.getString(R.string.history_lines, turns.size),
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                )
            }
            // Retention may have taken the recording while this screen was open.
            if (audio?.exists() == true) AudioPlayButton(audio)
            PinIconButton(
                pinned = note.pinned,
                onClick = onTogglePinned,
                pinLabel = stringResource(R.string.cd_pin_conversation),
                unpinLabel = stringResource(R.string.cd_unpin_conversation),
            )
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.cd_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (note.starred) R.string.cd_star_on else R.string.cd_star_off)) },
                        leadingIcon = { Icon(if (note.starred) Icons.Default.Star else Icons.Default.StarBorder, null) },
                        onClick = { menu = false; onToggleStar() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_copy_transcript)) },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                        onClick = {
                            menu = false
                            copy(context, turns.joinToString("\n\n") { t -> listOfNotNull(t.original, t.translation).joinToString("\n") })
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_delete), color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; confirmDelete = true },
                    )
                }
            }
        }
        val listState = rememberLazyListState()
        // Open on the newest words; a short transcript starts at the top.
        LaunchedEffect(note.id) {
            if (turns.isNotEmpty()) listState.scrollToItem(turns.lastIndex + 1)
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "hint") {
                Text(
                    stringResource(R.string.history_tap_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted.copy(alpha = 0.7f),
                    modifier = Modifier.padding(bottom = 8.dp, end = 12.dp),
                )
            }
            itemsIndexed(turns) { index, turn ->
                val pin = remember(turn, note.id, index) { PhrasePins.fromHistory(turn, note.id, index) }
                val isPinned = pinnedPins.any { it.sameWords(pin.original, pin.translation) }
                HistoryTurnBlock(
                    turn = turn,
                    pinned = isPinned,
                    onShow = { onShow(pin) },
                    onTogglePin = {
                        val now = pins.toggle(pin)
                        Toast.makeText(context, if (now) R.string.toast_pinned else R.string.toast_unpinned, Toast.LENGTH_SHORT).show()
                    },
                    onSay = {
                        val (_, other) = pin.sides()
                        val side = other ?: PinSide(pin.original, pin.language)
                        onSay("history:${note.id}:$index", side.text, side.language)
                    },
                )
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.history_delete_title)) },
            text = { Text(stringResource(R.string.history_delete_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun HistoryTurnBlock(turn: HistoryTurn, pinned: Boolean, onShow: () -> Unit, onTogglePin: () -> Unit, onSay: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // Pinyin is made once per line, not on every recomposition.
    val guide = remember(turn) {
        if (turn.other == null) {
            DeviceRomanizer.romanizer.romanize(null, turn.english)?.takeIf { it.isNotBlank() && it != turn.english }
        } else {
            turn.other.takeIf { it.isNotBlank() }?.let { DeviceRomanizer.mandarinPinyin(it) }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onShow)
            .padding(vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 4.dp)) {
            if (turn.other == null && guide != null) {
                Text(guide, fontSize = 13.sp, lineHeight = 17.sp, color = muted.copy(alpha = 0.8f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
            }
            Text(
                turn.english,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            turn.other?.takeIf { it.isNotBlank() }?.let { other ->
                Spacer(Modifier.height(6.dp))
                if (guide != null) {
                    Text(guide, fontSize = 13.sp, lineHeight = 17.sp, color = muted.copy(alpha = 0.8f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                }
                Text(other, fontSize = 16.sp, lineHeight = 22.sp, color = muted.copy(alpha = 0.85f))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PinIconButton(
                pinned = pinned,
                onClick = onTogglePin,
                pinLabel = stringResource(R.string.cd_pin_phrase),
                unpinLabel = stringResource(R.string.cd_unpin_phrase),
            )
            IconButton(onClick = onSay) {
                Icon(
                    Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(R.string.cd_say_aloud),
                    tint = muted.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * A phrase full screen, to hold up to someone: the non-English side huge, its
 * pinyin, and the English small underneath, with buttons to say either side.
 */
@Composable
private fun PhraseCard(
    pin: PhrasePin,
    pinned: Boolean,
    onTogglePin: () -> Unit,
    onSay: SayAloud,
    canOpenConversation: Boolean,
    onOpenConversation: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val (english, other) = pin.sides()
    val big = other ?: english
    val small = if (other != null) english else null
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_close)) }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { copy(context, listOfNotNull(big.text, pin.romanization, small?.text).joinToString("\n")) }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.action_copy))
                    }
                    PinIconButton(
                        pinned = pinned,
                        onClick = onTogglePin,
                        pinLabel = stringResource(R.string.cd_pin_phrase),
                        unpinLabel = stringResource(R.string.cd_unpin_phrase),
                    )
                }
                Column(
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
                ) {
                    pin.romanization?.takeIf { big.language != "en" }?.let {
                        Text(it, fontSize = 22.sp, lineHeight = 30.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(big.text, fontSize = 44.sp, lineHeight = 54.sp, fontWeight = FontWeight.Medium)
                    if (small != null) {
                        Spacer(Modifier.height(20.dp))
                        Text(small.text, fontSize = 20.sp, lineHeight = 26.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    SayChip(LanguageLabel(big.language), Modifier.weight(1f)) { onSay("pin:${pin.id}:${big.language}", big.text, big.language) }
                    if (small != null) {
                        SayChip(LanguageLabel(small.language), Modifier.weight(1f)) { onSay("pin:${pin.id}:${small.language}", small.text, small.language) }
                    }
                }
                if (canOpenConversation) {
                    TextButton(onClick = onOpenConversation, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp)) {
                        Text(stringResource(R.string.show_open_conversation))
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageLabel(code: String): String =
    runCatching { com.voicepad.app.conversation.LanguageNames.native(code) }.getOrDefault(code)

@Composable
private fun SayChip(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(56.dp)
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(28.dp))
            .clickable(onClick = onClick),
    ) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(8.dp))
        Text(label, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.titleMedium)
    }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Universal", text))
    Toast.makeText(context, R.string.toast_copied, Toast.LENGTH_SHORT).show()
}

/**
 * Play/pause for the conversation's recording. The player is made on the
 * first tap and stopped and released when the transcript closes or the app
 * goes to the background, so nothing keeps playing unseen.
 */
@Composable
private fun AudioPlayButton(file: File) {
    val context = LocalContext.current
    var player by remember(file) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(file) { mutableStateOf(false) }
    val release = {
        player?.let { runCatching { if (it.isPlaying) it.stop() }; it.release() }
        player = null
        playing = false
    }
    DisposableEffect(file) { onDispose { release() } }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, file) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) release()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    IconButton(onClick = {
        if (playing) {
            release()
        } else {
            val created = player ?: runCatching { MediaPlayer.create(context, Uri.fromFile(file)) }.getOrNull()
                ?.also { made ->
                    made.setOnCompletionListener { playing = false }
                    player = made
                }
            created?.let { p ->
                runCatching {
                    p.seekTo(0)
                    p.start()
                    playing = true
                }
            }
        }
    }) {
        Icon(
            if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = stringResource(if (playing) R.string.cd_pause else R.string.cd_play_recording),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Back, a title (and what it is), and whatever the screen puts on the right. */
@Composable
private fun HistoryTopBar(onBack: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(64.dp)
            .padding(horizontal = 4.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).padding(start = 4.dp, end = 4.dp),
        ) { content() }
    }
}

/** The settings sheet's way into the history. */
@Composable
internal fun HistoryRowInSettings(onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 10.dp),
    ) {
        Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_history_title))
            Text(
                stringResource(R.string.history_empty_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** The whole transcript of [note]: the text saved at the end, or the part saved before the app died. */
private fun historyText(note: Note): String =
    note.currentText.ifBlank { note.partialText.orEmpty() }

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.getDefault())

/** "Today 14:32", "Yesterday 18:05", or "2 Dec 2026" for anything older. */
internal fun historyDate(
    context: Context,
    timestamp: Long,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val at = Instant.ofEpochMilli(timestamp).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val time = TIME_FORMAT.format(at)
    return when (at.toLocalDate()) {
        today -> context.getString(R.string.history_today, time)
        today.minusDays(1) -> context.getString(R.string.history_yesterday, time)
        else -> DATE_FORMAT.format(at) + " " + time
    }
}

/** The list's day headings: "Today", "Yesterday", "Saturday 12 Dec", or "2 Dec 2025" for another year. */
internal fun historyDay(
    context: Context,
    timestamp: Long,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val day = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when {
        day == today -> context.getString(R.string.history_today, "").trim()
        day == today.minusDays(1) -> context.getString(R.string.history_yesterday, "").trim()
        day.year == today.year -> DAY_FORMAT.format(day)
        else -> DATE_FORMAT.format(day)
    }
}

/** "14:32". */
internal fun historyTime(timestamp: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    TIME_FORMAT.format(Instant.ofEpochMilli(timestamp).atZone(zone))

/** "38 s" below a minute, "4 min" above it (nearest minute). */
internal fun historyDuration(context: Context, seconds: Double): String {
    val total = seconds.roundToInt().coerceAtLeast(0)
    return if (total < 60) context.getString(R.string.seconds_short, total)
    else context.getString(R.string.minutes_short, (total + 30) / 60)
}
