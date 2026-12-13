package com.voicepad.app.transcription

import android.content.Context
import com.voicepad.models.ModelSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/** Where an install's files come from: the phone already has them, or they're being fetched. */
enum class InstallSource { LOCAL, NETWORK }

/** Downloads and unpacks sherpa-onnx model archives into app storage. */
class ModelManager(private val context: Context) {
    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val downloads = ModelDownloads.get(context)
    /** One install per archive: a cancelled one may still be stopping when the next begins. */
    private val installing = ConcurrentHashMap<String, Mutex>()

    fun directory(choice: EngineChoice) = directory(choice.archive)

    /** Folder of the model unpacked from the release asset [archive]. */
    fun directory(archive: String) = File(modelsDir, archive)

    fun isInstalled(choice: EngineChoice) = choice.components.all { isInstalled(it.archive) }

    fun isInstalled(archive: String) = File(directory(archive), MARKER).exists()

    /** Deletes [choice]'s model folders (e.g. after they failed to load) so they download fresh. */
    fun discard(choice: EngineChoice) = choice.components.forEach { discard(it.archive) }

    fun discard(archive: String) = directory(archive).deleteRecursively()

    /**
     * Installs every archive [choice] needs; [progress] reports 0..1 across all
     * of them. [onSource] says where each archive comes from — already on the
     * phone (the user's model folder, or the APK's assets) or being downloaded
     * — so the UI can be worded "installing" instead of "downloading". It
     * fires when the source settles, before that archive's progress starts; a
     * local attempt that turns out damaged is followed by the next source's
     * report. A caller that never hears it should assume the network.
     *
     * [onSource] comes before [progress] so the trailing-lambda call style
     * keeps binding to the progress callback.
     */
    suspend fun install(choice: EngineChoice, onSource: (InstallSource) -> Unit = {}, progress: (Double) -> Unit) {
        val parts = choice.components
        parts.forEachIndexed { i, part ->
            installOne(part, onSource) { p -> progress((i + p) / parts.size) }
        }
        progress(1.0)
    }

    private suspend fun installOne(choice: EngineChoice, onSource: (InstallSource) -> Unit, progress: (Double) -> Unit) =
        install(choice.archive, choice.source, choice.shortName, ::wanted, progress, onSource)

    /**
     * Installs the model for [archive], in the order that avoids the network:
     * an unpacked copy in the user's model folder, a raw `.tar.bz2` dropped in
     * that folder, the copy bundled in the APK, then the `.tar.bz2` at [source].
     *
     * Only the files [keep] accepts (by path below the archive's top folder)
     * are kept. [title] names the model in the download notification.
     * [progress] reports 0..1. [onSource] reports where the files come from as
     * each source settles: [InstallSource.LOCAL] once the
     * model-folder copy, the folder's `.tar.bz2` or the APK asset is in hand,
     * [InstallSource.NETWORK] before the download from [source]. A source that
     * turns out damaged is followed by the next one's report.
     */
    suspend fun install(
        archive: String,
        source: ModelSource,
        title: String,
        keep: (String) -> Boolean,
        progress: (Double) -> Unit,
        onSource: (InstallSource) -> Unit = {},
    ) = installing.getOrPut(archive) { Mutex() }.withLock {
        if (isInstalled(archive)) return@withLock
        installFromBestSource(archive, source, title, keep, progress, onSource)
        // Installed another way, the start of an earlier download is no longer needed.
        downloads.discard(source)
    }

