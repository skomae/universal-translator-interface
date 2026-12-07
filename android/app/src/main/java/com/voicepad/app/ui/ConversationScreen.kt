package com.voicepad.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import android.os.SystemClock
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.voicepad.app.speech.LocalVoice
import com.voicepad.app.speech.SpeechOutput
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.nl.translate.TranslateLanguage
import com.voicepad.app.BuildConfig
import com.voicepad.app.R
import com.voicepad.app.TranslatorHost
import com.voicepad.app.TranslatorHost.EngineStatus
import com.voicepad.app.conversation.ConversationController
import com.voicepad.app.conversation.ConversationController.Readiness
import com.voicepad.app.conversation.ConversationLayout
import com.voicepad.app.conversation.ConversationMode
import com.voicepad.app.conversation.LanguageNames
import com.voicepad.app.conversation.PinyinRuby
import com.voicepad.app.conversation.SpeakerRef
import com.voicepad.app.conversation.SpeakerSource
import com.voicepad.app.conversation.Stage
import com.voicepad.app.conversation.Turn
import com.voicepad.app.glasses.GlassesController
import com.voicepad.app.glasses.GlassesScope
import com.voicepad.app.glasses.GlassesScreen
import com.voicepad.app.glasses.GlassesStatus
import com.voicepad.app.transcription.DeviceRomanizer
import com.voicepad.app.transcription.ModelArchivePaths
import com.voicepad.app.transcription.ModelFolder
import com.voicepad.app.transcription.TranslationEngine
import com.voicepad.app.transcription.CapabilityTier
import com.voicepad.app.transcription.EngineChoice
import com.voicepad.app.transcription.LanguageTags
import kotlinx.coroutines.delay

/**
 * Conversation mode: live two-way translation in big text.
 *
 * Face to face (default): the screen is split in two, the far half upside
 * down, each half showing the whole conversation in one language — what its
 * reader said, and what the other person said translated. Controls sit in
 * the middle where both can reach them.
 */
