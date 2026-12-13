package com.voicepad.app.transcription

import android.content.Context
import com.voicepad.app.CrashGuard
import com.voicepad.app.DebugLog
import com.voicepad.engine.Npu
import com.voicepad.engine.Qwen3Asr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Whether this phone's Hexagon NPU may run speech recognition. voicepad-core's
 * [Npu] holds the rules: only chips it was tested on (the Find N6's
 * Snapdragon 8 Elite Gen 5 today), because the NPU's driver closes the app
 * instead of returning an error when anything is wrong.
 */
object NpuGate {
    @Volatile private var supported: Boolean? = null

    fun isSupported(context: Context): Boolean = supported ?: check(context).also { supported = it }

    /** The chip, for the trip check ("SM8850"), or null before Android 12. */
    val chip: String? get() = runCatching { Npu.chip }.getOrNull()

    private fun check(context: Context): Boolean {
        val chip = chip
        // Checked first, so no other phone even loads the NPU library.
        if (!Npu.allowsChip(chip)) return false
        // Shouldn't be able to crash, but it runs at every start: if it ever did,
        // the app would otherwise never open again.
        val arch = runCatching { CrashGuard.during(CrashGuard.Risky.NPU_ASR) { Npu.arch(context) } }.getOrElse { e ->
            DebugLog.w("NpuGate", "couldn't ask about the NPU", e)
            -1
        }
        return Npu.allows(chip, arch).also {
            DebugLog.i("NpuGate", "chip $chip, NPU v$arch: ${if (it) "supported" else "not supported"}")
        }
    }
}

/**
 * Qwen3-ASR 0.6B on the NPU (about 1 GB, from Hugging Face, which is blocked in
 * mainland China: download it before travelling). Every call is marked with
 * [CrashGuard], so a driver crash turns into an offer to use the CPU models at
 * the next start. Not thread-safe: the caller runs one call at a time.
 */
class Qwen3NpuEngine private constructor(private val model: Qwen3Asr) {
    fun transcribe(samples: FloatArray): Transcript {
        val reply = CrashGuard.during(CrashGuard.Risky.NPU_ASR) { model.transcribe(samples) }
            ?: error("The NPU stopped before it finished.")
        return Transcript(reply.text, reply.language, DISPLAY_NAME)
    }

    fun release() = CrashGuard.during(CrashGuard.Risky.NPU_ASR) { model.release() }

    companion object {
        const val DISPLAY_NAME = "Qwen3-ASR (NPU)"
        /** Longest clip it takes in one call; longer turns go to the CPU model. */
        const val MAX_SECONDS = Qwen3Asr.MAX_SECONDS
        /** The NPU's fixed cost isn't worth it for a cough. */
        const val MIN_SECONDS = 0.3

        fun create(context: Context, modelDir: File): Qwen3NpuEngine {
            check(NpuGate.isSupported(context)) { "This phone's NPU isn't supported." }
            return Qwen3NpuEngine(CrashGuard.during(CrashGuard.Risky.NPU_ASR) { Qwen3Asr.load(context, modelDir) })
        }
    }
}

/**
 * The NPU model's two GGUF files, in `files/models/qwen3-asr-npu`. Checked by
 * size and SHA-256 after downloading; kept in (and restored from) the user's
 * model folder like every other model, so a reinstall doesn't need the network.
 */
class NpuModelFiles(private val context: Context) {
    val directory: File get() = File(context.filesDir, "models/$FOLDER")

    /** Both files are here at their full size, and were verified when they arrived. */
    fun isInstalled(): Boolean = File(directory, MARKER).exists() &&
        Qwen3Asr.FILES.all { File(directory, it.name).length() == it.bytes }

    val totalBytes: Long get() = Qwen3Asr.FILES.sumOf { it.bytes }

    fun discard() = directory.deleteRecursively()

    /**
     * Restores the files from the model folder, or downloads them; [progress]
     * reports 0..1. [onSource] says which, as with the other models. Throws if
     * a file can't be fetched or doesn't match its checksum.
     */
    suspend fun install(onSource: (InstallSource) -> Unit = {}, progress: (Double) -> Unit) = withContext(Dispatchers.IO) {
        if (isInstalled()) return@withContext
        val folder = ModelFolder.get(context)
        val path = ModelArchivePaths.directory(ModelArchivePaths.MODELS, FOLDER)
        if (folder.restore(path, directory) && Qwen3Asr.FILES.all { File(directory, it.name).length() == it.bytes }) {
            onSource(InstallSource.LOCAL)
            File(directory, MARKER).writeText("restored")
            progress(1.0)
            return@withContext
        }
        File(directory, MARKER).delete()
        directory.mkdirs()
        onSource(InstallSource.NETWORK)
        val total = totalBytes.toDouble()
        var before = 0L
        for (file in Qwen3Asr.FILES) {
            val target = File(directory, file.name)
            if (target.length() != file.bytes || sha256(target) != file.sha256) {
                download(file.url, target, file.bytes) { got -> progress(((before + got) / total).coerceAtMost(0.999)) }
                val sha = sha256(target)
                if (sha != file.sha256) {
                    target.delete()
                    error("${file.name} didn't download correctly (checksum mismatch). Try again.")
                }
            }
            before += file.bytes
        }
        File(directory, MARKER).writeText("verified")
        folder.saveLater(path, directory)
        progress(1.0)
    }

    /** Downloads [url] into [target], resuming a partial `.part` file where the server allows it. */
    private suspend fun download(url: String, target: File, expected: Long, progress: (Long) -> Unit) {
        val part = File(target.path + ".part")
        val have = part.length().takeIf { part.exists() && it < expected } ?: 0L
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
        try {
            val code = connection.responseCode
            check(code == 200 || code == 206) { "NPU model download failed (HTTP $code)." }
            val append = code == 206 && have > 0
            var read = if (append) have else 0L
            var reported = 0L
            connection.inputStream.buffered(1 shl 16).use { input ->
                java.io.FileOutputStream(part, append).use { out ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        read += n
                        if (read - reported > 1 shl 20) {
                            reported = read
                            progress(read)
                        }
                    }
                    out.fd.sync()
                }
            }
            check(part.length() == expected) { "NPU model download was cut off. Try again." }
            target.delete()
            check(part.renameTo(target)) { "Couldn't save the NPU model." }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String? {
        if (!file.exists()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 16).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val FOLDER = "qwen3-asr-npu"
        private const val MARKER = ".complete"
        const val APPROXIMATE_SIZE = "~1 GB download"
    }
}