    private suspend fun installFromBestSource(
        archive: String,
        source: ModelSource,
        title: String,
        keep: (String) -> Boolean,
        progress: (Double) -> Unit,
        onSource: (InstallSource) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val target = directory(archive)
        val folder = ModelFolder.get(context)
        // A copy kept in the user's model folder (e.g. from before a reinstall) beats downloading.
        if (folder.restore(ModelArchivePaths.directory(ModelArchivePaths.MODELS, archive), target)) {
            onSource(InstallSource.LOCAL)
            progress(1.0)
            return@withContext
        }
        // One .tar.bz2 copied into that folder by hand: the way in when the
        // download site can't be reached. Unpacked exactly as a download is.
        if (installFromFolderArchive(archive, target, keep, folder, progress, onSource)) {
            progress(1.0)
            return@withContext
        }
        target.deleteRecursively()
        target.mkdirs()

        // Bundled in the APK? Unpack straight from assets: a fresh install then
        // needs no network at all (the release APK ships the universal model).
        val assetPath = "models/$archive.tar.bz2"
        val assetFd = runCatching { context.assets.openFd(assetPath) }.getOrNull()
        if (assetFd != null) {
            onSource(InstallSource.LOCAL)
            val total = runCatching { assetFd.length }.getOrDefault(0L)
            val counting = CountingInputStream(context.assets.open(assetPath).buffered(1 shl 16)) { read ->
                if (total > 0) progress((read.toDouble() / total).coerceAtMost(0.999))
            }
            try {
                counting.use { TarBz2.unpack(it, target, keep) }
            } finally {
                assetFd.close()
            }
            finish(archive, target, folder)
            progress(1.0)
            return@withContext
        }

        onSource(InstallSource.NETWORK)
        try {
            downloads.fetchAndUnpack(source, title, progress) { input ->
                // Runs again if the download has to start over.
                target.deleteRecursively()
                target.mkdirs()
                TarBz2.unpack(input, target, keep)
            }
        } catch (e: Throwable) {
            // What was downloaded is kept; unpacking begins again from that.
            target.deleteRecursively()
            throw e
        }
        finish(archive, target, folder)
        progress(1.0)
    }

    /**
     * Unpacks `models/<archive>.tar.bz2` from the user's folder into [target],
     * then mirrors the result back as the unpacked directory, so the next
     * install takes the fast path above.
     *
     * False when the folder holds no such file, or it can't be unpacked: the
     * caller moves on to the bundled copy or the download. [onSource] hears
     * [InstallSource.LOCAL] once the file is in hand and unpacking begins.
     */
    private suspend fun installFromFolderArchive(
        archive: String,
        target: File,
        keep: (String) -> Boolean,
        folder: ModelFolder,
        progress: (Double) -> Unit,
        onSource: (InstallSource) -> Unit,
    ): Boolean {
        val raw = File(context.cacheDir, "$archive.tar.bz2")
        raw.delete()
        // A single file: the folder copies it by its path, no listing needed.
        if (!folder.restore(ModelArchivePaths.rawArchive(ModelArchivePaths.MODELS, archive), raw, writeMarker = false)) return false
        // The archive is on the phone now: unpacking, not fetching. A damaged
        // unpack still falls through to the download, which reports NETWORK.
        onSource(InstallSource.LOCAL)
        return try {
            target.deleteRecursively()
            target.mkdirs()
            val total = raw.length()
            val counting = CountingInputStream(raw.inputStream().buffered(1 shl 16)) { read ->
                if (total > 0) progress((read.toDouble() / total).coerceAtMost(0.999))
            }
            counting.use { TarBz2.unpack(it, target, keep) }
            check(target.listFiles()?.isNotEmpty() == true) { "The archive held no model files." }
            finish(archive, target, folder)
            true
        } catch (e: Throwable) {
            // Damaged, or not one of ours: leave nothing half-installed and download instead.
            target.deleteRecursively()
            false
        } finally {
            raw.delete()
        }
    }

    /** Writes the marker last, then copies the model into the user's folder for next time. */
    private fun finish(archive: String, target: File, folder: ModelFolder) {
        File(target, MARKER).writeText(archive)
        folder.saveLater(ModelArchivePaths.directory(ModelArchivePaths.MODELS, archive), target)
    }

    private fun wanted(path: String): Boolean =
        path.endsWith("tokens.txt") || path.endsWith(".int8.onnx")

    private class CountingInputStream(
        input: InputStream,
        private val onRead: (Long) -> Unit,
    ) : FilterInputStream(input) {
        private var count = 0L
        private var lastReported = 0L

        override fun read(): Int = super.read().also { if (it >= 0) advance(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) advance(it.toLong()) }

        private fun advance(n: Long) {
            count += n
            if (count - lastReported > 512 * 1024) {
                lastReported = count
                onRead(count)
            }
        }
    }

    private companion object {
        /** Marks a model directory as whole; written last. */
        const val MARKER = ".complete"
    }
}
