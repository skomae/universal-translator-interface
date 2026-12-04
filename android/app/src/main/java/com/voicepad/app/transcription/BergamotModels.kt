package com.voicepad.app.transcription

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Unpacks the bundled Bergamot model files from `assets/bergamot/` into
 * `files/bergamot/` once, so the native engine can read them from the
 * filesystem (it takes a YAML path, not a stream). A marker file stops the
 * copy being repeated.
 */
object BergamotModels {
    private const val ASSET_DIR = "bergamot"
    private const val MARKER = ".complete"

    private val mutex = Mutex()

    /** Where the unpacked models live (also the dir the YAML paths resolve against). */
    fun dir(context: Context): File = File(context.filesDir, ASSET_DIR)

    /** True when the models were already unpacked. */
    fun isUnpacked(context: Context): Boolean = File(dir(context), MARKER).exists()

    /**
     * True when Bergamot can work: either the models are already unpacked, or
     * this build bundles them in assets (so [ensureUnpacked] will succeed).
     */
    fun isAvailable(context: Context): Boolean =
        isUnpacked(context) ||
            runCatching { context.assets.list(ASSET_DIR)?.isNotEmpty() == true }.getOrDefault(false)

    /**
     * Copies `assets/bergamot` into `files/bergamot` the first time and
     * marks it done. Returns true when the models are ready afterwards; false
     * when no assets are bundled (they are fetched at build time only, so an
     * un-bundled build has nothing to unpack).
     */
    suspend fun ensureUnpacked(context: Context): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val target = dir(context)
            if (File(target, MARKER).exists()) return@withLock true
            val names = runCatching { context.assets.list(ASSET_DIR) }.getOrNull() ?: return@withLock false
            if (names.isEmpty()) return@withLock false
            target.mkdirs()
            val ok = names.all { name ->
                runCatching {
                    context.assets.open("$ASSET_DIR/$name").use { input ->
                        File(target, name).outputStream().use { input.copyTo(it) }
                    }
                    true
                }.getOrDefault(false)
            }
            if (ok) File(target, MARKER).writeText("unpacked")
            ok
        }
    }

    /** Absolute path to the config YAML for a pair ("zhen" = zh→en, "enzh" = en→zh). */
    fun configPath(context: Context, pair: String): String =
        File(dir(context), "config.$pair.yml").absolutePath
}
