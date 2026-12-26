package com.voicepad.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.voicepad.app.BuildConfig
import com.voicepad.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** What the update UI is showing right now. */
sealed interface UpdateUi {
    object Idle : UpdateUi
    object Checking : UpdateUi
    data class Available(val release: GitHubRelease, val asset: ReleaseAsset) : UpdateUi
    data class Downloading(val asset: ReleaseAsset, val progress: Double) : UpdateUi
    data class Notice(val message: String) : UpdateUi
}

/**
 * Checks GitHub for a release newer than the app on this phone, offers it,
 * downloads and verifies the matching APK against GitHub's own digest, and
 * hands it to the system installer. Automatic checks happen at most once a
 * day and stay quiet unless something newer exists that wasn't dismissed;
 * the settings row checks on demand and always says what it found.
 */
class UpdateController(private val context: Context, private val scope: CoroutineScope) {

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    // Generous read timeout: the APK is ~1 GB and Chinese networks stall.
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    var state by mutableStateOf<UpdateUi>(UpdateUi.Idle)

    /** Once when the conversation screen appears: throttled to a day, quiet unless newer. */
    fun checkAutomatically() {
        val last = prefs.getLong("last_check", 0L)
        if (System.currentTimeMillis() - last < CHECK_INTERVAL_MS) return
        runCheck(automatic = true)
    }

    /** The settings row: always reports what it found. */
    fun checkManually() {
        if (state is UpdateUi.Checking || state is UpdateUi.Downloading) return
        runCheck(automatic = false)
    }

    private fun runCheck(automatic: Boolean) {
        checkJob?.cancel()
        checkJob = scope.launch {
            if (!automatic) state = UpdateUi.Checking
            val result = runCatching { UpdateChecker.fetchLatest(client) }
            prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
            val release = result.getOrNull()
            if (release == null) {
                state = if (automatic) UpdateUi.Idle else UpdateUi.Notice(
                    context.getString(R.string.update_error, result.exceptionOrNull()?.message ?: "?")
                )
                return@launch
            }
            val current = UpdateChecker.versionComponents(BuildConfig.VERSION_NAME)
            val candidate = UpdateChecker.versionComponents(release.tagName)
            val asset = release.assetFor(context.packageName)
            if (asset == null || !UpdateChecker.isNewer(candidate, current)) {
                state = if (automatic) UpdateUi.Idle
                else UpdateUi.Notice(context.getString(R.string.update_uptodate))
                return@launch
            }
            if (automatic && prefs.getString("dismissed_tag", null) == release.tagName) {
                state = UpdateUi.Idle
                return@launch
            }
            state = UpdateUi.Available(release, asset)
        }
    }

    /** Outside tap: hides the offer without remembering it. */
    fun dismissQuietly() {
        state = UpdateUi.Idle
    }

    /** "Not now": hides it and stops offering this version automatically. */
    fun dismissNotNow() {
        (state as? UpdateUi.Available)?.let {
            prefs.edit().putString("dismissed_tag", it.release.tagName).apply()
        }
        state = UpdateUi.Idle
    }

    fun openReleasePage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(UpdateChecker.RELEASES_PAGE))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun downloadAndInstall() {
        val asset = when (val s = state) {
            is UpdateUi.Available -> s.asset
            is UpdateUi.Downloading -> s.asset
            else -> return
        }
        downloadJob?.cancel()
        downloadJob = scope.launch {
            val dir = File(context.cacheDir, "update-apks")
            dir.mkdirs()
            dir.listFiles()?.forEach { it.delete() }
            try {
                val dest = File(dir, asset.name)
                UpdateChecker.download(client, asset, dest) { progress ->
                    state = UpdateUi.Downloading(asset, progress)
                }
                installApk(dest)
            } catch (e: CancellationException) {
                state = UpdateUi.Idle
            } catch (e: Throwable) {
                state = UpdateUi.Notice(context.getString(R.string.update_download_failed, e.message ?: "?"))
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    private fun installApk(file: File) {
        // The system installer asks the user to allow this source once; after
        // that the APK installs over the app like any update.
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        state = if (ok) UpdateUi.Idle
        else UpdateUi.Notice(context.getString(R.string.update_install_failed))
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}

@Composable
fun rememberUpdateController(): UpdateController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context) { UpdateController(context.applicationContext, scope) }
}

/** The dialogs the controller's state calls for. Rendered once, at top level. */
@Composable
fun UpdateDialogs(updater: UpdateController) {
    when (val s = updater.state) {
        UpdateUi.Checking -> AlertDialog(
            onDismissRequest = { },
            confirmButton = { },
            text = {
                Column {
                    Text(stringResource(R.string.update_checking))
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
        )
        is UpdateUi.Available -> AlertDialog(
            onDismissRequest = updater::dismissQuietly,
            title = { Text(stringResource(R.string.update_available_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.update_available_body,
                        s.release.version,
                        BuildConfig.VERSION_NAME,
                        sizeLabel(s.asset.sizeBytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = updater::downloadAndInstall) {
                    Text(stringResource(R.string.update_download))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = updater::openReleasePage) {
                        Text(stringResource(R.string.update_release_page))
                    }
                    TextButton(onClick = updater::dismissNotNow) {
                        Text(stringResource(R.string.update_not_now))
                    }
                }
            },
        )
        is UpdateUi.Downloading -> AlertDialog(
            onDismissRequest = updater::cancelDownload,
            text = {
                Column {
                    Text(stringResource(R.string.update_downloading, (s.progress * 100).toInt()))
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { s.progress.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = updater::cancelDownload) { Text(stringResource(R.string.update_cancel)) }
            },
        )
        is UpdateUi.Notice -> AlertDialog(
            onDismissRequest = updater::dismissQuietly,
            text = { Text(s.message) },
            confirmButton = {
                TextButton(onClick = updater::dismissQuietly) { Text(stringResource(R.string.update_ok)) }
            },
        )
        UpdateUi.Idle -> Unit
    }
}

/** "935 MB" — the size a download dialog puts in a sentence. */
internal fun sizeLabel(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
    else -> "${(bytes + 1023) / 1024} KB"
}
