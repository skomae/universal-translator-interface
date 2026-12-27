package com.voicepad.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.voicepad.app.update.UpdateChecker
import com.voicepad.app.update.UpdateDialogs
import com.voicepad.app.update.rememberUpdateController
import com.voicepad.app.R
import com.voicepad.app.TranslatorHost
import com.voicepad.app.TranslatorHost.EngineStatus
import com.voicepad.app.WidgetMode
import com.voicepad.app.conversation.ConversationController
import com.voicepad.app.conversation.ConversationController.Readiness
import com.voicepad.app.conversation.ConversationLayout
import com.voicepad.app.conversation.ConversationMode
import com.voicepad.app.bump.BumpSession
import com.voicepad.app.conversation.LanguageNames
import com.voicepad.app.conversation.MicNotice
import com.voicepad.app.conversation.MicNotices
import com.voicepad.app.conversation.PinyinRuby
import com.voicepad.app.conversation.SpeakerRef
import com.voicepad.app.conversation.SpeakerSource
import com.voicepad.app.conversation.Stage
import com.voicepad.app.conversation.Turn
import com.voicepad.app.data.AudioRetention
import com.voicepad.app.data.NoteRetention
import com.voicepad.app.data.NoteStore
import com.voicepad.app.glasses.GlassesController
import com.voicepad.app.glasses.GlassesScope
import com.voicepad.app.glasses.GlassesScreen
import com.voicepad.app.glasses.GlassesStatus
import com.voicepad.app.transcription.DeviceRomanizer
import com.voicepad.app.transcription.InstallSource
import com.voicepad.app.transcription.ModelArchivePaths
import com.voicepad.app.transcription.ModelFolder
import com.voicepad.app.transcription.NpuSettings
import com.voicepad.app.transcription.TranslationEngine
import com.voicepad.app.transcription.CapabilityTier
import com.voicepad.app.transcription.EngineChoice
import com.voicepad.app.transcription.LanguageTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var showBump by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showTripCheck by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Side?>(null) }
    // Universal only: a long press on a message asks what it really was, or pins the pair.
    var hearing by remember { mutableStateOf<Turn?>(null) }
    var relabeling by remember { mutableStateOf<Turn?>(null) }
    val context = LocalContext.current
    // GitHub releases: a quiet daily look, an offer when something newer exists.
    val updater = rememberUpdateController()
    LaunchedEffect(Unit) { updater.checkAutomatically() }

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
    BackHandler(enabled = state.listening && !showHistory && !showTripCheck) { conversation.toggleListening() }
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
    val coverActive = state.cover == ConversationController.Cover.ACTIVE || state.theirsOnSecondScreen
    val controls: @Composable () -> Unit = {
        // A live two-phone room says so above the strip — the code, whether the other
        // phone is there, and the way out of it.
        if (state.bumpMode && state.bump.phase != BumpSession.Phase.IDLE && state.bump.phase != BumpSession.Phase.CLOSED) {
            BumpStrip(
                state = state.bump,
                onOpen = { conversation.openBumpDialog(); showBump = true },
                onStop = conversation::stopBump,
                onCancel = conversation::cancelBump,
            )
        }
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
                Toast.makeText(
                    context,
                    context.getString(if (on) R.string.toast_speak_on else R.string.toast_speak_off),
                    Toast.LENGTH_SHORT,
                ).show()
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
                        onLongPress = { hearing = it },
                        // In bump mode the reader is whoever is wearing this phone, not an
                        // English reader: the big line is their own language.
                        readerLanguage = if (settings.mode == ConversationMode.BUMP) settings.myLanguage else null,
                    )
                    HoldBar(state.hold, Modifier.fillMaxWidth())
                    controls()
                }
                ConversationLayout.TRANSCRIPT -> {
                    TranscriptPane(
                        state,
                        settings.textSize,
                        Modifier.weight(1f).fillMaxWidth(),
                        onLongPress = { hearing = it },
                    )
                    HoldBar(state.hold, Modifier.fillMaxWidth())
                    controls()
                }
            }
        }
        // Full-screen over the conversation, so the strip's History button always lands here.
        if (showHistory) HistoryScreen(host.store, host.pins, onClose = { showHistory = false }, onSay = conversation::say)
        if (showTripCheck) TripCheckScreen(conversation.tripCheck, host, onClose = { showTripCheck = false })
    }
    }

    picking?.let { side ->
        LanguagePickerDialog(
            title = stringResource(if (side == Side.MINE) R.string.label_you_speak else R.string.label_they_speak),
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
                when {
                    // In bump mode this is the language this phone listens for and speaks.
                    side == Side.MINE && settings.mode == ConversationMode.BUMP -> conversation.setMyLanguage(code)
                    side == Side.MINE -> conversation.chooseLanguage(code, settings.theirLanguage)
                    else -> conversation.chooseLanguage(settings.myLanguage, code)
                }
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
    hearing?.let { turn ->
        HearingSheet(
            turn = turn,
            universal = settings.mode == ConversationMode.UNIVERSAL,
            phrasePinned = conversation.isPinned(turn),
            onTogglePhrase = {
                val now = conversation.togglePin(turn)
                Toast.makeText(context, if (now) R.string.toast_pinned else R.string.toast_unpinned, Toast.LENGTH_SHORT).show()
                hearing = null
            },
            onPickLanguage = { relabeling = turn; hearing = null },
            onPin = { conversation.pinLanguage(turn.language); hearing = null },
            onDismiss = { hearing = null },
        )
    }
    relabeling?.let { turn ->
        LanguagePickerDialog(
            title = stringResource(R.string.picker_what_was_it),
            selected = turn.language,
            onPick = { code -> conversation.retranslateAs(turn.id, code); relabeling = null },
            onDismiss = { relabeling = null },
        )
    }
    if (showSettings) {
        ConversationSettingsSheet(
            conversation, state, hostState, host.conversationMicChannels(), glassesState,
            store = host.store,
            onSetInput = host::setInput,
            onSetTheme = host::setTheme,
            onUseEngine = host::setEngineChoice,
            onPick = { picking = it },
            onChangeModel = { showModels = true },
            onToggleGlasses = setGlasses,
            onLookForGlasses = lookForGlasses,
            onOpenHistory = { showSettings = false; showHistory = true },
            onOpenTripCheck = { showSettings = false; showTripCheck = true },
            onSetNpu = host::setNpuEnabled,
            // Opening the two-phone sheet is the start: it joins the wait pool as it appears.
            onPairPhone = { showSettings = false; conversation.openBumpDialog(); showBump = true },
            onCheckUpdates = updater::checkManually,
            onDismiss = { showSettings = false },
        )
    }
    if (showBump) {
        BumpSheet(
            state = state.bump,
            myLanguage = settings.myLanguage,
            onPickLanguage = conversation::setMyLanguage,
            // Waiting again after a failure or a peer leaving, on the user's tap.
            onRetry = { conversation.retryBump() },
            onStop = { conversation.stopBump(); showBump = false },
            onDismiss = { conversation.dismissBumpDialog(); showBump = false },
        )
    }
    UpdateDialogs(updater)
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

/** One line on what the NPU is doing, under its switch in settings. */
@Composable
private fun npuStatusText(status: TranslatorHost.NpuStatus): String = when (status) {
    TranslatorHost.NpuStatus.Unsupported, TranslatorHost.NpuStatus.Off -> stringResource(R.string.npu_off)
    TranslatorHost.NpuStatus.NotDownloaded -> stringResource(R.string.npu_not_downloaded)
    is TranslatorHost.NpuStatus.Downloading -> stringResource(R.string.npu_downloading, (status.progress * 100).toInt())
    TranslatorHost.NpuStatus.Loading -> stringResource(R.string.npu_loading)
    TranslatorHost.NpuStatus.Ready -> stringResource(R.string.npu_ready)
    TranslatorHost.NpuStatus.HeldBack -> stringResource(R.string.npu_held_back)
    is TranslatorHost.NpuStatus.Failed -> status.message
}

/**
 * The opt-in NPU final pass. A live switch only where the gate passed; on any
 * other phone the same trip-check reason replaces the dead switch.
 */
@Composable
private fun NpuSection(hostState: TranslatorHost.UiState, onSetNpu: (Boolean) -> Unit) {
    val probe = hostState.npuGate ?: return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (probe.gate) {
        NpuSettings.Gate.Supported -> {
            ToggleRow(
                title = stringResource(R.string.settings_npu),
                subtitle = npuStatusText(hostState.npu),
                checked = hostState.npuEnabled,
                onChange = onSetNpu,
            )
            Text(
                stringResource(R.string.settings_npu_hint),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        NpuSettings.Gate.ChipUnsupported, NpuSettings.Gate.ProbeFailed -> {
            val reason = when (probe.gate) {
                NpuSettings.Gate.ChipUnsupported ->
                    stringResource(R.string.trip_npu_chip_unsupported, probe.chip ?: "unknown")
                else ->
                    stringResource(R.string.trip_npu_probe_failed, probe.chip ?: "unknown", probe.arch)
            }
            Column(Modifier.padding(vertical = 6.dp)) {
                Text(stringResource(R.string.settings_npu))
                Text(reason, style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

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
                contentDescription = stringResource(if (active) R.string.cd_stop else R.string.cd_say_it),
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
    val coverActive = state.cover == ConversationController.Cover.ACTIVE || state.theirsOnSecondScreen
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
    if (state.cover != ConversationController.Cover.ACTIVE && !state.theirsOnSecondScreen) return
    val stage = state.stage
    val turn = stage.turn
    val showing = when {
        turn == null -> stringResource(R.string.their_screen_waiting)
        turn.language == state.settings.theirLanguage ->
            if (stage.phase == Stage.Phase.SPEAKING) stringResource(R.string.their_screen_own_speaking)
            else stringResource(R.string.their_screen_own)
        else -> when (stage.phase) {
            Stage.Phase.SPEAKING -> stringResource(R.string.their_screen_translating)
            Stage.Phase.HOLDING -> stringResource(R.string.their_screen_holding)
            Stage.Phase.WORKING -> stringResource(R.string.their_screen_working)
            else -> stringResource(R.string.their_screen_translation)
        }
    }
    Text(
        stringResource(R.string.their_screen_line, showing),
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
 * The second screen of a dual-screen handheld (the AYN Thor's lower one):
 * their language turned to face them (tabletop, book), or the whole
 * conversation upright for you (transcript).
 */
@Composable
fun SecondScreenStage(conversation: ConversationController, modifier: Modifier = Modifier) {
    val state by conversation.state.collectAsStateWithLifecycle()
    var levels by remember { mutableStateOf(FloatArray(1)) }
    LaunchedEffect(state.listening) {
        while (state.listening) {
            levels = conversation.channelLevels
            delay(80)
        }
        levels = FloatArray(1)
    }
    val settings = state.settings
    val turns = (settings.secondScreen.quarterTurns + settings.secondRotation).mod(4)
    // On two phones there is no "their language" panel to fill — every turn arrives with
    // the language it was spoken in — so the transcript is the only honest thing to show.
    val layout = if (settings.mode == ConversationMode.BUMP) {
        com.voicepad.app.conversation.SecondScreenLayout.TRANSCRIPT
    } else {
        settings.secondScreen
    }
    when (layout) {
        com.voicepad.app.conversation.SecondScreenLayout.TRANSCRIPT ->
            TranscriptPane(state, (settings.textSize * 0.6f).toInt().coerceAtLeast(16), modifier.quarterTurns(turns))
        else -> StagePane(
            settings.theirLanguage, state, settings.textSize, { levels.maxOrNull() ?: 0f },
            modifier.quarterTurns(turns),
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
internal fun SubtitlePane(
    state: ConversationController.UiState,
    modifier: Modifier,
    onLongPress: (Turn) -> Unit = {},
    /** Whose language the big line is in; null means English, the reader this feed was built for. */
    readerLanguage: String? = null,
) {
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
    val you = stringResource(R.string.subtitle_you)
    val them = stringResource(R.string.subtitle_them)
    Box(modifier) {
    LazyColumn(
        state = listState,
        // Newest first in the list, laid out from the bottom up.
        reverseLayout = true,
        contentPadding = PaddingValues(start = 20.dp, top = 0.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        val newestFirst = all.asReversed()
        itemsIndexed(newestFirst, key = { _, turn -> turn.id }) { index, turn ->
            // The turn below this one in the feed: the utterance before it.
            val below = newestFirst.getOrNull(index + 1)
            val who = subtitleWho(turn, settings, you, them)
            SubtitleTurn(
                turn = turn,
                textSize = settings.textSize,
                label = who.takeIf { below == null || subtitleWho(below, settings, you, them) != who },
                readerLanguage = readerLanguage,
                onLongPress = { onLongPress(turn) },
            )
        }
    }
    JumpToLatest(listState, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

/** Who is speaking, in the subtitle feed's plain words: never "Speaker 1/2". */
private fun subtitleWho(turn: Turn, settings: ConversationController.Settings, you: String, them: String): String = when {
    // Universal has no fixed pair, and in bump mode "you" and "them" depend on which
    // phone is holding the screen: each turn says what language it is instead.
    settings.mode == ConversationMode.UNIVERSAL || settings.mode == ConversationMode.BUMP -> LanguageNames.label(turn.language)
    turn.language == settings.myLanguage -> you
    turn.language == settings.theirLanguage -> them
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
private fun SubtitleTurn(
    turn: Turn,
    textSize: Int,
    label: String?,
    onLongPress: () -> Unit = {},
    readerLanguage: String? = null,
) {
    val accent = if (turn.speaker != null) speakerColor(turn.speaker) else MaterialTheme.colorScheme.primary
    val english = turn.textIn(readerLanguage ?: "en")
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
        Text(
            if (listening) stringResource(R.string.empty_listening) else stringResource(R.string.empty_paused),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (listening) stringResource(R.string.empty_speak) else stringResource(R.string.empty_tap_mic),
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
    Box(modifier) {
    LazyColumn(
        state = listState,
        reverseLayout = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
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
                        // Universal and bump mode both name a turn by its language, never by a side.
                        val byLanguage = state.settings.mode == ConversationMode.UNIVERSAL ||
                            state.settings.mode == ConversationMode.BUMP
                        val label = when {
                            byLanguage -> ""
                            turn.speaker != null -> "$who · "
                            else -> ""
                        }
                        val name = if (byLanguage) LanguageNames.label(turn.language) else LanguageNames.native(turn.language)
                        Text(
                            label + name + if (isLive) stringResource(R.string.suffix_speaking) else "",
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
                                "→ " + (translation ?: if (turn.translationFailed) stringResource(R.string.transcript_not_translated) else "…"),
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
    JumpToLatest(listState, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

/** A small floating pill, shown when the reader is scrolled back from the newest turn: tap it to fall back down to the live conversation. */
@Composable
internal fun JumpToLatest(listState: LazyListState, modifier: Modifier = Modifier) {
    if (listState.firstVisibleItemIndex <= 1) return
    val scope = rememberCoroutineScope()
    Surface(
        onClick = { scope.launch { listState.animateScrollToItem(0) } },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f),
        tonalElevation = 3.dp,
        modifier = modifier.size(40.dp),
    ) {
        Icon(
            Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(R.string.jump_to_latest),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(9.dp),
        )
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
                } else if (settings.mode == ConversationMode.BUMP) {
                    // Each phone declares its own language and is told the other's: there's
                    // no swapping a pair that lives on two phones.
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier, horizontalArrangement = Arrangement.Center) {
                        LanguageButton(settings.myLanguage) { onPick(Side.MINE) }
                        Text(
                            "· ${LanguageNames.native(settings.theirLanguage)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 6.dp, end = 8.dp),
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier, horizontalArrangement = Arrangement.Center) {
                        LanguageButton(settings.myLanguage) { onPick(Side.MINE) }
                        IconButton(onClick = onSwap, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = stringResource(R.string.cd_swap_languages))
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
                // Read translations aloud: on (speaker) or off (crossed out). Nothing to
                // switch on two phones, where the other phone's turns are always read out.
                if (settings.mode != ConversationMode.BUMP) IconButton(onClick = onToggleSpeak, modifier = Modifier.size(44.dp)) {
                    Icon(
                        if (settings.autoSpeak) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = stringResource(if (settings.autoSpeak) R.string.cd_speak_on else R.string.cd_speak_off),
                        tint = if (settings.autoSpeak) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Show the conversation on Even Realities G1 glasses; dimmed while they're not
                // connected. Hidden entirely unless mirroring is switched on in settings, so the
                // app looks and behaves as if the glasses didn't exist for everyone without one.
                if (settings.glasses) IconButton(onClick = onToggleGlasses, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.Subtitles,
                        contentDescription = when {
                            !settings.glasses -> stringResource(R.string.cd_glasses_on)
                            glasses is GlassesStatus.Connected -> stringResource(R.string.cd_glasses_connected)
                            else -> stringResource(R.string.cd_glasses_off)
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
                    Icon(Icons.Default.History, contentDescription = stringResource(R.string.cd_history))
                }
                IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.cd_settings))
                }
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
            stringResource(R.string.universal_languages_to_english, TranslateLanguage.getAllLanguages().size),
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

/** "Something about the microphone": the capsule's no-audio amber, one shade for the whole app. */
private val MicAmber = Color(0xFFFFC107)

@Composable
private fun MicButton(
    listening: Boolean, level: Float, onClick: () -> Unit,
    motion: Boolean,
    hold: ConversationController.Hold?, refilled: Boolean, holdColor: Color,
) {
    val listeningDesc = stringResource(R.string.cd_mic_listening)
    val pausedDesc = stringResource(R.string.cd_mic_paused)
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
                contentDescription = if (listening) listeningDesc else pausedDesc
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
        state.message?.let {
            add { StatusText(it, error = true, action = stringResource(R.string.action_ok), onAction = onDismissMessage) }
        }
        // The microphone is someone else's right now, or a stalled stream was just
        // rebuilt: the room is not quiet, and the metres are dead for a reason worth
        // saying. Amber, not error red — the recording carries on and nothing in the
        // app stops or pauses over it.
        MicNotices.of(state.listening, state.micBusy, state.micRestarted)?.let { notice ->
            add {
                StatusText(
                    stringResource(
                        when (notice) {
                            MicNotice.BUSY -> R.string.status_mic_busy
                            MicNotice.RESTARTED -> R.string.status_mic_restarting
                        }
                    ),
                    warning = true,
                )
            }
        }
        // Right after the message, and ahead of everything else: a quiet room
        // and a recogniser twenty seconds behind look the same on screen
        // otherwise, and this is the one thing the three-line limit must not
        // truncate away. See com.voicepad.app.data.Backlog.
        if (state.listening && state.behindSeconds > 0) {
            add { StatusText(stringResource(R.string.status_behind, state.behindSeconds)) }
        }
        when (val s = hostState.engineStatus) {
            is EngineStatus.Loading -> add {
                if (s.downloading) {
                    DownloadNotice(
                        // The release APK bundles the models: unpacking one is
                        // not a download, and saying so avoids scaring people
                        // with a size that isn't crossing the network.
                        title = stringResource(
                            if (s.source == InstallSource.LOCAL) R.string.notice_speech_installing
                            else R.string.notice_speech_downloading,
                        ),
                        progress = s.progress,
                        language = LanguageNames.english(settings.theirLanguage),
                    )
                } else {
                    StatusText(stringResource(R.string.status_loading_speech_model))
                }
            }
            is EngineStatus.Failed -> add {
                StatusText(
                    stringResource(R.string.status_speech_model_failed, s.message),
                    error = true,
                    action = stringResource(R.string.action_retry),
                    onAction = onRetry,
                )
            }
            else -> {}
        }
        val engine = hostState.activeEngine
        val missing = listOf(settings.myLanguage, settings.theirLanguage).filterNot(engine::understands)
        if (missing.isNotEmpty()) {
            val recommended = EngineChoice.recommendedFor(settings.myLanguage, settings.theirLanguage, hostState.installedEngines, settings.capabilityTier)
            add {
                StatusText(
                    stringResource(
                        R.string.status_engine_missing,
                        engine.shortName,
                        missing.joinToString(" or ") { LanguageNames.english(it) },
                    ) +
                        if (recommended in hostState.installedEngines) ""
                        else stringResource(
                            R.string.status_engine_missing_hint,
                            recommended.shortName,
                            recommended.approximateSize.removeSuffix(" download"),
                        ),
                    error = true,
                    action = stringResource(R.string.action_use_model, recommended.shortName),
                    onAction = { onUseEngine(recommended) },
                )
            }
        }
        when (val t = state.translation) {
            is Readiness.Preparing -> add {
                DownloadNotice(
                    title = stringResource(R.string.notice_translation_downloading),
                    progress = t.progress,
                    language = LanguageNames.english(settings.theirLanguage),
                )
            }
            is Readiness.Failed -> add {
                StatusText(
                    stringResource(R.string.status_translation_unavailable, t.message),
                    error = true,
                    action = stringResource(R.string.action_retry),
                    onAction = onRetry,
                )
            }
            else -> {}
        }
        if (state.speakerSource != SpeakerSource.CHANNEL && settings.identifyVoices) {
            when (val v = state.voiceModel) {
                is Readiness.Preparing -> add {
                    StatusText(
                        v.progress?.let {
                            stringResource(
                                if (v.source == InstallSource.LOCAL) R.string.status_voice_model_installing
                                else if (state.voiceModelDamaged) R.string.status_voice_model_damaged
                                else R.string.status_voice_model_downloading,
                                (it * 100).toInt(),
                            )
                        } ?: stringResource(R.string.status_loading_voice_model),
                    )
                }
                is Readiness.Failed -> add {
                    StatusText(
                        stringResource(R.string.status_voice_model_failed, v.message),
                        action = stringResource(R.string.action_retry),
                        onAction = onRetry,
                    )
                }
                else -> {}
            }
        }
        if (state.listening && state.channelsIdentical) {
            add { StatusText(stringResource(R.string.status_channels_identical)) }
        }
        LocalSpeak.current?.let { speak ->
            speak.state.error?.let {
                add { StatusText(it, error = true, action = stringResource(R.string.action_ok), onAction = speak.onDismissError) }
            }
            speak.state.voices.forEach { (voice, status) ->
                if (status is SpeechOutput.VoiceStatus.Downloading) {
                    add {
                        StatusText(
                            stringResource(
                                if (status.source == InstallSource.LOCAL) R.string.status_voice_installing
                                else R.string.status_voice_downloading,
                                voice.displayName,
                                (status.progress * 100).toInt(),
                            ),
                        )
                    }
                }
            }
        }
        if (settings.glasses) {
            when (val g = glasses) {
                GlassesStatus.Scanning -> add { StatusText(stringResource(R.string.status_glasses_scanning)) }
                is GlassesStatus.Connecting -> add { StatusText(stringResource(R.string.status_glasses_connecting, g.name)) }
                GlassesStatus.NotFound -> add {
                    StatusText(
                        stringResource(R.string.status_glasses_not_found),
                        action = stringResource(R.string.action_look_again), onAction = onLookForGlasses,
                    )
                }
                GlassesStatus.Disconnected -> add {
                    StatusText(
                        stringResource(R.string.status_glasses_disconnected),
                        action = stringResource(R.string.action_look_again), onAction = onLookForGlasses,
                    )
                }
                is GlassesStatus.Failed -> add {
                    StatusText(
                        stringResource(R.string.status_glasses_failed, g.message),
                        error = true, action = stringResource(R.string.action_try_again), onAction = onLookForGlasses,
                    )
                }
                GlassesStatus.NeedsPermission -> add {
                    StatusText(stringResource(R.string.status_glasses_permission), error = true)
                }
                else -> {}
            }
        }
        if (!state.listening) add { StatusText(stringResource(R.string.status_paused)) }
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
                    title + if (progress != null) stringResource(R.string.notice_progress_suffix, (progress * 100).toInt()) else "",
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
                stringResource(R.string.notice_download_body, language),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun StatusText(text: String, error: Boolean = false, action: String? = null, onAction: () -> Unit = {}, warning: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = when {
                error -> MaterialTheme.colorScheme.error
                warning -> MicAmber
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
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
    universal: Boolean,
    phrasePinned: Boolean,
    onTogglePhrase: () -> Unit,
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
                stringResource(R.string.hearing_heard_as, LanguageNames.label(turn.language)),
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
                title = stringResource(if (phrasePinned) R.string.hearing_unpin_phrase else R.string.hearing_pin_phrase),
                detail = stringResource(if (phrasePinned) R.string.hearing_unpin_phrase_detail else R.string.hearing_pin_phrase_detail),
                onClick = onTogglePhrase,
            )
            // Telling it what language it really was only applies where any language can be heard.
            if (universal) HearingAction(
                title = stringResource(R.string.hearing_other_language),
                detail = stringResource(R.string.hearing_other_language_detail),
                onClick = onPickLanguage,
            )
            if (universal && turn.language != "en") {
                HearingAction(
                    title = stringResource(R.string.hearing_pin_pair, LanguageNames.english(turn.language)),
                    detail = stringResource(R.string.hearing_pin_pair_detail),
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
                                title = stringResource(R.string.picker_pair_title),
                                subtitle = stringResource(R.string.picker_pair_subtitle),
                                selected = pairSelected,
                                onClick = pick,
                            )
                        }
                        onPickUniversal?.let { pick ->
                            PickerSpecial(
                                icon = Icons.Default.Public,
                                title = stringResource(R.string.picker_all_languages, TranslateLanguage.getAllLanguages().size),
                                subtitle = stringResource(R.string.picker_universal_subtitle),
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
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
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
    store: NoteStore,
    onSetInput: (String?) -> Unit,
    onSetTheme: (ThemeMode) -> Unit,
    onUseEngine: (EngineChoice) -> Unit,
    onPick: (Side) -> Unit,
    onChangeModel: () -> Unit,
    onToggleGlasses: (Boolean) -> Unit,
    onLookForGlasses: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenTripCheck: () -> Unit,
    onSetNpu: (Boolean) -> Unit,
    onPairPhone: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDismiss: () -> Unit,
) {
    val settings = state.settings
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleMedium)
            // First, because travelling without a network depends on it.
            TripCheckRowInSettings(conversation.tripCheck, onOpenTripCheck)

            // region Listening & language
            SectionTitle(stringResource(R.string.settings_section_listening))
            LanguagesSection(settings, hostState, onPick, onUseEngine)
            BumpSection(conversation, state, onPairPhone)
            EngineSection(conversation, settings)
            MicrophoneSection(hostState, settings, micChannels, onSetInput, conversation)
            ThinkingPauseSection(conversation, settings)
            Text(
                stringResource(R.string.settings_background_listening),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            HorizontalDivider(Modifier.padding(top = 12.dp))
            ToggleRow(
                title = stringResource(R.string.settings_open_on_unfold),
                subtitle = stringResource(R.string.settings_open_on_unfold_hint),
                checked = settings.openOnUnfold,
                onChange = conversation::setOpenOnUnfold,
            )
            // endregion

            // region Speech & voice
            SectionTitle(stringResource(R.string.settings_section_speech))
            SpeechModelSection(settings, hostState, onChangeModel, onUseEngine)
            NpuSection(hostState, onSetNpu)
            LiteModeSection(conversation, settings)
            ToggleRow(
                title = stringResource(R.string.settings_identify_voices),
                subtitle = stringResource(
                    R.string.settings_identify_voices_hint,
                    com.voicepad.app.conversation.SpeakerEmbedder.SIZE_LABEL,
                ),
                checked = settings.identifyVoices,
                onChange = conversation::setIdentifyVoices,
            )
            SpeechSettings(conversation, settings)
            // endregion

            // region Display
            SectionTitle(stringResource(R.string.settings_section_display))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_text_size), Modifier.weight(1f))
                IconButton(onClick = { conversation.setTextSize(settings.textSize - 4) }) {
                    Icon(Icons.Default.Remove, stringResource(R.string.cd_smaller))
                }
                Text("${settings.textSize}", style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { conversation.setTextSize(settings.textSize + 4) }) {
                    Icon(Icons.Default.Add, stringResource(R.string.cd_bigger))
                }
            }
            LayoutSection(conversation, state, muted)
            ThemeSection(hostState, onSetTheme, muted)
            CoverSection(conversation, settings, state, muted)
            if (state.secondDisplay != null) SecondScreenSection(conversation, settings, state)
            GlassesSection(conversation, settings, glasses, state, onToggleGlasses, onLookForGlasses, muted)
            val systemAnimations = rememberSystemAnimationsOn()
            ToggleRow(
                title = stringResource(R.string.settings_force_animations),
                subtitle = stringResource(
                    if (systemAnimations) R.string.settings_force_animations_hint_on
                    else R.string.settings_force_animations_hint_off,
                ),
                checked = settings.forceAnimations,
                onChange = conversation::setForceAnimations,
            )
            // endregion

            // region Floating widget
            SectionTitle(stringResource(R.string.settings_section_widget))
            WidgetSection(conversation, settings, muted)
            // endregion

            // region Storage
            SectionTitle(stringResource(R.string.settings_section_storage))
            HistoryRowInSettings(onOpenHistory)
            RetentionSection(store, muted)
            TextButton(onClick = { conversation.clearTurns(); onDismiss() }) {
                Text(stringResource(R.string.action_clear_screen))
            }
            Text(
                stringResource(R.string.settings_clear_screen_hint),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            // endregion

            // region Model folder
            SectionTitle(stringResource(R.string.settings_section_model_folder))
            ModelFolderSection()
            // endregion

            // region About
            SectionTitle(stringResource(R.string.settings_section_about))
            Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            UpdateCheckRow(onClick = onCheckUpdates)
            LinkRow(
                icon = Icons.Default.Public,
                title = stringResource(R.string.settings_github_title),
                url = GITHUB_REPO_URL,
            )
            LinkRow(
                icon = Icons.Default.Favorite,
                title = stringResource(R.string.settings_kofi_title),
                url = KOFI_URL,
            )
            Spacer(Modifier.height(32.dp))
            // endregion
        }
    }
}

private const val GITHUB_REPO_URL = "https://github.com/skomae/universal-translator-interface"
private const val KOFI_URL = "https://ko-fi.com/stephenk25155"

/** An About row that checks GitHub for a newer release on tap. */
@Composable
private fun UpdateCheckRow(onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_update_check))
            Text(
                UpdateChecker.RELEASES_PAGE.removePrefix("https://"),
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

/** An About row that opens [url] in a browser. */
@Composable
private fun LinkRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    url: String,
) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .padding(vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(
                url.removePrefix("https://"),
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

/** Who speaks what: the universal rule, or the pair picked by hand. */
@Composable
private fun LanguagesSection(
    settings: ConversationController.Settings,
    hostState: TranslatorHost.UiState,
    onPick: (Side) -> Unit,
    onUseEngine: (EngineChoice) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (settings.mode == ConversationMode.UNIVERSAL) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(stringResource(R.string.picker_all_languages, TranslateLanguage.getAllLanguages().size))
                Text(
                    stringResource(R.string.picker_universal_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
            }
            TextButton(onClick = { onPick(Side.THEIRS) }) { Text(stringResource(R.string.action_change)) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.label_you_speak), Modifier.weight(1f))
            OutlinedButton(onClick = { onPick(Side.MINE) }) { Text(LanguageNames.english(settings.myLanguage)) }
        }
        // On two phones there is no second language to declare here: every arriving turn
        // says what language it was heard in, and is translated into the one above.
        if (settings.mode != ConversationMode.BUMP) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.label_they_speak), Modifier.weight(1f))
                OutlinedButton(onClick = { onPick(Side.THEIRS) }) { Text(LanguageNames.english(settings.theirLanguage)) }
            }
        }
        if (settings.myLanguage == "en" && settings.theirLanguage == "zh" &&
            settings.capabilityTier == CapabilityTier.FULL &&
            hostState.activeEngine != EngineChoice.AUTO_ASIAN
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.settings_chinese_tuned, EngineChoice.AUTO_ASIAN.shortName),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                TextButton(onClick = { onUseEngine(EngineChoice.AUTO_ASIAN) }) {
                    Text(
                        if (EngineChoice.AUTO_ASIAN in hostState.installedEngines) stringResource(R.string.action_use)
                        else stringResource(R.string.size_mb, EngineChoice.AUTO_ASIAN.sizeMb),
                    )
                }
            }
        }
    }
}

/**
 * Two phones: the pairing option. Its own line rather than a third entry in the
 * language picker, because it changes where the other person's speech comes
 * from, not just which language it's in.
 */
@Composable
private fun BumpSection(
    conversation: ConversationController,
    state: ConversationController.UiState,
    onPairPhone: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val bump = state.bump
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.bump_title))
            Text(
                stringResource(R.string.bump_settings_hint),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
            val live = when (bump.phase) {
                BumpSession.Phase.PAIRED -> bump.peerName?.let { stringResource(R.string.bump_paired, it) }
                    ?: stringResource(R.string.bump_paired_unnamed)
                BumpSession.Phase.WAITING -> stringResource(R.string.bump_waiting)
                BumpSession.Phase.CONNECTING -> stringResource(R.string.bump_connecting)
                BumpSession.Phase.PEER_LEFT -> stringResource(R.string.bump_peer_left)
                BumpSession.Phase.FAILED -> stringResource(R.string.bump_failed)
                else -> null
            }
            if (live != null) {
                Text(
                    live,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (bump.phase == BumpSession.Phase.PAIRED) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                )
            }
        }
        if (bump.paired) {
            TextButton(onClick = conversation::stopBump) { Text(stringResource(R.string.bump_stop)) }
        } else if (bump.running) {
            TextButton(onClick = conversation::cancelBump) { Text(stringResource(R.string.bump_cancel)) }
        }
        TextButton(onClick = onPairPhone) { Text(stringResource(R.string.bump_settings_open)) }
    }
}

/** Which machine translates: Google ML Kit, the offline Bergamot, or Auto. */
@Composable
private fun EngineSection(conversation: ConversationController, settings: ConversationController.Settings) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
        Text(stringResource(R.string.settings_translation_engine), Modifier.weight(1f))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TranslationEngine.entries.forEach { engine ->
            FilterChip(
                selected = settings.translationEngine == engine,
                onClick = { conversation.setTranslationEngine(engine) },
                label = { Text(stringResource(translationEngineLabel(engine))) },
            )
        }
    }
    Text(
        stringResource(translationEngineHint(settings.translationEngine, conversation.bergamotAvailable)),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
    Text(
        stringResource(R.string.engine_accuracy_note),
        style = MaterialTheme.typography.bodySmall, color = muted,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** Which microphone, and how many channels it records. */
@Composable
private fun MicrophoneSection(
    hostState: TranslatorHost.UiState,
    settings: ConversationController.Settings,
    micChannels: Int,
    onSetInput: (String?) -> Unit,
    conversation: ConversationController,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(stringResource(R.string.settings_microphone), modifier = Modifier.padding(top = 14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = hostState.selectedInputKey == null,
            onClick = { onSetInput(null) },
            label = { Text(stringResource(R.string.settings_microphone_automatic)) },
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
        stringResource(R.string.settings_microphone_hint),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )

    Text(stringResource(R.string.settings_microphone_channels), modifier = Modifier.padding(top = 14.dp))
    val maxChannels = maxOf(2, micChannels)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 2, 4, 6, 8).filter { it <= maxChannels }.forEach { n ->
            FilterChip(selected = settings.channels == n, onClick = { conversation.setChannels(n) }, label = { Text("$n") })
        }
    }
    val recordingFrom = hostState.inputDevices.firstOrNull { it.key == hostState.selectedInputKey }
        ?.let { stringResource(R.string.settings_recording_from_device, it.name) }
        ?: stringResource(R.string.settings_recording_from_phone)
    Text(
        stringResource(R.string.settings_channels_hint, recordingFrom),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
}

@Composable
private fun ThinkingPauseSection(conversation: ConversationController, settings: ConversationController.Settings) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(stringResource(R.string.settings_thinking_pause), modifier = Modifier.padding(top = 14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0, 3, 5, 8).forEach { seconds ->
            FilterChip(
                selected = settings.thinkingPause == seconds,
                onClick = { conversation.setThinkingPause(seconds) },
                label = {
                    Text(
                        if (seconds == 0) stringResource(R.string.label_off)
                        else stringResource(R.string.seconds_short, seconds),
                    )
                },
            )
        }
    }
    Text(
        stringResource(R.string.settings_thinking_pause_hint),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
}

/** The speech model on the phone, and what to do when it can't hear the pair. */
@Composable
private fun SpeechModelSection(
    settings: ConversationController.Settings,
    hostState: TranslatorHost.UiState,
    onChangeModel: () -> Unit,
    onUseEngine: (EngineChoice) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val engine = hostState.activeEngine
    val recommended = if (settings.mode == ConversationMode.UNIVERSAL) {
        if (settings.capabilityTier == CapabilityTier.LITE) EngineChoice.SENSE_VOICE else EngineChoice.WHISPER_TURBO
    } else {
        EngineChoice.recommendedFor(settings.myLanguage, settings.theirLanguage, hostState.installedEngines, settings.capabilityTier)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(engine.displayName)
            Text(
                stringResource(
                    R.string.settings_model_size,
                    engine.sizeMb,
                    stringResource(if (engine in hostState.installedEngines) R.string.label_on_this_phone else R.string.label_downloads_once),
                ),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
        }
        TextButton(onClick = onChangeModel) { Text(stringResource(R.string.action_change)) }
    }
    if (settings.mode == ConversationMode.UNIVERSAL) {
        if (settings.capabilityTier == CapabilityTier.LITE) {
            Text(
                stringResource(R.string.settings_lite_universal_hint),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        } else {
            Text(
                if (engine in MULTILINGUAL_ENGINES) stringResource(R.string.settings_model_multilingual)
                else stringResource(R.string.settings_model_limited, engine.languages, recommended.shortName, recommended.approximateSize),
                style = MaterialTheme.typography.bodySmall,
                color = if (engine in MULTILINGUAL_ENGINES) muted else MaterialTheme.colorScheme.error,
            )
            if (engine !in MULTILINGUAL_ENGINES) {
                TextButton(onClick = { onUseEngine(EngineChoice.WHISPER_TURBO) }) {
                    Text(stringResource(R.string.action_use_model_size, recommended.shortName, recommended.sizeMb))
                }
            }
        }
    } else {
        val understandsBoth = engine.understands(settings.myLanguage) && engine.understands(settings.theirLanguage)
        Text(
            if (understandsBoth) stringResource(R.string.settings_model_understands_both)
            else stringResource(
                R.string.settings_model_cannot_hear,
                listOf(settings.myLanguage, settings.theirLanguage)
                    .filterNot(engine::understands)
                    .joinToString(" or ") { LanguageNames.english(it) },
                recommended.shortName,
                recommended.approximateSize,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (understandsBoth) muted else MaterialTheme.colorScheme.error,
        )
    }
}

/** SenseVoice instead of the big model, for a slower or low-memory phone. */
@Composable
private fun LiteModeSection(conversation: ConversationController, settings: ConversationController.Settings) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val lite = settings.capabilityTier == CapabilityTier.LITE
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.settings_lite_title),
                color = if (lite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                if (lite) {
                    stringResource(R.string.settings_lite_on) +
                        if (settings.mode == ConversationMode.UNIVERSAL) stringResource(R.string.settings_lite_on_universal) else ""
                } else {
                    stringResource(R.string.settings_lite_off)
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
}

/** How the conversation is laid out on the screen, and what that layout is for. */
@Composable
private fun LayoutSection(
    conversation: ConversationController,
    state: ConversationController.UiState,
    muted: androidx.compose.ui.graphics.Color,
) {
    Text(stringResource(R.string.settings_layout), modifier = Modifier.padding(top = 14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ConversationLayout.entries.forEach { layout ->
            FilterChip(
                selected = state.layout == layout,
                onClick = { conversation.setLayout(layout) },
                label = { Text(stringResource(layoutLabel(layout))) },
            )
        }
    }
    Text(
        stringResource(layoutHint(state.layout)),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
    Text(
        stringResource(R.string.settings_layout_fold_hint),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
}

@StringRes
internal fun layoutLabel(layout: ConversationLayout): Int = when (layout) {
    ConversationLayout.SUBTITLE -> R.string.layout_subtitle
    ConversationLayout.FACE_TO_FACE -> R.string.layout_face_to_face
    ConversationLayout.FACE_TO_FACE_SIDEWAYS -> R.string.layout_face_to_face_sideways
    ConversationLayout.SIDE_BY_SIDE -> R.string.layout_side_by_side
    ConversationLayout.TRANSCRIPT -> R.string.layout_transcript
}

@StringRes
internal fun layoutHint(layout: ConversationLayout): Int = when (layout) {
    ConversationLayout.SUBTITLE -> R.string.layout_subtitle_hint
    ConversationLayout.FACE_TO_FACE -> R.string.layout_face_to_face_hint
    ConversationLayout.FACE_TO_FACE_SIDEWAYS -> R.string.layout_face_to_face_sideways_hint
    ConversationLayout.SIDE_BY_SIDE -> R.string.layout_side_by_side_hint
    ConversationLayout.TRANSCRIPT -> R.string.layout_transcript_hint
}

/** The capsule drawn over other apps: when it shows, and whether Chinese gets pinyin. */
@Composable
private fun WidgetSection(
    conversation: ConversationController,
    settings: ConversationController.Settings,
    muted: androidx.compose.ui.graphics.Color,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WidgetMode.entries.forEach { mode ->
            FilterChip(
                selected = settings.widgetMode == mode,
                onClick = { conversation.setWidgetMode(mode) },
                label = { Text(stringResource(widgetModeLabel(mode))) },
            )
        }
    }
    Text(
        stringResource(widgetModeHint(settings.widgetMode)),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
    ToggleRow(
        title = stringResource(R.string.settings_widget_pinyin),
        subtitle = stringResource(R.string.settings_widget_pinyin_hint),
        checked = settings.widgetPinyin,
        onChange = conversation::setWidgetPinyin,
    )
    ToggleRow(
        title = stringResource(R.string.settings_widget_large),
        subtitle = stringResource(R.string.settings_widget_large_hint),
        checked = settings.widgetLarge,
        onChange = conversation::setWidgetLarge,
    )
}

@StringRes
private fun widgetModeLabel(mode: WidgetMode): Int = when (mode) {
    WidgetMode.OFF -> R.string.widget_mode_off
    WidgetMode.WHILE_TRANSLATING -> R.string.widget_mode_while
    WidgetMode.ALWAYS -> R.string.widget_mode_always
}

@StringRes
private fun widgetModeHint(mode: WidgetMode): Int = when (mode) {
    WidgetMode.OFF -> R.string.widget_mode_off_hint
    WidgetMode.WHILE_TRANSLATING -> R.string.widget_mode_while_hint
    WidgetMode.ALWAYS -> R.string.widget_mode_always_hint
}

@Composable
private fun ThemeSection(
    hostState: TranslatorHost.UiState,
    onSetTheme: (ThemeMode) -> Unit,
    muted: androidx.compose.ui.graphics.Color,
) {
    Text(stringResource(R.string.settings_theme), modifier = Modifier.padding(top = 14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { mode ->
            FilterChip(
                selected = hostState.themeMode == mode,
                onClick = { onSetTheme(mode) },
                label = { Text(stringResource(themeLabel(mode))) },
            )
        }
    }
    Text(
        stringResource(R.string.settings_theme_hint),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
}

@StringRes
private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
    ThemeMode.OLED -> R.string.theme_black
}

@StringRes
private fun coverLabel(cover: ConversationController.Cover): Int = when (cover) {
    ConversationController.Cover.UNKNOWN -> R.string.cover_state_unknown
    ConversationController.Cover.UNSUPPORTED -> R.string.cover_state_unsupported
    ConversationController.Cover.UNAVAILABLE -> R.string.cover_state_unavailable
    ConversationController.Cover.AVAILABLE -> R.string.cover_state_available
    ConversationController.Cover.ACTIVE -> R.string.cover_state_active
}

/** A foldable's outside screen, showing the person opposite their side of the conversation. */
@Composable
private fun CoverSection(
    conversation: ConversationController,
    settings: ConversationController.Settings,
    state: ConversationController.UiState,
    muted: androidx.compose.ui.graphics.Color,
) {
    Text(stringResource(R.string.settings_cover_screen), modifier = Modifier.padding(top = 14.dp))
    ToggleRow(
        title = stringResource(R.string.settings_cover_title),
        subtitle = stringResource(R.string.settings_cover_hint, stringResource(coverLabel(state.cover))),
        checked = settings.coverScreen,
        onChange = conversation::setCoverScreen,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.settings_cover_rotation), Modifier.weight(1f))
        listOf(0, 1, 2, 3).forEach { turns ->
            FilterChip(
                selected = settings.coverRotation == turns,
                onClick = { conversation.setCoverRotation(turns) },
                label = { Text("${turns * 90}°") },
            )
        }
    }
}

/** A second built-in screen (AYN Thor): which layout, and a quarter-turn correction. */
@Composable
private fun SecondScreenSection(
    conversation: ConversationController,
    settings: ConversationController.Settings,
    state: ConversationController.UiState,
) {
    Text(stringResource(R.string.settings_second_screen), modifier = Modifier.padding(top = 14.dp))
    Text(
        stringResource(R.string.settings_second_screen_hint, state.secondDisplay ?: ""),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val options = listOf(
        com.voicepad.app.conversation.SecondScreenLayout.TABLETOP to R.string.second_screen_tabletop,
        com.voicepad.app.conversation.SecondScreenLayout.BOOK to R.string.second_screen_book,
        com.voicepad.app.conversation.SecondScreenLayout.TRANSCRIPT to R.string.second_screen_transcript,
        com.voicepad.app.conversation.SecondScreenLayout.OFF to R.string.second_screen_off,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        options.forEach { (layout, label) ->
            FilterChip(
                selected = settings.secondScreen == layout,
                onClick = { conversation.setSecondScreen(layout) },
                label = { Text(stringResource(label)) },
            )
        }
    }
    Text(
        stringResource(
            when (settings.secondScreen) {
                com.voicepad.app.conversation.SecondScreenLayout.TABLETOP -> R.string.second_screen_tabletop_hint
                com.voicepad.app.conversation.SecondScreenLayout.BOOK -> R.string.second_screen_book_hint
                com.voicepad.app.conversation.SecondScreenLayout.TRANSCRIPT -> R.string.second_screen_transcript_hint
                com.voicepad.app.conversation.SecondScreenLayout.OFF -> R.string.second_screen_off_hint
            }
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (settings.secondScreen != com.voicepad.app.conversation.SecondScreenLayout.OFF) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_cover_rotation), Modifier.weight(1f))
            listOf(0, 1, 2, 3).forEach { turns ->
                FilterChip(
                    selected = settings.secondRotation == turns,
                    onClick = { conversation.setSecondRotation(turns) },
                    label = { Text("+${turns * 90}°") },
                )
            }
        }
    }
}

/** Even Realities G1 glasses: the conversation as a private subtitle track. */
@Composable
private fun GlassesSection(
    conversation: ConversationController,
    settings: ConversationController.Settings,
    glasses: GlassesStatus,
    state: ConversationController.UiState,
    onToggleGlasses: (Boolean) -> Unit,
    onLookForGlasses: () -> Unit,
    muted: androidx.compose.ui.graphics.Color,
) {
    Text(stringResource(R.string.settings_glasses), modifier = Modifier.padding(top = 14.dp))
    ToggleRow(
        title = stringResource(R.string.settings_glasses_title),
        subtitle = when (val g = glasses) {
            is GlassesStatus.Connected -> stringResource(
                R.string.settings_glasses_hint_connected,
                g.name,
                g.battery?.let { stringResource(R.string.settings_glasses_battery_suffix, it) } ?: "",
            )
            GlassesStatus.Scanning -> stringResource(R.string.settings_glasses_hint_scanning)
            is GlassesStatus.Connecting -> stringResource(R.string.settings_glasses_hint_connecting, g.name)
            GlassesStatus.NotFound -> stringResource(R.string.settings_glasses_hint_not_found)
            GlassesStatus.Disconnected -> stringResource(R.string.settings_glasses_hint_disconnected)
            is GlassesStatus.Failed -> stringResource(R.string.settings_glasses_hint_failed, g.message)
            GlassesStatus.NeedsPermission -> stringResource(R.string.settings_glasses_hint_permission)
            else -> stringResource(R.string.settings_glasses_hint_default)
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
                    label = { Text(stringResource(glassesScopeLabel(scope))) },
                )
            }
        }
        Text(
            stringResource(glassesScopeDescription(settings.glassesScope)),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        GlassesPreview(state)
        when (glasses) {
            GlassesStatus.NotFound, GlassesStatus.Disconnected, GlassesStatus.NeedsPermission -> {
                TextButton(onClick = onLookForGlasses) { Text(stringResource(R.string.action_look_for_glasses)) }
            }
            is GlassesStatus.Failed -> TextButton(onClick = onLookForGlasses) { Text(stringResource(R.string.action_try_again)) }
            else -> {}
        }
    }
}

@StringRes
private fun glassesScopeLabel(scope: GlassesScope): Int = when (scope) {
    GlassesScope.THEM -> R.string.settings_glasses_scope_them
    GlassesScope.BOTH -> R.string.settings_glasses_scope_both
    GlassesScope.LEARNING -> R.string.settings_glasses_scope_learning
}

@StringRes
private fun glassesScopeDescription(scope: GlassesScope): Int = when (scope) {
    GlassesScope.THEM -> R.string.settings_glasses_scope_them_hint
    GlassesScope.BOTH -> R.string.settings_glasses_scope_both_hint
    GlassesScope.LEARNING -> R.string.settings_glasses_scope_learning_hint
}


/**
 * How long a conversation keeps its recording.
 *
 * Only the audio goes: the note, its transcript and its translations are kept
 * for good, whatever is chosen here. The sweep runs when the app opens, at the
 * end of a session and every so often while it is open, so an age takes effect
 * at once; the default (Off) deletes nothing. Pinned and starred conversations
 * keep their recording too.
 */
@Composable
private fun RetentionSection(store: NoteStore, muted: androidx.compose.ui.graphics.Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var age by remember { mutableStateOf(NoteRetention.load(context)) }
    val apply: (AudioRetention.Age) -> Unit = { next ->
        age = next
        NoteRetention.save(context, next)
        scope.launch { withContext(Dispatchers.IO) { store.deleteAgedAudio(next) } }
    }
    Text(stringResource(R.string.settings_retention_title), modifier = Modifier.padding(top = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AudioRetention.Age.entries.forEach { candidate ->
            FilterChip(
                selected = age == candidate,
                onClick = { apply(candidate) },
                label = { Text(stringResource(retentionAgeLabel(candidate))) },
            )
        }
    }
    Text(
        stringResource(if (age == AudioRetention.Age.OFF) R.string.settings_retention_hint_off else R.string.settings_retention_hint_on),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
}

@StringRes
private fun retentionAgeLabel(age: AudioRetention.Age): Int = when (age) {
    AudioRetention.Age.OFF -> R.string.retention_off
    AudioRetention.Age.NOW -> R.string.retention_now
    AudioRetention.Age.HOURS_1 -> R.string.retention_hour_1
    AudioRetention.Age.HOURS_3 -> R.string.retention_hour_3
    AudioRetention.Age.HOURS_24 -> R.string.retention_hour_24
    AudioRetention.Age.DAYS_7 -> R.string.retention_day_7
    AudioRetention.Age.DAYS_30 -> R.string.retention_day_30
}


private val MODEL_ARCHIVE_NAMES: List<String> =
    EngineChoice.entries.flatMap { it.components }.map { it.archive }.filter { it.isNotEmpty() }.distinct()

private val VOICE_ARCHIVE_NAMES: List<String> = LocalVoice.entries.map { it.archive }

/** What the folder holds under [top]: whole models, and raw .tar.bz2 files it will unpack. */
private suspend fun folderContents(context: android.content.Context, folder: ModelFolder, top: String, candidates: List<String>): List<String> {
    val dirs = folder.listDirs(top)
    val raws = folder.rawArchives(top, candidates).filterNot { it in dirs }
    return dirs.map { context.getString(R.string.model_folder_unpacked, it) } +
        raws.map { context.getString(R.string.model_folder_will_unpack, it) }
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
            models = folderContents(context, folder, ModelArchivePaths.MODELS, MODEL_ARCHIVE_NAMES)
            voices = folderContents(context, folder, ModelArchivePaths.VOICES, VOICE_ARCHIVE_NAMES)
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(state.folderName ?: stringResource(R.string.model_folder_not_set))
            Text(
                when {
                    state.unavailable -> stringResource(R.string.model_folder_unreachable)
                    state.busy != null -> state.busy.orEmpty()
                    state.folderName != null -> stringResource(R.string.model_folder_set_hint)
                    else -> stringResource(R.string.model_folder_optional_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (state.unavailable) MaterialTheme.colorScheme.error else muted,
            )
        }
        TextButton(onClick = { pickFolder.launch(null) }) {
            Text(
                if (state.folderName == null) stringResource(R.string.action_choose)
                else stringResource(R.string.action_change),
            )
        }
    }
    if (state.folderName != null && !state.unavailable) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = folder::writeReadme) { Text(stringResource(R.string.action_write_readme)) }
            TextButton(onClick = folder::forget) { Text(stringResource(R.string.action_forget)) }
        }
        Text(
            stringResource(R.string.model_folder_copy_hint),
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        if (models.isEmpty() && voices.isEmpty()) {
            Text(
                stringResource(R.string.model_folder_nothing),
                style = MaterialTheme.typography.bodySmall, color = muted,
            )
        } else {
            models.forEach {
                Text(
                    stringResource(R.string.model_folder_models, it),
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
            voices.forEach {
                Text(
                    stringResource(R.string.model_folder_voices, it),
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
        }
    }
    state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
}

/** Plain labels for the three translation engines. */
@StringRes
private fun translationEngineLabel(engine: TranslationEngine): Int = when (engine) {
    TranslationEngine.AUTO -> R.string.engine_auto
    TranslationEngine.BERGAMOT -> R.string.engine_bergamot
    TranslationEngine.MLKIT -> R.string.engine_mlkit
}

@StringRes
private fun translationEngineHint(engine: TranslationEngine, bergamotAvailable: Boolean): Int = when (engine) {
    TranslationEngine.AUTO -> R.string.engine_hint_auto
    TranslationEngine.MLKIT -> R.string.engine_hint_mlkit
    TranslationEngine.BERGAMOT ->
        if (bergamotAvailable) R.string.engine_hint_bergamot_available else R.string.engine_hint_bergamot_unavailable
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
        title = stringResource(R.string.settings_auto_speak),
        subtitle = stringResource(R.string.settings_auto_speak_hint),
        checked = settings.autoSpeak,
        onChange = conversation::setAutoSpeak,
    )
    ToggleRow(
        title = stringResource(R.string.settings_local_voices),
        subtitle = stringResource(R.string.settings_local_voices_hint),
        checked = speech.useLocalVoices,
        onChange = conversation.speech::setUseLocalVoices,
    )
    if (speech.useLocalVoices) {
        LocalVoice.entries.forEach { voice ->
            val status = speech.voices[voice]
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 4.dp)) {
                Text(
                    stringResource(R.string.settings_voice_row, voice.displayName, voice.sizeLabel),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                when (status) {
                    SpeechOutput.VoiceStatus.Ready -> Text(
                        stringResource(R.string.label_ready),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    is SpeechOutput.VoiceStatus.Downloading -> Text(
                        stringResource(R.string.percent, (status.progress * 100).toInt()),
                        color = muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    else -> TextButton(onClick = { conversation.speech.download(voice) }) {
                        Text(
                            if (status is SpeechOutput.VoiceStatus.Failed) stringResource(R.string.action_retry_download)
                            else stringResource(R.string.action_download),
                        )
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
