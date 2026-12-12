package com.voicepad.app.ui

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voicepad.app.R
import com.voicepad.app.conversation.HistoryTranscript
import com.voicepad.app.conversation.HistoryTranscript.HistoryTurn
import com.voicepad.app.data.Note
import com.voicepad.app.data.NoteStore
import com.voicepad.app.transcription.DeviceRomanizer
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Every conversation kept on this phone, newest first, and the transcript of
 * any one of them. A conversation is a note with saved text: one whole
 * listening session, minus the speaker labels.
 */
@Composable
fun HistoryScreen(store: NoteStore, onClose: () -> Unit) {
    val notes by store.notes.collectAsStateWithLifecycle()
    val conversations = remember(notes) {
        notes
            .filter { it.currentText.isNotBlank() || !it.partialText.isNullOrBlank() }
            .sortedByDescending { it.createdAt }
    }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val open = conversations.firstOrNull { it.id == openId }
    // Back closes the transcript first, then the history itself.
    BackHandler { if (openId != null) openId = null else onClose() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (open != null) {
            HistoryDetail(open, store.audioFile(open), onBack = { openId = null })
        } else {
            HistoryList(
                conversations,
                onOpen = { openId = it.id },
                onToggleStar = { note -> store.setStarred(note.id, !note.starred) },
                onBack = onClose,
            )
        }
    }
}

@Composable
private fun HistoryList(
    conversations: List<Note>,
    onOpen: (Note) -> Unit,
    onToggleStar: (Note) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        HistoryTopBar(onBack = onBack) {
            Text(stringResource(R.string.history_title), style = MaterialTheme.typography.titleMedium)
        }
        if (conversations.isEmpty()) {
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            ) {
                Text(stringResource(R.string.history_empty_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.history_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(conversations, key = { it.id }) { note ->
                HistoryRow(note, onOpen = { onOpen(note) }, onToggleStar = { onToggleStar(note) })
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                )
            }
        }
    }
}

/** One conversation: when, what was said (English first), and how long it ran. */
@Composable
private fun HistoryRow(note: Note, onOpen: () -> Unit, onToggleStar: () -> Unit) {
    val first = remember(note.currentText, note.partialText) {
        HistoryTranscript.pairs(historyText(note)).firstOrNull()
    }
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                historyDate(context, note.createdAt),
                style = MaterialTheme.typography.labelMedium,
                color = muted,
                modifier = Modifier.weight(1f),
            )
            if (note.durationSeconds >= 1.0) {
                Text(
                    historyDuration(context, note.durationSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
            // Starring keeps this conversation's recording when retention deletes the rest.
            IconButton(onClick = onToggleStar, modifier = Modifier.size(40.dp)) {
                Icon(
                    if (note.starred) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = stringResource(if (note.starred) R.string.cd_star_on else R.string.cd_star_off),
                    tint = if (note.starred) MaterialTheme.colorScheme.primary else muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            first?.english ?: historyText(note),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 12.dp),
        )
        first?.other?.takeIf { it.isNotBlank() }?.let { other ->
            Spacer(Modifier.height(3.dp))
            Text(
                other,
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}

/** One conversation's transcript: English big, the other language small underneath, newest last. */
@Composable
private fun HistoryDetail(note: Note, audio: File?, onBack: () -> Unit) {
    val turns = remember(note.currentText, note.partialText) { HistoryTranscript.pairs(historyText(note)) }
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        HistoryTopBar(onBack = onBack) {
            Column(Modifier.weight(1f)) {
                Text(historyDate(context, note.createdAt), style = MaterialTheme.typography.titleMedium)
                if (note.durationSeconds >= 1.0) {
                    Text(
                        historyDuration(context, note.durationSeconds),
                        style = MaterialTheme.typography.labelMedium,
                        color = muted,
                    )
                }
            }
            // Retention may have taken the recording while this screen was open.
            if (audio?.exists() == true) AudioPlayButton(audio)
        }
        val listState = rememberLazyListState()
        // Open on the newest words. A transcript shorter than the screen starts at the top
        // (bottom alignment would strand one line under the top bar); a longer one opens
        // scrolled to its newest pair.
        LaunchedEffect(turns.size) {
            if (turns.isNotEmpty()) listState.scrollToItem(turns.lastIndex)
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(turns) { turn -> HistoryTurnBlock(turn) }
        }
    }
}

@Composable
private fun HistoryTurnBlock(turn: HistoryTurn) {
    Column(Modifier.fillMaxWidth()) {
        // No translation for this language: show the pronunciation, as pinyin is shown for Chinese.
        if (turn.other == null) {
            DeviceRomanizer.romanizer.romanize(null, turn.english)
                ?.takeIf { it.isNotBlank() && it != turn.english }
                ?.let { guide ->
                    Text(
                        guide,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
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
            // Chinese always carries pinyin: the saved transcript keeps none, so make it now.
            DeviceRomanizer.mandarinPinyin(other)?.let { pinyin ->
                Text(
                    pinyin,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
            }
            Text(
                other,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            )
        }
    }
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
private fun HistoryTopBar(onBack: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 4.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).padding(start = 4.dp, end = 8.dp),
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
        else -> DATE_FORMAT.format(at)
    }
}

/** "38 s" below a minute, "4 min" above it (nearest minute). */
internal fun historyDuration(context: Context, seconds: Double): String {
    val total = seconds.roundToInt().coerceAtLeast(0)
    return if (total < 60) context.getString(R.string.seconds_short, total)
    else context.getString(R.string.minutes_short, (total + 30) / 60)
}
