package com.voicepad.app.transcription

import android.annotation.SuppressLint
import android.content.Context
import com.voicepad.app.DebugLog
import com.voicepad.app.R
import com.voicepad.models.BlindLoad
import com.voicepad.models.FileCheck
import com.voicepad.models.ModelFetcher
import com.voicepad.models.ModelSource
import com.voicepad.models.NotificationKeepAlive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.io.InputStream

/**
 * The app's one model downloader. Archives wait in [dir] while they arrive, so
 * a download that was cut off, or whose app was closed, goes on from there.
 */
class ModelDownloads internal constructor(
    private val dir: File,
    val fetcher: ModelFetcher,
    val blind: BlindLoad,
) {
    /**
     * Downloads [source] and runs [unpack] on it while it arrives; returns once
     * it was found whole. [unpack] may run again from the start, so it must
     * clear what it wrote. One call per file at a time.
     */
    suspend fun fetchAndUnpack(source: ModelSource, title: String, progress: (Double) -> Unit, unpack: suspend (InputStream) -> Unit) {
        var unpackError: Throwable? = null
        try {
            fetcher.fetchAndUnpack(source, file(source), title, progress) { input ->
                try {
                    unpack(input)
                } catch (e: Throwable) {
                    unpackError = e
                    throw e
                }
            }
        } catch (e: Throwable) {
            // The bytes themselves can't be unpacked: going on from them would fail the same
            // way every time. (When the download stops, that error is thrown, not unpack's.)
            if (e !is CancellationException && unpackError != null && generateSequence(e) { it.cause }.any { it === unpackError }) discard(source)
            throw e
        }
    }

    /** Deletes what has arrived of [source]. */
    fun discard(source: ModelSource) {
        val file = file(source)
        FileCheck.discard(file)
        File(file.path + ".part").delete()
        File(file.path + ".part.from").delete()
    }

    private fun file(source: ModelSource) = File(dir, source.url.substringAfterLast('/'))

    companion object {
        private const val NOTIFICATION_ID = 3

        // Holds the application context, which lives as long as the process does.
        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: ModelDownloads? = null
        fun get(context: Context): ModelDownloads =
            instance ?: synchronized(this) { instance ?: create(context.applicationContext).also { instance = it } }

        private fun create(context: Context): ModelDownloads {
            // A check that can't read its file (deleted meanwhile) must not close the app.
            val onError = CoroutineExceptionHandler { _, e -> DebugLog.w("ModelDownloads", "check failed", e) }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + onError)
            val keepAlive = NotificationKeepAlive(
                context,
                R.drawable.ic_download,
                context.getString(R.string.download_channel),
                context.getString(R.string.download_text),
                NOTIFICATION_ID,
            )
            return ModelDownloads(File(context.filesDir, "downloads"), ModelFetcher(scope, keepAlive), BlindLoad(scope))
        }
    }
}
