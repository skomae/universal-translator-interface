package com.voicepad.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.voicepad.app.conversation.ConversationController
import com.voicepad.app.ui.ConversationScreen
import com.voicepad.app.ui.CrashGuardDialog
import com.voicepad.app.ui.CrashReportDialog
import com.voicepad.app.ui.VoicePadTheme
import com.voicepad.app.ui.isDark
import kotlinx.coroutines.launch

/**
 * One screen: the conversation. Opening Universal puts the phone straight into
 * listening, translating each utterance both ways.
 */
class MainActivity : ComponentActivity() {
    private val app get() = application as VoicePadApplication
    private val host get() = app.host

    private companion object {
        /** Debug-only extra: `adb shell am start ... --ez demo true` shows sample turns. */
        const val EXTRA_DEMO = "demo"
    }
    private val conversation get() = app.conversation
    private var askedForPermission = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        // If the mic was denied, conversation mode says so on screen.
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) openConversation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Debug builds only: `--ez demo true` shows sample turns for photographs.
        if (BuildConfig.DEBUG && intent?.getBooleanExtra(EXTRA_DEMO, false) == true) conversation.injectDemo()
        setContent {
            val state by host.state.collectAsStateWithLifecycle()
            // Status/navigation bar icons follow the app's theme, not the phone's:
            // light icons on dark themes, dark icons on light ones.
            val systemDark = isSystemInDarkTheme()
            val dark = state.themeMode.isDark(systemDark)
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            VoicePadTheme(state.themeMode) {
                val conversationState by conversation.state.collectAsStateWithLifecycle()
                val crashedDuring = conversationState.crashedDuring.firstOrNull()
                if (crashedDuring != null) {
                    CrashGuardDialog(crashedDuring, onAnswer = { off ->
                        conversation.answerCrashPrompt(crashedDuring, off)
                    })
                } else {
                    CrashReportDialog()
                }
                ConversationScreen(conversation, host, app.glasses)
            }
        }
        // A foldable reports a hinge (a folding feature) only while unfolded.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity).windowLayoutInfo(this@MainActivity).collect { info ->
                    val hinge = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                    // Standing half open with the hinge across the screen: like a laptop / tabletop posture.
                    val tabletop = hinge?.takeIf {
                        it.state == FoldingFeature.State.HALF_OPENED && it.orientation == FoldingFeature.Orientation.HORIZONTAL
                    }
                    conversation.onFoldStateChanged(
                        unfolded = hinge != null,
                        fold = tabletop?.let { ConversationController.FoldLine(it.bounds.top, it.bounds.bottom) },
                    )
                }
            }
        }
        cover = CoverScreen(this, conversation, host).also { it.start() }
    }

    private var cover: CoverScreen? = null

    override fun onDestroy() {
        cover?.stop()
        cover = null
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        conversation.onAppStarted()
    }

    override fun onStop() {
        super.onStop()
        // Folding or unfolding recreates the activity; that's not leaving the app.
        if (!isChangingConfigurations) conversation.onAppStopped()
    }

    override fun onResume() {
        super.onResume()
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) {
            host.appBecameActive()
            openConversation()
        } else if (!askedForPermission) {
            // Ask once per launch; the permission dialog itself pauses and
            // resumes the activity.
            askedForPermission = true
            val wanted = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionLauncher.launch(wanted.toTypedArray())
        }
    }

    /**
     * Straight into conversation mode, listening. [ConversationController.open]
     * ignores the call while it's already open, so this also brings the
     * conversation back after the notification's Leave action.
     */
    private fun openConversation() {
        if (!conversation.state.value.visible) conversation.open()
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
}
