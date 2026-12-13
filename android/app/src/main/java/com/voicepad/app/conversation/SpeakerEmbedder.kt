package com.voicepad.app.conversation

import android.content.Context
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.voicepad.app.CrashGuard
import com.voicepad.app.R
import com.voicepad.app.audio.AudioRecorder
import com.voicepad.app.transcription.InstallSource
import com.voicepad.app.transcription.ModelDownloads
import com.voicepad.app.transcription.ModelFolder
import com.voicepad.models.DamagedModelException
import com.voicepad.models.FileCheck
import com.voicepad.models.ModelFile
import com.voicepad.models.ModelSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Turns a stretch of speech into a voice fingerprint (speaker embedding) with
 * 3D-Speaker's CAM++ model, trained on Chinese and English speech (~28 MB,
 * downloaded once). Not thread-safe; callers serialise access.
 */
class SpeakerEmbedder private constructor(private val extractor: SpeakerEmbeddingExtractor) {

    /** The fingerprint of [samples] (16 kHz mono), or null if too short to tell. */
    fun embed(samples: FloatArray): FloatArray? {
        if (samples.size < MIN_SAMPLES) return null
        val stream = extractor.createStream()
        try {
            stream.acceptWaveform(samples, AudioRecorder.SAMPLE_RATE)
            stream.inputFinished()
            if (!extractor.isReady(stream)) return null
            return extractor.compute(stream)
        } finally {
            stream.release()
        }
    }

    fun release() = extractor.release()

    companion object {
        private val SOURCE = ModelSource(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/" +
                "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx",
            bytes = 28_281_165,
            sha256 = "53cab20ba8f2eb2f6e2d89ecc18e88ef3222169b61b4419cbc13666744a4574b",
        )
        const val SIZE_LABEL = "28 MB"

        /** Shorter speech gives fingerprints too noisy to trust. */
        val MIN_SAMPLES = AudioRecorder.SAMPLE_RATE

        private fun file(context: Context) = File(context.filesDir, "models/speaker/campplus_zh_en.onnx")

        fun isInstalled(context: Context) = file(context).exists()

        private fun modelFile(context: Context) = ModelFile(file(context), SOURCE.sha256)

        /** Whether the app closed while using a model that hadn't been checked yet: a damaged file may be why. */
        fun closedUnchecked(context: Context) = ModelDownloads.get(context).blind.closedUnchecked(listOf(modelFile(context)))

        /** The model folder's copy turned out damaged: download instead, and replace it. */
        @Volatile private var folderCopyDamaged = false

        /**
         * Installs the model if needed, then loads it. [progress] reports 0..1.
         * [onSource] says whether the model comes from the user's model folder
         * ([InstallSource.LOCAL]) or is being downloaded
         * ([InstallSource.NETWORK]), so the UI can be worded "installing"
         * instead of "downloading"; a caller that never hears it should assume
         * the network. [onSource] comes before [progress] so the
         * trailing-lambda call style keeps binding to the progress callback.
         *
         * A file from the folder or an older version is checked while it is
         * already in use. [onDamaged] runs if it was damaged; it's deleted by
         * then, so stop using the model and load it again.
         */
        suspend fun load(
            context: Context,
            onSource: (InstallSource) -> Unit = {},
            onDamaged: suspend () -> Unit,
            progress: (Double) -> Unit,
        ): SpeakerEmbedder {
            install(context, onSource, progress)
            return try {
                open(context, onDamaged)
            } catch (e: DamagedModelException) {
                folderCopyDamaged = true
                install(context, onSource, progress)
                open(context, onDamaged)
            }
        }

        /**
         * Installs the model if needed and waits until it was found whole, replacing a damaged one.
         * For the trip check, whose answer has to hold once there's no network.
         */
        suspend fun installWhole(context: Context, progress: (Double) -> Unit) {
            install(context, {}, progress)
            val whole = withContext(Dispatchers.IO) { FileCheck.check(file(context), SOURCE.sha256) }
            if (whole) return
            FileCheck.discard(file(context))
            folderCopyDamaged = true
            install(context, {}, progress)
        }

        private suspend fun open(context: Context, onDamaged: suspend () -> Unit): SpeakerEmbedder {
            val model = withContext(Dispatchers.IO) { modelFile(context) }
            return ModelDownloads.get(context).blind.load(
                listOf(model),
                onDamaged = { folderCopyDamaged = true; onDamaged() },
            ) {
                withContext(Dispatchers.Default) {
                    CrashGuard.during(CrashGuard.Risky.VOICE_ID) { SpeakerEmbedder(
                        SpeakerEmbeddingExtractor(
                            config = SpeakerEmbeddingExtractorConfig(model = model.file.absolutePath, numThreads = 2),
                        )
                    ) }
                }
            }
        }

        private suspend fun install(context: Context, onSource: (InstallSource) -> Unit, progress: (Double) -> Unit) {
            val target = file(context)
            if (target.exists()) return
            val folder = ModelFolder.get(context)
            val path = "models/speaker/${target.name}"
            if (!folderCopyDamaged && withContext(Dispatchers.IO) { folder.restore(path, target) }) {
                onSource(InstallSource.LOCAL)
                return
            }
            onSource(InstallSource.NETWORK)
            val title = context.getString(R.string.download_voice_model)
            val fetched = ModelDownloads.get(context).fetcher.fetch(SOURCE, target, title, progress)
            // It was hashed while it arrived, so this is no wait.
            check(fetched.whole.await()) { "The voice model arrived damaged. Try again." }
            folder.saveLater(path, target, replace = folderCopyDamaged)
        }
    }
}
