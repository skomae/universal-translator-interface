package com.voicepad.app

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.voicepad.app.conversation.ConversationController
import com.voicepad.app.conversation.SecondScreenLayout
import com.voicepad.app.ui.SecondScreenStage
import com.voicepad.app.ui.VoicePadTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Uses a second built-in screen, like the AYN Thor's lower one, while
 * conversation mode is open: Android offers it to apps as a presentation
 * display, and [Presentation] draws on it. What it shows follows
 * [ConversationController.Settings.secondScreen] (tabletop, book, transcript).
 *
 * Only built-in displays are used, so casting or a plugged-in monitor isn't
 * taken over. Marked with [CrashGuard] like the foldable cover screen.
 */
class DualScreen(
    private val activity: ComponentActivity,
    private val conversation: ConversationController,
    private val host: TranslatorHost,
) : DisplayManager.DisplayListener {
    private val displays = activity.getSystemService(DisplayManager::class.java)
    private var presentation: Presentation? = null
    private var wanted = false

    fun start() {
        displays?.registerDisplayListener(this, Handler(Looper.getMainLooper()))
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                conversation.state
                    .map {
                        it.visible && it.settings.secondScreen != SecondScreenLayout.OFF &&
                            CrashGuard.Risky.OUTER_SCREEN !in it.crashedDuring
                    }
                    .distinctUntilChanged()
                    .collect { want ->
                        wanted = want
                        sync()
                    }
            }
        }
        sync()
    }

    fun stop() {
        displays?.unregisterDisplayListener(this)
        wanted = false
        close()
    }

    /**
     * The second screen, if this device has one apps may draw on: a display
     * offered for presentations first, else any other non-default display
     * (some handhelds don't flag theirs), never a cast or virtual one.
     */
    private fun secondDisplay(): Display? {
        val dm = displays ?: return null
        fun usable(list: Array<Display>?) = list.orEmpty().filter {
            it.displayId != Display.DEFAULT_DISPLAY && it.isValid && it.kind() !in NOT_A_SCREEN
        }
        return runCatching {
            usable(dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)).firstOrNull()
                ?: usable(dm.displays).firstOrNull()
        }.getOrNull()
    }

    /** Display.getType() is hidden API; read reflectively, unknown (-1) when it can't be. */
    private fun Display.kind(): Int = runCatching {
        Display::class.java.getMethod("getType").invoke(this) as Int
    }.getOrDefault(-1)

    private fun sync() {
        val display = secondDisplay()
        if (display == null || !wanted) {
            close()
            conversation.setSecondDisplay(display?.name, active = false)
            return
        }
        val current = presentation
        if (current != null && current.display.displayId == display.displayId) {
            conversation.setSecondDisplay(display.name, active = true)
            return
        }
        close()
        CrashGuard.enter(CrashGuard.Risky.OUTER_SCREEN)
        val shown = runCatching {
            StagePresentation(activity, display).also { it.show() }
        }.onFailure {
            DebugLog.w(TAG, "couldn't show on ${display.name}", it)
        }.getOrNull()
        if (shown == null) CrashGuard.exit(CrashGuard.Risky.OUTER_SCREEN)
        presentation = shown
        conversation.setSecondDisplay(display.name, active = shown != null)
    }

    private fun close() {
        val p = presentation ?: return
        presentation = null
        runCatching { p.dismiss() }
        CrashGuard.exit(CrashGuard.Risky.OUTER_SCREEN)
    }

    override fun onDisplayAdded(displayId: Int) = sync()
    override fun onDisplayRemoved(displayId: Int) = sync()
    override fun onDisplayChanged(displayId: Int) = Unit

    private inner class StagePresentation(context: Context, display: Display) : Presentation(context, display) {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val compose = ComposeView(this.context).apply {
                setContent {
                    val state by host.state.collectAsStateWithLifecycle()
                    VoicePadTheme(state.themeMode) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            SecondScreenStage(conversation, Modifier.fillMaxSize().systemBarsPadding())
                        }
                    }
                }
            }
            setContentView(compose)
            // The presentation's window isn't the activity's: Compose needs to be told whose lifecycle to follow.
            adopt(compose)
            compose.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = adopt(v.rootView)
                override fun onViewDetachedFromWindow(v: View) {}
            })
        }

        private fun adopt(view: View) {
            view.setViewTreeLifecycleOwner(activity)
            view.setViewTreeViewModelStoreOwner(activity)
            view.setViewTreeSavedStateRegistryOwner(activity)
        }
    }

    private companion object {
        const val TAG = "DualScreen"
        /** Display types (hidden constants): 3 Wi-Fi (casting), 4 overlay, 5 virtual. */
        val NOT_A_SCREEN = setOf(3, 4, 5)
    }
}
