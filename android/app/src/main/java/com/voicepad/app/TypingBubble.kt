package com.voicepad.app

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.voicepad.app.transcription.DeviceRomanizer
import com.voicepad.app.ui.ThemeMode
import com.voicepad.app.ui.VoicePadTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs

/**
 * When the floating capsule is drawn over other apps: off, only while a
 * conversation is translating, or all the time. A conversation setting.
 */
enum class WidgetMode(val label: String) {
    OFF("Off"),
    WHILE_TRANSLATING("While translating"),
    ALWAYS("Always"),
}

/**
 * A floating capsule drawn over other apps. Whether it shows is a setting
 * (Off / While translating / Always); while translating it shows the live
 * text and, when there is one, the translation beneath it, with a pause
 * button; tapping the text returns to the app. When not translating, Always
 * keeps a small "tap to translate" pill; While translating removes the
 * capsule. Drag the grip to move it. Needs "Display over other apps".
 */
object TypingBubble {

    /** What the bubble shows, pushed by the controller a few times a second. */
    data class Ui(
        val translating: Boolean = false,
        val text: String = "",
        /**
         * The translation of [text], shown as a second, smaller line under it;
         * null/blank when there is none to show.
         */
        val translation: String? = null,
        /** Annotate the text's Chinese characters with inline pinyin, e.g. 汉hàn. */
        val pinyin: Boolean = false,
        /** The large size: wider, bigger text, more lines shown at once. */
        val large: Boolean = false,
        /** No audio is arriving while translating (the microphone stopped delivering). */
        val noAudio: Boolean = false,
        /** Something else has the microphone, or the system muted it: same warning, other cause. */
        val micBusy: Boolean = false,
        val level: Float = 0f,
    )

    private val _ui = MutableStateFlow(Ui())
    private var view: View? = null
    private var manager: WindowManager? = null
    private var owner: OverlayLifecycleOwner? = null

    private var onPause: () -> Unit = {}
    private var onOpen: () -> Unit = {}

    val isShowing: Boolean get() = view != null

    fun show(
        context: Context,
        onPause: () -> Unit,
        onOpen: () -> Unit,
    ) {
        if (view != null) return
        this.onPause = onPause
        this.onOpen = onOpen
        val app = context.applicationContext
        val lifecycleOwner = OverlayLifecycleOwner().apply { start() }
        owner = lifecycleOwner
        val compose = ComposeView(app).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                VoicePadTheme(ThemeMode.DARK) {
                    val ui by _ui.collectAsState()
                    Bubble(ui)
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Below the status bar, clear of the edge.
            val statusBarHeight = app.resources.getIdentifier("status_bar_height", "dimen", "android")
                .let { if (it > 0) app.resources.getDimensionPixelSize(it) else 0 }
            y = statusBarHeight + (12 * app.resources.displayMetrics.density).toInt()
        }
        // When the capsule changes width (it grows with text, and more in the
        // large size), clamp it back on screen so it never ends up half off an edge.
        compose.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) move(0f, 0f)
        }
        val wm = app.getSystemService(WindowManager::class.java)
        wm.addView(compose, params)
        manager = wm
        view = compose
    }

    /** Pushes the latest state into the bubble. */
    fun update(
        translating: Boolean,
        text: String,
        translation: String? = null,
        pinyin: Boolean = false,
        large: Boolean = false,
        level: Float,
        noAudio: Boolean = false,
        micBusy: Boolean = false,
    ) {
        _ui.value = Ui(
            translating = translating,
            text = text,
            translation = translation,
            pinyin = pinyin,
            large = large,
            noAudio = noAudio,
            micBusy = micBusy,
            level = level.coerceIn(0f, 1f),
        )
    }

    fun pause() = onPause()
    fun open() = onOpen()

    /** Drags the bubble by the given pixel delta, clamped to the screen. */
    fun move(dx: Float, dy: Float) {
        val v = view ?: return
        val m = manager ?: return
        val p = v.layoutParams as? WindowManager.LayoutParams ?: return
        val metrics = v.context.resources.displayMetrics
        // CENTER_HORIZONTAL gravity: x is measured from the screen centre, so
        // the free range is ±half the remaining width (negative = left of centre).
        val halfX = (metrics.widthPixels - v.width) / 2
        val maxY = (metrics.heightPixels - v.height).coerceAtLeast(0)
        p.x = (p.x + dx.toInt()).coerceIn(-halfX, halfX)
        // Gravity.TOP measures y from the top edge, so a downward drag
        // (positive dy) increases y; clamping keeps it grabbable.
        p.y = (p.y + dy.toInt()).coerceIn(0, maxY)
        runCatching { m.updateViewLayout(v, p) }
    }

    /** Brings the app back to the front. */
    fun openApp() {
        val ctx = view?.context ?: return
        val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent != null) runCatching { ctx.startActivity(intent) }
    }

    fun hide() {
        val v = view ?: return
        runCatching { manager?.removeView(v) }
        view = null
        manager = null
        owner?.stop()
        owner = null
    }
}