@Composable
fun ConversationScreen(conversation: ConversationController, host: TranslatorHost, glasses: GlassesController) {
    val state by conversation.state.collectAsStateWithLifecycle()
    val hostState by host.state.collectAsStateWithLifecycle()
    val speechState by conversation.speech.state.collectAsStateWithLifecycle()
    val glassesState by glasses.status.collectAsStateWithLifecycle()
    var showSettings by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Side?>(null) }
    // Universal only: a long press on a message asks what it really was, or pins the pair.
    var hearing by remember { mutableStateOf<Turn?>(null) }
    var relabeling by remember { mutableStateOf<Turn?>(null) }
    val context = LocalContext.current

    // Turning the glasses on asks for Bluetooth first (Android 12 and later).
    val glassesPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) conversation.setGlasses(true)
    }
    val setGlasses: (Boolean) -> Unit = { on ->
        if (on && glasses.needsPermission()) glassesPermission.launch(glasses.permissions())
        else conversation.setGlasses(on)
    }
    val lookForGlasses: () -> Unit = {
        if (glasses.needsPermission()) setGlasses(true) else glasses.retry()
    }

    // There is nowhere else to go, so back pauses listening rather than hiding the screen.
    // (While the history covers it, back belongs to the history.)
    BackHandler(enabled = state.listening && !showHistory) { conversation.toggleListening() }
    // Nobody should have to tap the screen to keep it awake mid-conversation.
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    var levels by remember { mutableStateOf(FloatArray(1)) }
    LaunchedEffect(state.listening) {
        while (state.listening) {
            levels = conversation.channelLevels
            delay(80)
        }
        levels = FloatArray(state.recordingChannels)
    }

    val settings = state.settings
    // Read while drawing, so the microphone level moves the glow without recomposing the text.
    val level = { levels.maxOrNull() ?: 0f }
    val coverActive = state.cover == ConversationController.Cover.ACTIVE
    val controls: @Composable () -> Unit = {
        ControlStrip(
            state = state,
            hostState = hostState,
            levels = levels,
            onToggle = conversation::toggleListening,
            onPick = { picking = it },
            onSwap = conversation::swapLanguages,
            onSettings = { showSettings = true },
            onToggleSpeak = {
                val on = !state.settings.autoSpeak
                conversation.setAutoSpeak(on)
                Toast.makeText(context, if (on) "Reading translations aloud" else "Not reading aloud", Toast.LENGTH_SHORT).show()
            },
            onSetLayout = conversation::setLayout,
            onHistory = { showHistory = true },
            onDismissMessage = conversation::dismissMessage,
            onRetryModels = { conversation.retryModels(); if (hostState.engineStatus is EngineStatus.Failed) host.loadEngine() },
            onUseEngine = host::setEngineChoice,
            glasses = glassesState,
            onToggleGlasses = { setGlasses(!state.settings.glasses) },
            onLookForGlasses = lookForGlasses,
        )
    }

    CompositionLocalProvider(
        LocalSpeak provides SpeakActions(speechState, onSpeak = conversation::speak, onDismissError = conversation.speech::dismissError),
    ) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (state.fold != null || coverActive) {
            LaptopLayout(state, level, controls)
        } else Column(Modifier.fillMaxSize().systemBarsPadding()) {
            when (settings.layout) {
                ConversationLayout.FACE_TO_FACE -> {
                    StagePane(
                        settings.theirLanguage, state, settings.textSize, level,
                        Modifier.weight(1f).fillMaxWidth().graphicsLayer { rotationZ = 180f },
                    )
                    controls()
                    HoldBar(state.hold, Modifier.fillMaxWidth())
                    StagePane(settings.myLanguage, state, settings.textSize, level, Modifier.weight(1f).fillMaxWidth())
                }
                ConversationLayout.FACE_TO_FACE_SIDEWAYS -> {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        StagePane(settings.myLanguage, state, settings.textSize, level, Modifier.weight(1f).fillMaxHeight())
                        VerticalDivider()
                        StagePane(
                            settings.theirLanguage, state, settings.textSize, level,
                            Modifier.weight(1f).fillMaxHeight().graphicsLayer { rotationZ = 180f },
                        )
                    }
                    HoldBar(state.hold, Modifier.fillMaxWidth())
                    controls()
                }
                ConversationLayout.SIDE_BY_SIDE -> {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        StagePane(settings.myLanguage, state, settings.textSize, level, Modifier.weight(1f).fillMaxHeight())
                        VerticalDivider()
                        StagePane(settings.theirLanguage, state, settings.textSize, level, Modifier.weight(1f).fillMaxHeight())
                    }
                    HoldBar(state.hold, Modifier.fillMaxWidth())
                    controls()
                }
                ConversationLayout.SUBTITLE -> {
                    SubtitlePane(
                        state,
                        Modifier.weight(1f).fillMaxWidth(),
                        onLongPress = { if (settings.mode == ConversationMode.UNIVERSAL) hearing = it },
                    )
                    HoldBar(state.hold, Modifier.fillMaxWidth())
                    controls()
                }
                ConversationLayout.TRANSCRIPT -> {
                    TranscriptPane(
                        state,
                        settings.textSize,
                        Modifier.weight(1f).fillMaxWidth(),
                        onLongPress = { if (settings.mode == ConversationMode.UNIVERSAL) hearing = it },
                    )
                    HoldBar(state.hold, Modifier.fillMaxWidth())
                    controls()
                }
            }
        }
        // Full-screen over the conversation, so the strip's History button always lands here.
        if (showHistory) HistoryScreen(host.store, onClose = { showHistory = false })
    }
    }

    picking?.let { side ->
        LanguagePickerDialog(
            title = if (side == Side.MINE) "You speak" else "They speak",
            selected = if (side == Side.MINE) settings.myLanguage else settings.theirLanguage,
            exclude = setOf(if (side == Side.MINE) settings.theirLanguage else settings.myLanguage),
            universalSelected = settings.mode == ConversationMode.UNIVERSAL,
            pairSelected = settings.mode == ConversationMode.PAIRED &&
                settings.myLanguage == "en" && settings.theirLanguage == "zh",
            onPickPair = {
                conversation.chooseChinesePair()
                // The pair is tuned for SenseVoice + Parakeet; switch only when that model is already here.
                if (EngineChoice.AUTO_ASIAN in hostState.installedEngines && hostState.activeEngine != EngineChoice.AUTO_ASIAN) {
                    host.setEngineChoice(EngineChoice.AUTO_ASIAN)
                }
                picking = null
            },
            onPickUniversal = {
                conversation.chooseUniversal()
                picking = null
            },
            onPick = { code ->
                if (side == Side.MINE) conversation.chooseLanguage(code, settings.theirLanguage)
                else conversation.chooseLanguage(settings.myLanguage, code)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
    hearing?.let { turn ->
        HearingSheet(
            turn = turn,
            onPickLanguage = { relabeling = turn; hearing = null },
            onPin = { conversation.pinLanguage(turn.language); hearing = null },
            onDismiss = { hearing = null },
        )
    }
    relabeling?.let { turn ->
        LanguagePickerDialog(
            title = "What was it?",
            selected = turn.language,
            onPick = { code -> conversation.retranslateAs(turn.id, code); relabeling = null },
            onDismiss = { relabeling = null },
        )
    }
    if (showSettings) {
        ConversationSettingsSheet(
            conversation, state, hostState, host.conversationMicChannels(), glassesState,
            onSetInput = host::setInput,
            onSetTheme = host::setTheme,
            onUseEngine = host::setEngineChoice,
            onPick = { picking = it },
            onChangeModel = { showModels = true },
            onToggleGlasses = setGlasses,
            onLookForGlasses = lookForGlasses,
            onOpenHistory = { showSettings = false; showHistory = true },
            onDismiss = { showSettings = false },
        )
    }
    if (showModels) {
        SpeechModelSheet(
            selected = hostState.activeEngine,
            recommended = EngineChoice.recommendedFor(settings.myLanguage, settings.theirLanguage, hostState.installedEngines, settings.capabilityTier),
            installed = hostState.installedEngines,
            onSelect = { host.setEngineChoice(it); showModels = false },
            onDismiss = { showModels = false },
        )
    }
}

internal enum class Side { MINE, THEIRS }

/** Models that hear languages from all over, not only one pair. */
private val MULTILINGUAL_ENGINES = setOf(EngineChoice.WHISPER_SMALL, EngineChoice.WHISPER_TURBO)

/** Speaking turns aloud; absent (e.g. in previews, or on the cover screen) the speaker icons are hidden. */
internal class SpeakActions(
    val state: SpeechOutput.State,
    val onSpeak: (Turn, String) -> Unit,
    val onDismissError: () -> Unit,
)

internal val LocalSpeak = staticCompositionLocalOf<SpeakActions?> { null }

/** Speaker icon: says the turn in [language]; while it's being said, a stop icon; while the voice
 * is still being generated, bars that move so it's clear something is happening. */
@Composable
internal fun SpeakButton(turn: Turn, language: String, tint: Color) {
    val speak = LocalSpeak.current ?: return
    if (turn.id < 0 || turn.textIn(language) == null) return
    val active = speak.state.activeId == ConversationController.speechId(turn.id, language)
    val generating = active && speak.state.generating
    IconButton(onClick = { speak.onSpeak(turn, language) }, modifier = Modifier.size(32.dp)) {
        if (generating) {
            MakingVoiceBars(tint)
        } else {
            Icon(
                if (active) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = if (active) "Stop" else "Say it",
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * A foldable standing half open like a laptop, or showing their side on its
 * cover screen: the upright half is the stage, the flat half under your hands
 * holds the controls and the conversation so far in both languages.
 *
 * With the cover screen showing their language to the person opposite, the
 * upright half is all yours; without it, both languages share it side by side.
 */
@Composable
private fun LaptopLayout(state: ConversationController.UiState, level: () -> Float, controls: @Composable () -> Unit) {
    val settings = state.settings
    val fold = state.fold
    val coverActive = state.cover == ConversationController.Cover.ACTIVE
    val stage: @Composable (Modifier) -> Unit = { modifier ->
        if (coverActive) {
            StagePane(settings.myLanguage, state, settings.textSize, level, modifier, showHistory = fold == null)
        } else Row(modifier) {
            StagePane(settings.myLanguage, state, settings.textSize, level, Modifier.weight(1f).fillMaxHeight(), showHistory = false)
            VerticalDivider()
            StagePane(settings.theirLanguage, state, settings.textSize, level, Modifier.weight(1f).fillMaxHeight(), showHistory = false)
        }
    }
    if (fold == null) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            stage(Modifier.weight(1f).fillMaxWidth())
            TheirScreenLine(state)
            controls()
        }
        return
    }
    val density = LocalDensity.current
    Column(Modifier.fillMaxSize()) {
        stage(Modifier.height(with(density) { fold.top.toDp() }).fillMaxWidth().statusBarsPadding())
        Spacer(Modifier.height(with(density) { (fold.bottom - fold.top).toDp() }))
        Column(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) {
            TheirScreenLine(state)
            TranscriptPane(state, 18, Modifier.weight(1f).fillMaxWidth())
            controls()
        }
    }
}

/** You can't see the cover screen from your side: this says what the other person is looking at. */
@Composable
private fun TheirScreenLine(state: ConversationController.UiState) {
    if (state.cover != ConversationController.Cover.ACTIVE) return
    val stage = state.stage
    val turn = stage.turn
    val showing = when {
        turn == null -> "waiting for someone to speak"
        turn.language == state.settings.theirLanguage ->
            if (stage.phase == Stage.Phase.SPEAKING) "their own words, as they speak" else "their own words"
        else -> when (stage.phase) {
            Stage.Phase.SPEAKING -> "your words, translated as you speak"
            Stage.Phase.HOLDING -> "waiting while you think"
            Stage.Phase.WORKING -> "your translation, on its way"
            else -> "your translation"
        }
    }
    Text(
        "Their screen: $showing",
        style = MaterialTheme.typography.labelLarge,
        color = SpeakerColors[1],
        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
    )
}

/**
 * What a foldable's cover screen shows the person opposite: the stage in
 * their language, and nothing to tap.
 */
@Composable
fun CoverStage(conversation: ConversationController) {
    val state by conversation.state.collectAsStateWithLifecycle()
    var levels by remember { mutableStateOf(FloatArray(1)) }
    LaunchedEffect(state.listening) {
        while (state.listening) {
            levels = conversation.channelLevels
            delay(80)
        }
        levels = FloatArray(1)
    }
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        StagePane(
            state.settings.theirLanguage, state, state.settings.textSize, { levels.maxOrNull() ?: 0f },
            Modifier.fillMaxSize().quarterTurns(state.settings.coverRotation).systemBarsPadding(),
        )
    }
}

/**
 * Subtitles: one full-bleed column, the newest line anchored to the bottom and
 * older ones stacked above it. Each line is English, big; when it was spoken in
 * another language, that original follows small and muted underneath. The
 * speaker is named only where the voice changes, so a run of their turns reads
 * as one continuous subtitle.
 */
@Composable
internal fun SubtitlePane(state: ConversationController.UiState, modifier: Modifier, onLongPress: (Turn) -> Unit = {}) {
    val settings = state.settings
    val all = state.turns + listOfNotNull(state.live)
    if (all.isEmpty()) {
        SubtitleEmptyState(listening = state.listening, modifier = modifier)
        return
    }
    val listState = rememberLazyListState()
    // Stay on the newest line unless the reader scrolled back.
    LaunchedEffect(all.size, all.lastOrNull()?.text, all.lastOrNull()?.translation) {
        if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        // Newest first in the list, laid out from the bottom up.
        reverseLayout = true,
        contentPadding = PaddingValues(start = 20.dp, top = 0.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = modifier,
    ) {
        val newestFirst = all.asReversed()
        itemsIndexed(newestFirst, key = { _, turn -> turn.id }) { index, turn ->
            // The turn below this one in the feed: the utterance before it.
            val below = newestFirst.getOrNull(index + 1)
            val who = subtitleWho(turn, settings)
            SubtitleTurn(
                turn = turn,
                textSize = settings.textSize,
                label = who.takeIf { below == null || subtitleWho(below, settings) != who },
                onLongPress = { onLongPress(turn) },
            )
        }
    }
}

/** Who is speaking, in the subtitle feed's plain words: never "Speaker 1/2". */
private fun subtitleWho(turn: Turn, settings: ConversationController.Settings): String = when {
    // Universal has no fixed pair: each turn says what language it is, for a reader
    // who may not recognise the script at all.
    settings.mode == ConversationMode.UNIVERSAL -> LanguageNames.label(turn.language)
    turn.language == settings.myLanguage -> "You"
    turn.language == settings.theirLanguage -> "Them"
    else -> LanguageNames.native(turn.language)
}

/**
 * The turn being held open for a thinking pause: a bar across the bottom that
 * drains left to right, so the wait reads as a countdown rather than as nothing
 * happening.
 */
@Composable
private fun HoldBar(hold: ConversationController.Hold?, modifier: Modifier = Modifier) {
    if (hold == null) return
    var fraction by remember(hold.turnId, hold.endsAtMs) { mutableStateOf(1f) }
    LaunchedEffect(hold.turnId, hold.endsAtMs) {
        while (true) {
            val left = (hold.endsAtMs - SystemClock.uptimeMillis()).coerceAtLeast(0L)
            fraction = if (hold.totalMs <= 0L) 0f else (left.toFloat() / hold.totalMs).coerceIn(0f, 1f)
            if (left == 0L) break
            delay(40)
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp).height(3.dp),
    ) {
        Box(Modifier.fillMaxSize().background(accent.copy(alpha = 0.12f), RoundedCornerShape(2.dp)))
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(accent.copy(alpha = 0.65f), RoundedCornerShape(2.dp)),
        )
    }
}

/** Text scale for a subtitle [chars] long: long lines shrink so they still fit the screen. */
internal fun subtitleTextScale(chars: Int): Float = when {
    chars > 220 -> 0.72f
    chars > 140 -> 0.85f
    else -> 1f
}

/** One subtitle: an accent bar in the speaker's colour, English large, the original small. */
@Composable
private fun SubtitleTurn(turn: Turn, textSize: Int, label: String?, onLongPress: () -> Unit = {}) {
    val accent = if (turn.speaker != null) speakerColor(turn.speaker) else MaterialTheme.colorScheme.primary
    val english = turn.textIn("en")
    val untranslatable = turn.untranslatable && english == null
    val big = english ?: turn.text
    // No English yet (still being translated, or still being spoken): the original stands in.
    val awaiting = english == null && !untranslatable
    val size = textSize * subtitleTextScale(big.length)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .pointerInput(turn.id) { detectTapGestures(onLongPress = { onLongPress() }) },
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent, RoundedCornerShape(1.5.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            if (label != null) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.08.em),
                    color = accent,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            if (untranslatable) {
                // No English on-device for this language: the transcript is the subtitle,
                // with its pronunciation in Latin letters above it, as pinyin is for Chinese.
                val guide = turn.romanization
                    ?: if (turn.language == "zh") DeviceRomanizer.mandarinPinyin(turn.text, turn.language) else null
                guide?.takeIf { it.isNotBlank() && it != turn.text }?.let {
                    Text(
                        it,
                        fontSize = 13.sp,
                        lineHeight = (13 * 1.3f).sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Text(
                    turn.text,
                    fontSize = size.sp,
                    lineHeight = (size * 1.22f).sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                Text(
                    big,
                    fontSize = size.sp,
                    lineHeight = (size * 1.22f).sp,
                    fontWeight = FontWeight.Medium,
                    fontStyle = if (awaiting) FontStyle.Italic else FontStyle.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!awaiting && turn.language != "en") {
                    // English readers can't read Chinese: pinyin sits above the characters,
                    // one syllable over each one, so the sound can be tied to the shape.
                    val ruby = if (turn.language == "zh") {
                        val pinyin = turn.romanization ?: DeviceRomanizer.mandarinPinyin(turn.text, turn.language)
                        PinyinRuby.rows(turn.text, pinyin) { DeviceRomanizer.usualReading(it) }
                            .takeIf(PinyinRuby::usable)
                    } else null
                    if (ruby != null) {
                        RubyPinyin(ruby)
                    } else {
                        val pinyin = if (turn.language == "zh") {
                            turn.romanization ?: DeviceRomanizer.mandarinPinyin(turn.text, turn.language)
                        } else null
                        pinyin?.let {
                            Text(
                                it,
                                fontSize = 13.sp,
                                lineHeight = (13 * 1.3f).sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        Text(
                            turn.text,
                            fontSize = 16.sp,
                            lineHeight = (16 * 1.35f).sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = if (pinyin != null) 3.dp else 6.dp),
                        )
                    }
                } else if (!awaiting && turn.target == "zh" && turn.translation != null) {
                    // The other person reads Chinese: their side is shown too, with pinyin over
                    // each character, even though the turn itself was spoken in English.
                    val translated = turn.translation
                    val roman = turn.translationRomanization
                        ?: translated?.let { DeviceRomanizer.mandarinPinyin(it, "zh") }
                    val ruby = if (translated != null && roman != null) {
                        PinyinRuby.rows(translated, roman) { DeviceRomanizer.usualReading(it) }
                            .takeIf(PinyinRuby::usable)
                    } else null
                    if (ruby != null) {
                        RubyPinyin(ruby)
                    } else {
                        translated?.let {
                            Text(
                                it,
                                fontSize = 16.sp,
                                lineHeight = (16 * 1.35f).sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Pinyin above each character: one column per character, wrapping like a line of text.
 * Columns without a syllable keep the same height, so the characters stay level.
 */
@Composable
private fun RubyPinyin(
    pieces: List<PinyinRuby.Piece>,
    size: Int = 16,
    charColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
    pinyinColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
    ) {
        pieces.forEach { piece ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    piece.pinyin ?: "",
                    fontSize = (size * 0.6f).sp,
                    lineHeight = (size * 0.68f).sp,
                    color = pinyinColor,
                    maxLines = 1,
                )
                Text(
                    piece.text,
                    fontSize = size.sp,
                    lineHeight = (size * 1.1f).sp,
                    color = charColor,
                )
            }
        }
    }
}

/** Nothing said yet: what to do, where the subtitles will appear. */
@Composable
private fun SubtitleEmptyState(listening: Boolean, modifier: Modifier) {
    Column(
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 32.dp),
    ) {
        Text(if (listening) "Listening" else "Paused", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            if (listening) "Speak — English appears here." else "Tap the microphone to listen.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** One list with each turn's original, its romanisation and its translation. */
@Composable
internal fun TranscriptPane(
    state: ConversationController.UiState,
    textSize: Int,
    modifier: Modifier,
    onLongPress: (Turn) -> Unit = {},
) {
    val listState = rememberLazyListState()
    val all = state.turns + listOfNotNull(state.live)
    LaunchedEffect(all.size, all.lastOrNull()?.text, all.lastOrNull()?.translation) {
        if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        reverseLayout = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = modifier,
    ) {
        val newestFirst = all.asReversed()
        items(newestFirst, key = { it.id }) { turn ->
            val isLive = turn.id < 0
            val newest = turn === newestFirst.first()
            val size = if (newest) textSize else (textSize * 0.7f).toInt()
            val color = speakerColor(turn.speaker)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .pointerInput(turn.id) {
                        detectTapGestures(onLongPress = { if (!isLive) onLongPress(turn) })
                    },
            ) {
                Box(Modifier.width(5.dp).fillMaxHeight().background(color, RoundedCornerShape(3.dp)))
                Spacer(Modifier.width(10.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val who = ConversationController.speakerLabel(turn, state.settings.mode, state.settings.myLanguage)
                        val universal = state.settings.mode == ConversationMode.UNIVERSAL
                        val label = when {
                            universal -> ""
                            turn.speaker != null -> "$who · "
                            else -> ""
                        }
                        val name = if (universal) LanguageNames.label(turn.language) else LanguageNames.native(turn.language)
                        Text(
                            label + name + if (isLive) " · speaking…" else "",
                            style = MaterialTheme.typography.labelLarge,
                            color = color,
                        )
                        // Says the translation, for the other person.
                        SpeakButton(turn, turn.target, color)
                    }
                    // Pinyin above the Chinese: generated when the turn has none stored,
                    // one syllable over each character so they can be learned together.
                    val pinyin = if (turn.language == "zh") {
                        turn.romanization ?: DeviceRomanizer.mandarinPinyin(turn.text, turn.language)
                    } else null
                    val ruby = if (pinyin != null) {
                        PinyinRuby.rows(turn.text, pinyin) { DeviceRomanizer.usualReading(it) }
                            .takeIf(PinyinRuby::usable)
                    } else null
                    if (ruby != null) {
                        RubyPinyin(ruby, size = (size * 0.8f).toInt())
                    } else {
                        pinyin?.let {
                            Text(it, fontSize = (size * 0.45f).sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            turn.text,
                            fontSize = (size * 0.8f).sp,
                            lineHeight = (size * 0.95f).sp,
                            fontStyle = if (isLive) FontStyle.Italic else FontStyle.Normal,
                        )
                    }
                    turn.romanization?.takeIf { pinyin == null }?.let {
                        Text(it, fontSize = (size * 0.45f).sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!turn.untranslatable) {
                        val translation = turn.translation
                        // Pinyin over the translation too, when the translation is Chinese:
                        // the reader may be learning it as much as reading it.
                        val roman = turn.translationRomanization
                            ?: translation?.takeIf { turn.target == "zh" }
                                ?.let { DeviceRomanizer.mandarinPinyin(it, turn.target) }
                        val ruby = if (translation != null && roman != null) {
                            PinyinRuby.rows(translation, roman) { DeviceRomanizer.usualReading(it) }
                                .takeIf(PinyinRuby::usable)
                        } else null
                        if (ruby != null) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    "→",
                                    fontSize = size.sp,
                                    fontWeight = if (newest) FontWeight.SemiBold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(bottom = (size * 0.2f).dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                RubyPinyin(
                                    ruby,
                                    size = size,
                                    charColor = MaterialTheme.colorScheme.primary,
                                    pinyinColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                )
                            }
                        } else {
                            Text(
                                "→ " + (translation ?: if (turn.translationFailed) "(not translated)" else "…"),
                                fontSize = size.sp,
                                lineHeight = (size * 1.2f).sp,
                                fontWeight = if (newest) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    turn.translationRomanization?.takeIf { it.isNotBlank() }?.let {
                        // Already drawn above the characters when the translation is Chinese.
                        if (!(turn.target == "zh" && turn.translation != null)) {
                            Text(it, fontSize = (size * 0.45f).sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Close, the two languages, the microphone, and what's still loading. */
@Composable
internal fun ControlStrip(
    state: ConversationController.UiState,
    hostState: TranslatorHost.UiState,
    levels: FloatArray,
    onToggle: () -> Unit,
    onPick: (Side) -> Unit,
    onSwap: () -> Unit,
    onSettings: () -> Unit,
    onDismissMessage: () -> Unit,
    onRetryModels: () -> Unit,
    onUseEngine: (EngineChoice) -> Unit,
    onSetLayout: (ConversationLayout) -> Unit = {},
    onToggleSpeak: () -> Unit = {},
    onHistory: () -> Unit = {},
    glasses: GlassesStatus = GlassesStatus.Off,
    onToggleGlasses: () -> Unit = {},
    onLookForGlasses: () -> Unit = {},
) {
    val settings = state.settings
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 6.dp)) {
            StatusLines(state, hostState, onDismissMessage, onRetryModels, onUseEngine, glasses, onLookForGlasses)
            val languages = @Composable { modifier: Modifier ->
                if (settings.mode == ConversationMode.UNIVERSAL) {
                    UniversalLanguageButton(modifier) { onPick(Side.THEIRS) }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier, horizontalArrangement = Arrangement.Center) {
                        LanguageButton(settings.myLanguage) { onPick(Side.MINE) }
                        IconButton(onClick = onSwap, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = "Swap languages")
                        }
                        LanguageButton(settings.theirLanguage) { onPick(Side.THEIRS) }
                    }
                }
            }
            // On a phone-width screen the languages get a row of their own above the buttons.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 440.dp
            Column {
            if (narrow) languages(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                if (narrow) {
                    Spacer(Modifier.weight(1f))
                } else {
                    Spacer(Modifier.width(8.dp))
                    languages(Modifier.weight(1f))
                }
                MicButton(
                    state.listening, levels.maxOrNull() ?: 0f, onToggle,
                    motion = rememberMotionEnabled(settings.forceAnimations),
                    hold = state.hold, refilled = state.hearing || state.live != null,
                    holdColor = stageColor(state.stage.turn, settings.myLanguage),
                )
                // Read translations aloud: on (speaker) or off (crossed out).
                IconButton(onClick = onToggleSpeak, modifier = Modifier.size(44.dp)) {
                    Icon(
                        if (settings.autoSpeak) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = if (settings.autoSpeak) "Reading translations aloud. Tap to stop." else "Not reading aloud. Tap to read translations aloud.",
                        tint = if (settings.autoSpeak) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Show the conversation on Even Realities G1 glasses; dimmed while they're not connected.
                IconButton(onClick = onToggleGlasses, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.Subtitles,
                        contentDescription = when {
                            !settings.glasses -> "Show the conversation on Even Realities G1 glasses."
                            glasses is GlassesStatus.Connected -> "Showing on the G1 glasses. Tap to stop."
                            else -> "The G1 glasses aren't connected. Tap to stop showing on them."
                        },
                        tint = when {
                            !settings.glasses -> MaterialTheme.colorScheme.onSurfaceVariant
                            glasses is GlassesStatus.Connected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        },
                    )
                }
                Spacer(Modifier.width(2.dp))
                if (state.listening && state.recordingChannels > 1) ChannelMeters(levels)
                if (narrow) Spacer(Modifier.weight(1f))
                // The conversations kept on this phone (the layout is picked in settings).
                IconButton(onClick = onHistory, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.History, contentDescription = "History")
                }
                IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.Settings, contentDescription = "Conversation settings") }
            }
            }
            }
        }
    }
}

@Composable
private fun UniversalLanguageButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            "All ${TranslateLanguage.getAllLanguages().size} languages → English",
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
private fun LanguageButton(code: String, onClick: () -> Unit) {
    Text(
        LanguageNames.native(code),
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 140.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    )
}

private val RecordingRed = Color(0xFFD32F2F)

@Composable
private fun MicButton(
    listening: Boolean, level: Float, onClick: () -> Unit,
    motion: Boolean,
    hold: ConversationController.Hold?, refilled: Boolean, holdColor: Color,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(60.dp)
            // Listening is hands-free: rings keep spreading from the button even in
            // silence, so it reads as "on and listening", not "press to talk".
            .then(if (listening) Modifier.listeningRings(RecordingRed, motion) else Modifier)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = if (listening) {
                    "Listening hands-free: just talk. Tap to pause listening."
                } else {
                    "Paused. Tap to start listening."
                }
            },
    ) {
        if (listening) {
            Box(Modifier.size(60.dp).scale(0.8f + level * 0.4f).background(RecordingRed.copy(alpha = 0.22f), CircleShape))
            Box(Modifier.size(48.dp).background(RecordingRed, CircleShape))
            Icon(Icons.Default.Mic, contentDescription = null, tint = Color.White)
            HoldRing(hold, refilled, holdColor, Modifier.size(60.dp))
        } else {
            Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape))
            Icon(Icons.Default.MicOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Two rings that keep spreading out from a listening mic and fading, drawn
 * just outside its bounds. With animations off, one steady ring instead.
 */
@Composable
private fun Modifier.listeningRings(color: Color, motion: Boolean): Modifier {
    if (!motion) {
        return drawBehind {
            drawCircle(color.copy(alpha = 0.45f), radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
        }
    }
    val phase by rememberInfiniteTransition(label = "listening").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 2000, easing = LinearEasing)),
        label = "listening-rings",
    )
    return drawBehind {
        val from = 24.dp.toPx() // the red disc's edge
        val to = size.minDimension / 2 + 5.dp.toPx() // a little past the button
        for (offset in listOf(0f, 0.5f)) {
            val t = (phase + offset) % 1f
            drawCircle(
                color.copy(alpha = 0.6f * (1f - t)),
                radius = from + (to - from) * t,
                style = Stroke(2.dp.toPx()),
            )
        }
    }
}

/** A small level bar per channel, in its speaker's colour, so you can see which mic is which. */
@Composable
private fun ChannelMeters(levels: FloatArray) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
        modifier = Modifier.height(28.dp),
    ) {
        levels.forEachIndexed { channel, level ->
            Box(Modifier.width(5.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(2.dp))) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(level.coerceIn(0.05f, 1f))
                        .background(SpeakerColors[channel % SpeakerColors.size], RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

/** What's loading or wrong, most important first; each line says what to do about it. */
@Composable
private fun StatusLines(
    state: ConversationController.UiState,
    hostState: TranslatorHost.UiState,
    onDismissMessage: () -> Unit,
    onRetry: () -> Unit,
    onUseEngine: (EngineChoice) -> Unit,
    glasses: GlassesStatus = GlassesStatus.Off,
    onLookForGlasses: () -> Unit = {},
) {
    val settings = state.settings
    val lines = buildList<@Composable () -> Unit> {
        state.message?.let { add { StatusText(it, error = true, action = "OK", onAction = onDismissMessage) } }
        when (val s = hostState.engineStatus) {
            is EngineStatus.Loading -> add {
                if (s.downloading) {
                    DownloadNotice(
                        title = "Can't translate yet — speech model downloading",
                        progress = s.progress,
                        language = LanguageNames.english(settings.theirLanguage),
                    )
                } else {
                    StatusText("Loading speech model…")
                }
            }
            is EngineStatus.Failed -> add { StatusText("Speech model failed: ${s.message}", error = true, action = "Retry", onAction = onRetry) }
            else -> {}
        }
        val engine = hostState.activeEngine
        val missing = listOf(settings.myLanguage, settings.theirLanguage).filterNot(engine::understands)
        if (missing.isNotEmpty()) {
            val recommended = EngineChoice.recommendedFor(settings.myLanguage, settings.theirLanguage, hostState.installedEngines, settings.capabilityTier)
            add {
                StatusText(
                    "${engine.shortName} doesn't understand ${missing.joinToString(" or ") { LanguageNames.english(it) }}." +
                        if (recommended in hostState.installedEngines) "" else " ${recommended.shortName} is a ${recommended.approximateSize.removeSuffix(" download")} download.",
                    error = true,
                    action = "Use ${recommended.shortName}",
                    onAction = { onUseEngine(recommended) },
                )
            }
        }
        when (val t = state.translation) {
            is Readiness.Preparing -> add {
                DownloadNotice(
                    title = "Can't translate yet — translation pack downloading",
                    progress = t.progress,
                    language = LanguageNames.english(settings.theirLanguage),
                )
            }
            is Readiness.Failed -> add { StatusText("Translation unavailable: ${t.message}", error = true, action = "Retry", onAction = onRetry) }
            else -> {}
        }
        if (state.speakerSource != SpeakerSource.CHANNEL && settings.identifyVoices) {
            when (val v = state.voiceModel) {
                is Readiness.Preparing -> add {
                    StatusText(v.progress?.let { "Downloading voice model to tell speakers apart… ${(it * 100).toInt()}%" } ?: "Loading voice model…")
                }
                is Readiness.Failed -> add { StatusText("Can't tell voices apart: ${v.message}", action = "Retry", onAction = onRetry) }
                else -> {}
            }
        }
        if (state.listening && state.channelsIdentical) {
            add { StatusText("Your mic's channels carry the same sound, so speakers are told apart by voice instead.") }
        }
        LocalSpeak.current?.let { speak ->
            speak.state.error?.let { add { StatusText(it, error = true, action = "OK", onAction = speak.onDismissError) } }
            speak.state.voices.forEach { (voice, status) ->
                if (status is SpeechOutput.VoiceStatus.Downloading) {
                    add { StatusText("Downloading ${voice.displayName} voice… ${(status.progress * 100).toInt()}% (the phone's voice speaks meanwhile)") }
                }
            }
        }
        if (settings.glasses) {
            when (val g = glasses) {
                GlassesStatus.Scanning -> add { StatusText("Looking for G1 glasses…") }
                is GlassesStatus.Connecting -> add { StatusText("Connecting to ${g.name}…") }
                GlassesStatus.NotFound -> add {
                    StatusText(
                        "No G1 glasses found: turn them on, and quit the Even Realities app.",
                        action = "Look again", onAction = onLookForGlasses,
                    )
                }
                GlassesStatus.Disconnected -> add {
                    StatusText("The G1 glasses disconnected.", action = "Look again", onAction = onLookForGlasses)
                }
                is GlassesStatus.Failed -> add {
                    StatusText("Glasses: ${g.message}", error = true, action = "Try again", onAction = onLookForGlasses)
                }
                GlassesStatus.NeedsPermission -> add {
                    StatusText("The glasses need permission to use Bluetooth.", error = true)
                }
                else -> {}
            }
        }
        if (!state.listening) add { StatusText("Paused — tap the microphone to listen.") }
    }
    lines.take(3).forEach { it() }
}

@Composable
private fun DownloadNotice(title: String, progress: Double?, language: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    title + if (progress != null) " — ${(progress * 100).toInt()}%" else "",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            Text(
                "Translation starts automatically the moment it finishes. " +
                    "One-time download — after this, $language never needs Wi-Fi or internet again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun StatusText(text: String, error: Boolean = false, action: String? = null, onAction: () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(vertical = 2.dp),
        )
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

/**
 * Long press on a message in Universal: what was it really, or keep the pair.
 * Both answers are about the same message, so they share one sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HearingSheet(
    turn: Turn,
    onPickLanguage: () -> Unit,
    onPin: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Text(
                "Heard as ${LanguageNames.label(turn.language)}",
                style = MaterialTheme.typography.titleMedium,
            )
            if (turn.text.isNotBlank()) {
                Text(
                    turn.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            HearingAction(
                title = "It was another language",
                detail = "Read this message again as the language you choose, and translate it again.",
                onClick = onPickLanguage,
            )
            if (turn.language != "en") {
                HearingAction(
                    title = "Keep this conversation in ${LanguageNames.english(turn.language)} and English",
                    detail = "From here on, both directions between the two, instead of anything into English.",
                    onClick = onPin,
                )
            }
        }
    }
}

/** One line of the long-press sheet: a title, what it does, and a whole row to tap. */
@Composable
private fun HearingAction(title: String, detail: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** Every language on-device translation offers, common ones first. */
@Composable
internal fun LanguagePickerDialog(
    title: String,
    selected: String,
    exclude: Set<String> = emptySet(),
    universalSelected: Boolean = false,
    pairSelected: Boolean = false,
    onPickUniversal: (() -> Unit)? = null,
    onPickPair: (() -> Unit)? = null,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val languages = remember(exclude) {
        val all = TranslateLanguage.getAllLanguages().toSet() - exclude
        LanguageNames.COMMON.filter { it in all } + all.filterNot { it in LanguageNames.COMMON }.sortedBy(LanguageNames::english)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.height(420.dp)) {
                if (onPickUniversal != null || onPickPair != null) {
                    item(key = "special") {
                        onPickPair?.let { pick ->
                            PickerSpecial(
                                icon = Icons.Default.SwapHoriz,
                                title = "中文 ⇄ English",
                                subtitle = "Two-way. Pinyin, tuned Chinese speech, both directions.",
                                selected = pairSelected,
                                onClick = pick,
                            )
                        }
                        onPickUniversal?.let { pick ->
                            PickerSpecial(
                                icon = Icons.Default.Public,
                                title = "All ${TranslateLanguage.getAllLanguages().size} languages",
                                subtitle = "Anything you hear, into English",
                                selected = universalSelected,
                                onClick = pick,
                            )
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }
                }
                items(languages, key = { it }) { code ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPick(code) }
                            .background(if (code == selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(LanguageNames.native(code), Modifier.weight(1f), fontWeight = if (code == selected) FontWeight.SemiBold else FontWeight.Normal)
                        Text(LanguageNames.english(code), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A picker row that chooses a whole mode (the Chinese pair, or everything into English). */
@Composable
private fun PickerSpecial(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(title, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ConversationSettingsSheet(
    conversation: ConversationController,
    state: ConversationController.UiState,
    hostState: TranslatorHost.UiState,
    micChannels: Int,
    glasses: GlassesStatus,
    onSetInput: (String?) -> Unit,
    onSetTheme: (ThemeMode) -> Unit,
    onUseEngine: (EngineChoice) -> Unit,
    onPick: (Side) -> Unit,
    onChangeModel: () -> Unit,
    onToggleGlasses: (Boolean) -> Unit,
    onLookForGlasses: () -> Unit,
    onOpenHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val settings = state.settings
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("Conversation", style = MaterialTheme.typography.titleMedium)
            HistoryRowInSettings(onOpenHistory)
            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("Text size", Modifier.weight(1f))
                IconButton(onClick = { conversation.setTextSize(settings.textSize - 4) }) { Icon(Icons.Default.Remove, "Smaller") }
                Text("${settings.textSize}", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { conversation.setTextSize(settings.textSize + 4) }) { Icon(Icons.Default.Add, "Bigger") }
            }

            SectionTitle("Layout")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ConversationLayout.entries.forEach { layout ->
                    FilterChip(selected = state.layout == layout, onClick = { conversation.setLayout(layout) }, label = { Text(layout.label) })
                }
            }
            Text(
                when (state.layout) {
                    ConversationLayout.SUBTITLE -> "English first, the original small underneath."
                    ConversationLayout.FACE_TO_FACE -> "Lay the phone between you: the far half is upside down, in their language."
                    ConversationLayout.FACE_TO_FACE_SIDEWAYS ->
                        "Lay a wide or unfolded screen between you, one at each end: their half is turned round to face them."
                    ConversationLayout.SIDE_BY_SIDE -> "One column per language, for a wide or unfolded screen you both look at."
                    ConversationLayout.TRANSCRIPT -> "Original, pronunciation and translation together, for following along yourself."
                },
                style = MaterialTheme.typography.bodySmall, color = muted,
            )

            SectionTitle("Theme")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = hostState.themeMode == mode,
                        onClick = { onSetTheme(mode) },
                        label = { Text(if (mode == ThemeMode.OLED) "Black" else mode.label) },
                    )
                }
            }
            Text(
                "System follows the phone; Black is pure #000000, for OLED screens.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )

            SectionTitle("Languages")
            if (settings.mode == ConversationMode.UNIVERSAL) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("All ${TranslateLanguage.getAllLanguages().size} languages")
                        Text("Anything you hear, into English", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                    TextButton(onClick = { onPick(Side.THEIRS) }) { Text("Change") }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("You speak", Modifier.weight(1f))
                    OutlinedButton(onClick = { onPick(Side.MINE) }) { Text(LanguageNames.english(settings.myLanguage)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("They speak", Modifier.weight(1f))
                    OutlinedButton(onClick = { onPick(Side.THEIRS) }) { Text(LanguageNames.english(settings.theirLanguage)) }
                }
                if (settings.myLanguage == "en" && settings.theirLanguage == "zh" &&
                    settings.capabilityTier == CapabilityTier.FULL &&
                    hostState.activeEngine != EngineChoice.AUTO_ASIAN
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Chinese is tuned for ${EngineChoice.AUTO_ASIAN.shortName}: it hears Mandarin and English, picked per sentence.",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        TextButton(onClick = { onUseEngine(EngineChoice.AUTO_ASIAN) }) {
                            Text(if (EngineChoice.AUTO_ASIAN in hostState.installedEngines) "Use" else "${EngineChoice.AUTO_ASIAN.sizeMb} MB")
                        }
                    }
                }
            }
            SectionTitle("Translation engine")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TranslationEngine.entries.forEach { engine ->
                    FilterChip(
                        selected = settings.translationEngine == engine,
                        onClick = { conversation.setTranslationEngine(engine) },
                        label = { Text(translationEngineLabel(engine)) },
                    )
                }
            }
            Text(
                translationEngineHint(settings.translationEngine, conversation.bergamotAvailable),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )

            val engine = hostState.activeEngine
            val recommended = if (settings.mode == ConversationMode.UNIVERSAL) {
                if (settings.capabilityTier == CapabilityTier.LITE) EngineChoice.SENSE_VOICE else EngineChoice.WHISPER_TURBO
            } else {
                EngineChoice.recommendedFor(settings.myLanguage, settings.theirLanguage, hostState.installedEngines, settings.capabilityTier)
            }
            SectionTitle("Lite mode")
            val lite = settings.capabilityTier == CapabilityTier.LITE
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Lite mode — this device's hardware",
                        color = if (lite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        if (lite) {
                            "On: runs SenseVoice — Mandarin, Cantonese, English, Japanese and Korean." +
                                if (settings.mode == ConversationMode.UNIVERSAL) " Universal mode is limited to those languages here." else ""
                        } else {
                            "Off: runs the full speech model. Turn on for a slower or low-memory device."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = lite,
                    onCheckedChange = { on -> conversation.setCapabilityTier(if (on) CapabilityTier.LITE else CapabilityTier.FULL) },
                )
            }
            SectionTitle("Speech model")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(engine.displayName)
                    Text(
                        "~${engine.sizeMb} MB · " + if (engine in hostState.installedEngines) "on this phone" else "downloads once",
                        style = MaterialTheme.typography.bodySmall, color = muted,
                    )
                }
                TextButton(onClick = onChangeModel) { Text("Change") }
            }
            if (settings.mode == ConversationMode.UNIVERSAL) {
                if (settings.capabilityTier == CapabilityTier.LITE) {
                    Text(
                        "Lite mode runs SenseVoice: Mandarin, Cantonese, English, Japanese and Korean. " +
                            "Languages beyond those need the full model.",
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                } else {
                    Text(
                        if (engine in MULTILINGUAL_ENGINES) "It hears languages from all over, not only this pair."
                        else "It only hears ${engine.languages}; ${recommended.shortName} (${recommended.approximateSize}) hears any language.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (engine in MULTILINGUAL_ENGINES) muted else MaterialTheme.colorScheme.error,
                    )
                    if (engine !in MULTILINGUAL_ENGINES) {
                        TextButton(onClick = { onUseEngine(EngineChoice.WHISPER_TURBO) }) {
                            Text("Use ${recommended.shortName} (${recommended.sizeMb} MB)")
                        }
                    }
                }
            } else {
                Text(
                    if (engine.understands(settings.myLanguage) && engine.understands(settings.theirLanguage)) "It understands both languages."
                    else "It can't hear ${listOf(settings.myLanguage, settings.theirLanguage).filterNot(engine::understands).joinToString(" or ") { LanguageNames.english(it) }}; " +
                        "${recommended.shortName} (${recommended.approximateSize}) can.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (engine.understands(settings.myLanguage) && engine.understands(settings.theirLanguage)) muted else MaterialTheme.colorScheme.error,
                )
            }

            SectionTitle("Model folder")
            ModelFolderSection()
            SectionTitle("Microphone")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = hostState.selectedInputKey == null,
                    onClick = { onSetInput(null) },
                    label = { Text("Automatic") },
                )
                hostState.inputDevices.forEach { device ->
                    FilterChip(
                        selected = hostState.selectedInputKey == device.key,
                        onClick = { onSetInput(device.key) },
                        label = { Text(device.name) },
                    )
                }
            }
            Text(
                "Automatic lets the phone pick: the built-in mic, a headset, or a USB microphone when one is " +
                    "plugged in.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )

            SectionTitle("Microphone channels")
            val maxChannels = maxOf(2, micChannels)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 4, 6, 8).filter { it <= maxChannels }.forEach { n ->
                    FilterChip(selected = settings.channels == n, onClick = { conversation.setChannels(n) }, label = { Text("$n") })
                }
            }
            Text(
                "1: one microphone; people are told apart by the sound of their voice. " +
                    "2 or more: one mic per person — e.g. a two-transmitter wireless kit in stereo mode, a " +
                    "multi-channel USB interface, or the phone's own top and bottom mics with the phone between " +
                    "you. Each channel is one speaker, and speech that leaks into the other mics is ignored. " +
                    "Recording from: " +
                    (hostState.inputDevices.firstOrNull { it.key == hostState.selectedInputKey }?.let { "${it.name}." } ?: "the phone's own choice."),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )

            SectionTitle("Thinking pause")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 3, 5, 8).forEach { seconds ->
                    FilterChip(
                        selected = settings.thinkingPause == seconds,
                        onClick = { conversation.setThinkingPause(seconds) },
                        label = { Text(if (seconds == 0) "Off" else "$seconds s") },
                    )
                }
            }
            Text(
                "When someone stops mid-sentence, their turn is held open this long (the ring round the " +
                    "microphone drains) so they can find their words; it's translated when they finish the " +
                    "sentence or the time runs out. Finished sentences are translated straight away.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )

            SectionTitle("Cover screen")
            ToggleRow(
                title = "Show their side on the cover screen",
                subtitle = "On an unfolded foldable, the outside screen shows the person opposite the conversation in " +
                    "their language, and the inside is yours. Stand the phone half open like a laptop and the " +
                    "flat half holds the controls. This phone: ${state.cover.label.replaceFirstChar { it.lowercase() }}.",
                checked = settings.coverScreen,
                onChange = conversation::setCoverScreen,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Turn its picture", Modifier.weight(1f))
                listOf(0, 1, 2, 3).forEach { turns ->
                    FilterChip(
                        selected = settings.coverRotation == turns,
                        onClick = { conversation.setCoverRotation(turns) },
                        label = { Text("${turns * 90}°") },
                    )
                }
            }

            SectionTitle("Even Realities G1 glasses")
            ToggleRow(
                title = "Show the conversation on the glasses",
                subtitle = when (val g = glasses) {
                    is GlassesStatus.Connected ->
                        "Connected to ${g.name}${g.battery?.let { " · $it%" } ?: ""}. The glasses show five lines of 40 characters, " +
                            "newest at the bottom; the phone keeps its own screen."
                    GlassesStatus.Scanning -> "Looking for the glasses…"
                    is GlassesStatus.Connecting -> "Connecting to ${g.name}…"
                    GlassesStatus.NotFound -> "Not found: turn them on, and quit the Even Realities app (it holds the connection)."
                    GlassesStatus.Disconnected -> "The glasses disconnected. Turn them on again."
                    is GlassesStatus.Failed -> "Couldn't reach them: ${g.message}"
                    GlassesStatus.NeedsPermission -> "Bluetooth permission is needed to find them."
                    else -> "Five lines of 40 characters: the newest words at the bottom, older ones scrolling off the top."
                },
                checked = settings.glasses,
                onChange = onToggleGlasses,
            )
            if (settings.glasses) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    GlassesScope.entries.forEach { scope ->
                        FilterChip(
                            selected = settings.glassesScope == scope,
                            onClick = { conversation.setGlassesScope(scope) },
                            label = { Text(scope.label) },
                        )
                    }
                }
                Text(settings.glassesScope.description, style = MaterialTheme.typography.bodySmall, color = muted)
                GlassesPreview(state)
                when (glasses) {
                    GlassesStatus.NotFound, GlassesStatus.Disconnected, GlassesStatus.NeedsPermission -> {
                        TextButton(onClick = onLookForGlasses) { Text("Look for the glasses again") }
                    }
                    is GlassesStatus.Failed -> TextButton(onClick = onLookForGlasses) { Text("Try again") }
                    else -> {}
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            ToggleRow(
                title = "Tell voices apart",
                subtitle = "With one channel, recognise who is speaking by their voice and number them Speaker 1, 2… " +
                    "Downloads a ${com.voicepad.app.conversation.SpeakerEmbedder.SIZE_LABEL} voice model once; runs on the phone. " +
                    "Off: turns are labelled by language.",
                checked = settings.identifyVoices,
                onChange = conversation::setIdentifyVoices,
            )
            SpeechSettings(conversation, settings)
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            val systemAnimations = rememberSystemAnimationsOn()
            ToggleRow(
                title = "Animate even when the phone's animations are off",
                subtitle = (if (systemAnimations) "The phone's animations are on, so the stage animates already. "
                else "The phone's animations are off right now (often power saving), so the glow, the flickering " +
                    "text while a translation is on its way and the thinking dots are switched off. ") +
                    "Turn this on to show them anyway.",
                checked = settings.forceAnimations,
                onChange = conversation::setForceAnimations,
            )
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            ToggleRow(
                title = "Open when the phone is unfolded",
                subtitle = "On a foldable, unfolding the phone starts listening again; folding it pauses.",
                checked = settings.openOnUnfold,
                onChange = conversation::setOpenOnUnfold,
            )
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(
                "Listening carries on with the app in the background or the phone locked: a Conversation " +
                    "notification stays in the status bar, with Pause and Leave. Leaving conversation mode stops it.",
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            TextButton(onClick = { conversation.clearTurns(); onDismiss() }) { Text("Clear the screen") }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.titleSmall)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = muted)
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** Archive names the app knows how to unpack, for listing what the folder holds. */
private val MODEL_ARCHIVE_NAMES: List<String> =
    EngineChoice.entries.flatMap { it.components }.map { it.archive }.filter { it.isNotEmpty() }.distinct()

private val VOICE_ARCHIVE_NAMES: List<String> = LocalVoice.entries.map { it.archive }

/** What the folder holds under [top]: whole models, and raw .tar.bz2 files it will unpack. */
private suspend fun folderContents(folder: ModelFolder, top: String, candidates: List<String>): List<String> {
    val dirs = folder.listDirs(top)
    val raws = folder.rawArchives(top, candidates).filterNot { it in dirs }
    return dirs.map { "$it (unpacked)" } + raws.map { "$it.tar.bz2 (will be unpacked)" }
}

/**
 * The optional model folder: chosen here, and filled from a computer when the
 * download site can't be reached. A .tar.bz2 copied into it is unpacked by
 * the app in place of a download.
 */
@Composable
private fun ModelFolderSection() {
    val context = LocalContext.current
    val folder = remember { ModelFolder.get(context) }
    val state by folder.state.collectAsStateWithLifecycle()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) folder.choose(tree)
    }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var voices by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(state.folderName, state.busy != null, state.error) {
        if (state.folderName == null || state.unavailable) {
            models = emptyList()
            voices = emptyList()
        } else {
            models = folderContents(folder, ModelArchivePaths.MODELS, MODEL_ARCHIVE_NAMES)
            voices = folderContents(folder, ModelArchivePaths.VOICES, VOICE_ARCHIVE_NAMES)
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(state.folderName ?: "Not set")
            Text(
                when {
                    state.unavailable -> "The folder can't be reached now. Choose it again."
                    state.busy != null -> state.busy.orEmpty()
                    state.folderName != null -> "Downloads are copied here, and anything put here is unpacked instead of downloaded."
                    else -> "Optional: a folder that keeps the models outside the app, so they survive a reinstall."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (state.unavailable) MaterialTheme.colorScheme.error else muted,
            )
        }
        TextButton(onClick = { pickFolder.launch(null) }) { Text(if (state.folderName == null) "Choose" else "Change") }
    }
    if (state.folderName != null && !state.unavailable) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = folder::writeReadme) { Text("Write README") }
            TextButton(onClick = folder::forget) { Text("Forget") }
        }
        Text(
            "Copy the .tar.bz2 files listed in the folder's README into it: the app will unpack them instead of downloading.",
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        if (models.isEmpty() && voices.isEmpty()) {
            Text("Nothing recognised in the folder yet.", style = MaterialTheme.typography.bodySmall, color = muted)
        } else {
            models.forEach { Text("Models: $it", style = MaterialTheme.typography.bodySmall, color = muted) }
            voices.forEach { Text("Voices: $it", style = MaterialTheme.typography.bodySmall, color = muted) }
        }
    }
    state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
}

/** Plain labels for the three translation engines. */
private fun translationEngineLabel(engine: TranslationEngine): String = when (engine) {
    TranslationEngine.AUTO -> "Auto"
    TranslationEngine.BERGAMOT -> "Offline (Bergamot)"
    TranslationEngine.MLKIT -> "Google ML Kit"
}

private fun translationEngineHint(engine: TranslationEngine, bergamotAvailable: Boolean): String = when (engine) {
    TranslationEngine.AUTO ->
        "Chinese ↔ English uses Google ML Kit, falling back to the fully-offline Bergamot engine when Google isn't available."
    TranslationEngine.MLKIT ->
        "Google ML Kit only: each language pair downloads a small pack the first time it's used."
    TranslationEngine.BERGAMOT ->
        if (bergamotAvailable) "Chinese ↔ English translates fully offline with Bergamot; other languages still use Google ML Kit."
        else "Offline Chinese ↔ English isn't bundled on this phone, so Chinese still uses Google ML Kit."
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Reading aloud: automatically, and which voices. */
@Composable
private fun SpeechSettings(conversation: ConversationController, settings: ConversationController.Settings) {
    val speech by conversation.speech.state.collectAsStateWithLifecycle()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ToggleRow(
        title = "Read translations aloud",
        subtitle = "Says each translation once its speaker pauses. The microphone ignores the phone's own voice " +
            "meanwhile, so speak after it finishes. Tap the speaker icon on any turn to hear it again.",
        checked = settings.autoSpeak,
        onChange = conversation::setAutoSpeak,
    )
    ToggleRow(
        title = "Use on-device voices",
        subtitle = "Kitten for English and MeloTTS for Mandarin and Cantonese, run on the phone and downloaded the first time " +
            "they're needed. Other languages, and English words Kitten doesn't know, use the phone's own voice. " +
            "Every clip is kept, so replaying is instant.",
        checked = speech.useLocalVoices,
        onChange = conversation.speech::setUseLocalVoices,
    )
    if (speech.useLocalVoices) {
        LocalVoice.entries.forEach { voice ->
            val status = speech.voices[voice]
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp)) {
                Text("${voice.displayName} · ${voice.sizeLabel}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                when (status) {
                    SpeechOutput.VoiceStatus.Ready -> Text("Ready", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    is SpeechOutput.VoiceStatus.Downloading -> Text("${(status.progress * 100).toInt()}%", color = muted, style = MaterialTheme.typography.bodySmall)
                    else -> TextButton(onClick = { conversation.speech.download(voice) }) {
                        Text(if (status is SpeechOutput.VoiceStatus.Failed) "Retry download" else "Download")
                    }
                }
            }
        }
    }
}

/**
 * What the glasses are showing, as the settings sheet draws it: the five
 * 40-column lines, in the waveguide's green on black. It's the same page the
 * glasses get, so the display's limits are visible while choosing.
 */
@Composable
internal fun GlassesPreview(state: ConversationController.UiState, modifier: Modifier = Modifier) {
    val settings = state.settings
    val page = remember(state.stage, settings.myLanguage, settings.theirLanguage, settings.glassesScope, state.listening) {
        GlassesScreen.of(state.stage, settings.myLanguage, settings.theirLanguage, settings.glassesScope, state.listening)
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0A120B))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        page.forEach { line ->
            Text(
                line.ifEmpty { " " },
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 13.sp,
                color = Color(0xFF7EF29A),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