/** How long the last text stays after the live text goes blank, before the bubble shrinks back to the pill. */
private const val TEXT_LINGER_MS = 1200L

/** Duration of the grow/shrink size animation, so the bubble doesn't jump between sizes. */
private const val GROW_MS = 20

/** Widest the capsule grows: the normal size, and the "Large widget" size. */
private val NORMAL_MAX_WIDTH = 200.dp
private val LARGE_MAX_WIDTH = 340.dp

/** Lines of live text and of translation the large capsule shows. */
private const val LARGE_TEXT_LINES = 6
private const val LARGE_TRANSLATION_LINES = 4

/**
 * Shows the last [maxLines] lines of [text] that fit the width, so the
 * newest words stay in view. (A plain maxLines cuts from the end, which
 * would hide the newest words once the tail is longer than the box.)
 */
@Composable
private fun LastLinesText(text: String, style: TextStyle, color: Color, maxLines: Int) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth
        val visible = remember(text, style, width, maxLines) {
            runCatching {
                val layout = measurer.measure(text, style, constraints = Constraints(maxWidth = width))
                if (layout.lineCount <= maxLines) text
                else text.substring(layout.getLineStart(layout.lineCount - maxLines)).trimStart()
            }.getOrDefault(text)
        }
        Text(
            visible,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Bubble(ui: TypingBubble.Ui) {
    // Debounce the shrink so a brief gap in the live text (a pause between
    // utterances) doesn't make the bubble flicker; the last text lingers,
    // then it shrinks.
    var hasText by remember { mutableStateOf(ui.text.isNotBlank()) }
    var displayText by remember { mutableStateOf(ui.text) }
    LaunchedEffect(ui.text) {
        if (ui.text.isNotBlank()) {
            displayText = ui.text
            hasText = true
        } else {
            delay(TEXT_LINGER_MS)
            hasText = false
        }
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xF0222228),
        contentColor = Color.White,
        shadowElevation = 8.dp,
        modifier = Modifier
            .widthIn(max = if (ui.large) LARGE_MAX_WIDTH else NORMAL_MAX_WIDTH)
            .animateContentSize(animationSpec = tween(GROW_MS)),
    ) {
        when {
            !ui.translating -> IdleBubble()
            !hasText -> CompactBubble(ui.level, ui.noAudio, ui.micBusy)
            else -> ExpandedBubble(displayText, ui)
        }
    }
}

/** Not translating: a small pill that opens the app on tap (the app starts listening when it opens). */
@Composable
private fun IdleBubble() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(
            Icons.Default.DragHandle,
            contentDescription = stringResource(R.string.cd_drag_to_move),
            tint = Color.White.copy(alpha = 0.45f),
            modifier = Modifier
                .size(20.dp)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        TypingBubble.move(dragAmount.x, dragAmount.y)
                    }
                },
        )
        Spacer(Modifier.width(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { TypingBubble.open() },
        ) {
            TranslateMark()
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.Mic,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.widget_tap_to_translate),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}

/** Translating with words: the full layout — text, translation and pause. */
@Composable
private fun ExpandedBubble(text: String, ui: TypingBubble.Ui) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        DragStrip(ui.level, ui.noAudio, ui.micBusy)

        // The live text; tapping it (not the grip or the button) opens the
        // app, so the whole conversation can be seen while the mic keeps
        // running. A short tail so the newest words stay visible: maxLines
        // truncates from the end, so a longer window would show its older
        // part instead. Under it, when there is one, the translation: a
        // second, smaller line.
        val translation = ui.translation?.takeIf { it.isNotBlank() }
        // The tail with inline pinyin when the setting is on; Chinese-free text is unchanged.
        // The large size shows more of the tail, in more lines and bigger text.
        val textTail = if (ui.large) 260 else 90
        val translationTail = 220
        val shown = remember(text, ui.pinyin, textTail) {
            val tail = text.takeLast(textTail)
            if (ui.pinyin) DeviceRomanizer.inlinePinyin(tail) ?: tail else tail
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clickable { TypingBubble.open() }
                .padding(vertical = 4.dp),
        ) {
            if (ui.large) {
                LastLinesText(
                    shown,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = LARGE_TEXT_LINES,
                )
            } else {
                Text(
                    shown,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (translation != null) {
                if (ui.large) {
                    Spacer(Modifier.height(6.dp))
                    LastLinesText(
                        translation.takeLast(translationTail),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.75f),
                        maxLines = LARGE_TRANSLATION_LINES,
                    )
                } else {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        translation.takeLast(90),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.66f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        ) {
            PauseButton()
        }
    }
}

/** Translating with no words yet: a compact pill with the listening indicator and the pause button. */
@Composable
private fun CompactBubble(level: Float, noAudio: Boolean, micBusy: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        // The mic and voice meter double as the drag handle in this form.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    TypingBubble.move(dragAmount.x, dragAmount.y)
                }
            },
        ) {
            TranslateMark()
            Spacer(Modifier.width(4.dp))
            val warning = MicWarning(noAudio, micBusy)
            MicIcon(warning)
            Spacer(Modifier.width(4.dp))
            Waveform(level)
            if (warning != null) {
                Spacer(Modifier.width(6.dp))
                Text(warning, style = MaterialTheme.typography.labelSmall, color = WarningAmber)
            }
        }
        Spacer(Modifier.width(10.dp))
        PauseButton(Modifier.size(32.dp))
    }
}

/** The pause button: stops listening. */
@Composable
private fun PauseButton(modifier: Modifier = Modifier) {
    IconButton(onClick = { TypingBubble.pause() }, modifier = modifier) {
        Icon(
            Icons.Default.Stop,
            contentDescription = stringResource(R.string.cd_pause_translating),
            tint = Color(0xFFFF5A5A),
        )
    }
}

/** The drag handle strip: grip, mic and voice meter. */
@Composable
private fun DragStrip(level: Float, noAudio: Boolean, micBusy: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    TypingBubble.move(dragAmount.x, dragAmount.y)
                }
            },
    ) {
        Icon(
            Icons.Default.DragHandle,
            contentDescription = stringResource(R.string.cd_drag_to_move),
            tint = Color.White.copy(alpha = 0.45f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(6.dp))
        TranslateMark()
        Spacer(Modifier.width(4.dp))
        val warning = MicWarning(noAudio, micBusy)
        MicIcon(warning)
        Spacer(Modifier.width(4.dp))
        Waveform(level)
        if (warning != null) {
            Spacer(Modifier.width(6.dp))
            Text(warning, style = MaterialTheme.typography.labelSmall, color = WarningAmber)
        }
    }
}

/** The capsule's identity mark: this widget translates. */
@Composable
private fun TranslateMark() {
    Icon(
        Icons.Default.Translate,
        contentDescription = null,
        tint = Color.White.copy(alpha = 0.8f),
        modifier = Modifier.size(16.dp),
    )
}

/**
 * What the capsule says about the microphone, if anything: another app has it (only the
 * user can end that), or nothing is arriving at all. Amber either way — a warning the
 * recording survives, not an error.
 */
@Composable
private fun MicWarning(noAudio: Boolean, micBusy: Boolean): String? = when {
    micBusy -> stringResource(R.string.widget_mic_busy)
    noAudio -> stringResource(R.string.widget_no_audio)
    else -> null
}

/** The microphone indicator: red while listening, amber when it is being blocked or hears nothing. */
@Composable
private fun MicIcon(warning: String?) {
    Icon(
        Icons.Default.Mic,
        contentDescription = warning,
        tint = if (warning != null) WarningAmber else Color(0xFFFF5A5A),
        modifier = Modifier.size(16.dp),
    )
}

/** The capsule's warning amber, as on the screen's microphone line. */
private val WarningAmber = Color(0xFFFFC107)

/** A few bars that pulse with [level], tallest in the middle, like a voice meter. */
@Composable
private fun Waveform(level: Float) {
    val smooth by animateFloatAsState(level, animationSpec = tween(120), label = "waveform")
    val bar = Color(0xFFFF5A5A)
    // Tapping the meter (not dragging it) is a shortcut back into the app.
    Canvas(
        Modifier
            .size(width = 22.dp, height = 14.dp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { TypingBubble.open() })
            },
    ) {
        val count = 5
        val slot = size.width / (count * 2 - 1)
        val barWidth = slot
        val maxH = size.height
        for (i in 0 until count) {
            val mid = abs(i - (count - 1) / 2f) / ((count - 1) / 2f)
            val h = (0.25f + 0.75f * smooth * (1f - mid * 0.55f)) * maxH
            val x = i * (barWidth + slot)
            val y = (maxH - h) / 2
            drawRoundRect(bar, Offset(x, y), Size(barWidth, h), CornerRadius(barWidth / 2))
        }
    }
}

/**
 * A [LifecycleOwner] for the bubble's ComposeView, which lives in a window
 * rather than an activity. Kept RESUMED for as long as the bubble is shown,
 * so the waveform keeps animating even while the app sits behind another
 * app (the overlay's whole point).
 */
private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    fun start() {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}