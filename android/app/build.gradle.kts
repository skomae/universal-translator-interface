import java.io.File
import java.net.URI
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// ---------------------------------------------------------------------------
// Model artifacts: one gitignored local cache, never the repository
// ---------------------------------------------------------------------------
// A bundled build ships ~975 MB of model packs — the sherpa-onnx ASR archives,
// the two TTS voices, the Bergamot zh<->en NMT models — plus the 52 MB
// sherpa-onnx AAR library (1.6 GB of packs with whisper turbo). None of it is committed (see .gitignore): the
// repository stays small, and -PbundleModel=true fetches it at build time.
//
// Fetching it again for every clean tree is the expensive half: the packs come
// from GitHub Releases and Mozilla's storage bucket, both unreachable on a
// China network, and a cold fetch is a gigabyte on a phone tether. So every
// fetch lands in a local cache first and the build takes the file from there:
//
//   models/asr/<archive>.tar.bz2      ASR archives   -> assets/models/
//   models/voices/<archive>.tar.bz2   TTS voices     -> assets/voices/
//   models/bergamot/<name>            Bergamot NMT   -> assets/bergamot/
//   models/vad/silero_vad.onnx        VAD            -> assets/
//   models/libs/sherpa-onnx-*.aar     speech library -> app/libs/
//   models/libs/voicepad-models-*.aar downloader     -> app/libs/
//
// A file already cached is hard-linked into the asset dir (copied across
// volumes), so a fresh worktree, `git clean -xdf` or a deleted APK costs no
// download. Share one cache between checkouts with -PmodelCache=/path/to/models
// or UNIVERSAL_MODEL_CACHE=/path/to/models.
//
// None of it is required to build. A build that doesn't ask for bundled packs
// (the default, and the lite APK CI publishes) never touches any of it; with
// -PbundleModel=true a pack that is neither cached nor downloadable fails the
// fetch rather than shipping an APK that lies about being offline-capable.
// Only the two AARs are needed to compile at all.
val modelCache: File = run {
    val override = (findProperty("modelCache") as String?) ?: System.getenv("UNIVERSAL_MODEL_CACHE")
    if (override.isNullOrBlank()) rootProject.file("models")
    else File(override).let { if (it.isAbsolute) it else rootProject.file(it.path) }
}

/**
 * Places [cacheFile] at [dest]: a hard link when the volume allows one (same
 * filesystem, so 1.2 GB of packs costs no second copy), else a copy. False when
 * the cache has nothing for it, so the caller fetches.
 */
fun fromCache(cacheFile: File, dest: File): Boolean {
    if (!cacheFile.isFile || cacheFile.length() == 0L) return false
    dest.parentFile.mkdirs()
    val tmp = File(dest.path + ".part")
    tmp.delete()
    val linked = runCatching { Files.createLink(tmp.toPath(), cacheFile.toPath()) }.isSuccess
    if (!linked) cacheFile.copyTo(tmp, overwrite = true)
    check(tmp.length() == cacheFile.length()) { "Short copy of ${cacheFile.name} into ${dest.path}" }
    return tmp.renameTo(dest) || tmp.copyTo(dest, overwrite = true).let { tmp.delete(); true }
}

/** Downloads [url] to [file] via a `.part` sibling, so a killed build leaves nothing half-written. */
fun download(url: String, file: File, gzip: Boolean = false) {
    file.parentFile.mkdirs()
    val tmp = File(file.path + ".part")
    logger.lifecycle("Downloading $url")
    tmp.delete()
    try {
        URI(url).toURL().openStream().use { input ->
            if (gzip) GZIPInputStream(input).use { gz -> tmp.outputStream().use { gz.copyTo(it) } }
            else input.use { src -> tmp.outputStream().use { src.copyTo(it) } }
        }
        check(tmp.length() > 0L) { "$url returned an empty file" }
        check(tmp.renameTo(file) || tmp.copyTo(file, overwrite = true).let { tmp.delete(); true }) {
            "Could not write ${file.path}"
        }
    } catch (e: Throwable) {
        tmp.delete()
        throw e
    }
}

/**
 * Puts [url]'s contents at [dest], going through the local model cache: cached
 * copy first (no network), otherwise download once into the cache, then link it
 * into place. A cache directory that cannot be written to only skips the
 * caching, not the download.
 */
fun provision(url: String, cacheFile: File, dest: File, gzip: Boolean = false) {
    if (fromCache(cacheFile, dest)) {
        logger.lifecycle("${dest.name} from local model cache (${cacheFile.parent})")
        return
    }
    val dir = cacheFile.parentFile
    if (!(dir.mkdirs() || dir.isDirectory) || !dir.canWrite()) {
        logger.warn("Model cache $dir is not writable; downloading ${dest.name} without caching it")
        download(url, dest, gzip)
        return
    }
    download(url, cacheFile, gzip)
    check(fromCache(cacheFile, dest)) { "Could not place ${dest.path} from ${cacheFile.path}" }
}

// sherpa-onnx (on-device Whisper / Parakeet) ships as an AAR on GitHub
// Releases rather than Maven, so fetch it once into app/libs.
val sherpaOnnxVersion = "2.0.3"
val sherpaOnnxAar = layout.projectDirectory.file("libs/sherpa-onnx-$sherpaOnnxVersion.aar")

val downloadSherpaOnnx by tasks.registering {
    description = "Downloads the sherpa-onnx Android library."
    val target = sherpaOnnxAar.asFile
    outputs.file(target)
    onlyIf { target.length() == 0L }
    doLast {
        provision(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/sherpa-onnx-$sherpaOnnxVersion.aar",
            File(modelCache, "libs/sherpa-onnx-$sherpaOnnxVersion.aar"),
            target,
        )
    }
}

// voicepad-core's Android engine (skomae/voicepad-core, android/engine): Qwen3-ASR
// on the Snapdragon NPU, plus llama.cpp. Pinned by version and SHA-256, the same
// way VoicePad takes it; change both together.
val engineVersion = "0.2.1"
val engineSha256 = "893b3fc1135fcfcd0859339b2b22431e54a989bb194353ada4cb7417c7451681"
val engineAar = layout.projectDirectory.file("libs/voicepad-engine-$engineVersion.aar")

val downloadEngine by tasks.registering {
    description = "Downloads the shared on-device model library (NPU speech recognition)."
    val target = engineAar.asFile
    outputs.file(target)
    onlyIf { target.length() == 0L }
    doLast {
        provision(
            "https://github.com/skomae/voicepad-core/releases/download/engine-v$engineVersion/${target.name}",
            File(modelCache, "libs/${target.name}"),
            target,
        )
        val sha = MessageDigest.getInstance("SHA-256").digest(target.readBytes()).joinToString("") { "%02x".format(it) }
        if (sha != engineSha256) {
            target.delete()
            throw GradleException("${target.name} isn't the expected file: SHA-256 $sha, not $engineSha256.")
        }
    }
}

// Model downloads that survive a dropped connection or a closed app, shared
// with the sibling apps. Fetched like the library above, against a pinned hash.
val modelsLibraryVersion = "0.2.0"
val modelsLibrarySha256 = "c4358aab20fa85f7d16542a6ed3c714dde37581d6e2c8ac531d31207584ab29b"
val modelsLibraryAar = layout.projectDirectory.file("libs/voicepad-models-$modelsLibraryVersion.aar")

val downloadModelsLibrary by tasks.registering {
    description = "Downloads the shared model download library."
    val target = modelsLibraryAar.asFile
    outputs.file(target)
    onlyIf { target.length() == 0L }
    doLast {
        val cached = File(modelCache, "libs/${target.name}")
        if (cached.isFile && sha256(cached) != modelsLibrarySha256) cached.delete()
        provision(
            "https://github.com/skomae/voicepad-core/releases/download/models-v$modelsLibraryVersion/${target.name}",
            cached,
            target,
        )
        val actual = sha256(target)
        if (actual != modelsLibrarySha256) {
            target.delete()
            cached.delete()
            error("${target.name} isn't the expected file: SHA-256 $actual, not $modelsLibrarySha256.")
        }
    }
}

// The shared microphone recorder (skomae/voicepad-core, android/recorder): capture,
// pause/resume, a stalled stream rebuilt, file splitting, and the warning when another
// app has the microphone. No native code. Pinned by version and SHA-256 together.
val recorderVersion = "0.1.0"
val recorderSha256 = "49dafa457bd9484f17612ffa731c669fb7ad58cb57d2f13986d5796e70262660"
val recorderAar = layout.projectDirectory.file("libs/voicepad-recorder-$recorderVersion.aar")

val downloadRecorder by tasks.registering {
    description = "Downloads the shared microphone recorder library."
    val target = recorderAar.asFile
    outputs.file(target)
    onlyIf { target.length() == 0L }
    doLast {
        val cached = File(modelCache, "libs/${target.name}")
        if (cached.isFile && sha256(cached) != recorderSha256) cached.delete()
        provision(
            "https://github.com/skomae/voicepad-core/releases/download/recorder-v$recorderVersion/${target.name}",
            cached,
            target,
        )
        val actual = sha256(target)
        if (actual != recorderSha256) {
            target.delete()
            cached.delete()
            error("${target.name} isn't the expected file: SHA-256 $actual, not $recorderSha256.")
        }
    }
}

// Silero voice-activity detector (MIT, ~640 KB), bundled so silence trimming
// and pause detection work offline from the very first utterance.
val sileroVad = layout.projectDirectory.file("src/main/assets/silero_vad.onnx")
val downloadSileroVad by tasks.registering {
    description = "Downloads the Silero VAD model into assets."
    val target = sileroVad.asFile
    outputs.file(target)
    onlyIf { target.length() == 0L }
    doLast {
        provision(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
            File(modelCache, "vad/silero_vad.onnx"),
            target,
        )
    }
}

// The on-device speech models bundled into the release APK so a fresh install
// in a network-restricted place (China, a de-Googled phone) transcribes with no
// download at all. SenseVoice + Parakeet cover the zh<->en pair, the
// predominant use case. Universal (all-languages) mode still downloads
// Whisper turbo on first use. Only fetched when -PbundleModel=true is passed
// (CI does); local debug builds stay small and quick, and install() falls back
// to the download URL when the asset is absent. Fetched archives are kept in
// the local model cache (models/asr/), so a rebuild never downloads them again.
val bundleAsrModel = (findProperty("bundleModel") as String?)?.toBoolean() ?: false
// -PbundleUniversal=true also bundles Whisper turbo so universal (all-languages)
// mode is offline too; the plain full APK bundles only the zh<->en pair.
val bundleUniversal = (findProperty("bundleUniversal") as String?)?.toBoolean() ?: false
val bundledAsrArchives = buildList {
    add("sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2")
    add("sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2")
    if (bundleUniversal) add("sherpa-onnx-whisper-turbo.tar.bz2")
}
val downloadBundledAsrModel by tasks.registering {
    description = "Fetches the bundled ASR models into assets for offline first run."
    val targets = bundledAsrArchives.map {
        layout.projectDirectory.file("src/main/assets/models/$it").asFile
    }
    outputs.files(targets)
    onlyIf { bundleAsrModel && targets.any { it.length() == 0L } }
    doLast {
        for (archive in bundledAsrArchives) {
            val target = File(layout.projectDirectory.asFile, "src/main/assets/models/$archive")
            if (target.length() > 0L) continue
            provision(
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$archive",
                File(modelCache, "asr/$archive"),
                target,
            )
        }
    }
}

// The on-device voices bundled in the full build (-PbundleModel=true) so the
// APK can speak with no download at all; the lite build fetches them on first
// use. MeloTTS reads Chinese, Cantonese (via the yue->zh mapping) and
// English, so it covers both sides of the pair. Kitten — the tiny dedicated
// English voice — is deliberately NOT bundled (proprietary): it stays in the
// catalog as an optional download from Settings, with its dictionary fetched
// alongside. Kept as the raw .tar.bz2 (noCompress below) so install() can
// stream them through the same unpacker as a download.
val bundledVoiceArchives = listOf(
    "vits-melo-tts-zh_en.tar.bz2",
)
val downloadBundledVoices by tasks.registering {
    description = "Fetches the bundled voices into assets for offline speech."
    val targets = bundledVoiceArchives.map {
        layout.projectDirectory.file("src/main/assets/voices/$it").asFile
    }
    outputs.files(targets)
    onlyIf { bundleAsrModel && targets.any { it.length() == 0L } }
    doLast {
        for (archive in bundledVoiceArchives) {
            val target = File(layout.projectDirectory.asFile, "src/main/assets/voices/$archive")
            if (target.length() > 0L) continue
            provision(
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archive",
                File(modelCache, "voices/$archive"),
                target,
            )
        }
    }
}

// Bergamot (Marian) NMT models for fully-offline Chinese <-> English. ~121 MB
// uncompressed, so they're fetched only when -PbundleModel=true (CI does); local
// debug builds stay small and the runtime falls back to ML Kit when the asset
// is absent. The decompressed files are kept in the local model cache
// (models/bergamot/) so they're downloaded and gunzipped once, and the two
// config YAMLs are written alongside them in assets.
val bundledBergamotDir = layout.projectDirectory.dir("src/main/assets/bergamot")

val bergamotConfigEnzh = """
models:
  - model.enzh.intgemm.alphas.bin
vocabs:
  - srcvocab.enzh.spm
  - trgvocab.enzh.spm
shortlist:
  - lex.50.50.enzh.s2t.bin
  - false
beam-size: 1
normalize: 1.0
word-penalty: 0
max-length-break: 128
mini-batch-words: 1024
workspace: 128
max-length-factor: 2.0
skip-cost: true
cpu-threads: 0
quiet: false
quiet-translation: false
gemm-precision: int8shiftAlphaAll
alignment: soft
""".trimIndent() + "\n"

val bergamotConfigZhen = """
models:
  - model.zhen.intgemm.alphas.bin
vocabs:
  - vocab.zhen.spm
  - vocab.zhen.spm
shortlist:
  - lex.50.50.zhen.s2t.bin
  - false
beam-size: 1
normalize: 1.0
word-penalty: 0
max-length-break: 128
mini-batch-words: 1024
workspace: 128
max-length-factor: 2.0
skip-cost: true
cpu-threads: 0
quiet: false
quiet-translation: false
gemm-precision: int8shiftAlphaAll
alignment: soft
""".trimIndent() + "\n"

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

val downloadBundledBergamotModels by tasks.registering {
    description = "Fetches the Bergamot zh<->en models into assets for offline translation."
    val target = bundledBergamotDir.asFile
    outputs.dir(target)
    onlyIf { bundleAsrModel }
    doLast {
        target.mkdirs()
        // name -> download URL (each .gz is decompressed into the cache, then
        // hard-linked into the asset dir).
        val files = mapOf(
            "model.enzh.intgemm.alphas.bin" to "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/en-zh/cjk_split_vocab_e3B-g-FeQSyTW33DUj2Btw/exported/model.enzh.intgemm.alphas.bin.gz",
            "srcvocab.enzh.spm" to "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/en-zh/cjk_split_vocab_e3B-g-FeQSyTW33DUj2Btw/exported/srcvocab.enzh.spm.gz",
            "trgvocab.enzh.spm" to "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/en-zh/cjk_split_vocab_e3B-g-FeQSyTW33DUj2Btw/exported/trgvocab.enzh.spm.gz",
            "lex.50.50.enzh.s2t.bin" to "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/en-zh/cjk_split_vocab_e3B-g-FeQSyTW33DUj2Btw/exported/lex.50.50.enzh.s2t.bin.gz",
            "model.zhen.intgemm.alphas.bin" to "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/zh-en/cjk_icu_base_LQeOIbF7Sbq3XA8lsRPotw/exported/model.zhen.intgemm.alphas.bin.gz",
            "vocab.zhen.spm" to "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/zh-en/cjk_icu_base_LQeOIbF7Sbq3XA8lsRPotw/exported/vocab.zhen.spm.gz",
            "lex.50.50.zhen.s2t.bin" to "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/models/zh-en/cjk_icu_base_LQeOIbF7Sbq3XA8lsRPotw/exported/lex.50.50.zhen.s2t.bin.gz",
        )
        // Uncompressed sha256 for the two model files, from the registry (the
        // vocab/lex files carry no hash there).
        val hashes = mapOf(
            "model.enzh.intgemm.alphas.bin" to "ce4486f728641a36269a245248dcb53405e76d96d9eba68dcb4172f29521e092",
            "model.zhen.intgemm.alphas.bin" to "3535442962ec8f4a553cc19b206befcac689ee9cddaea44fa91e21527fc30ac2",
        )
        for ((name, url) in files) {
            val dest = File(target, name)
            if (dest.length() > 0L) continue
            val cached = File(modelCache, "bergamot/$name")
            // A cached copy with the wrong hash is a partial or stale export from
            // the registry: drop it and fetch again rather than ship it.
            hashes[name]?.let { expected ->
                if (cached.isFile && sha256(cached) != expected) {
                    logger.warn("Dropping cached $name: sha256 does not match the registry")
                    cached.delete()
                }
            }
            provision(url, cached, dest, gzip = true)
            hashes[name]?.let { expected ->
                check(sha256(dest) == expected) { "Hash mismatch for $name: expected $expected, got ${sha256(dest)}" }
            }
        }
        File(target, "config.enzh.yml").writeText(bergamotConfigEnzh)
        File(target, "config.zhen.yml").writeText(bergamotConfigZhen)
    }
}

tasks.named("preBuild") { dependsOn(downloadSherpaOnnx, downloadEngine, downloadModelsLibrary, downloadRecorder, downloadSileroVad, downloadBundledAsrModel, downloadBundledVoices, downloadBundledBergamotModels) }

/**
 * What the local model cache holds, and what a bundleModel build would have to
 * fetch. Prints only — use it before a from-scratch build to see whether it is
 * going to spend 1.2 GB of bandwidth: `cd android && ./gradlew -q listModelCache`.
 */
val listModelCache by tasks.registering {
    description = "Lists the model packs in the local cache and what is still missing."
    group = "help"
    val cache = modelCache
    val assetDirs = listOf("models", "voices", "bergamot").map { layout.projectDirectory.dir("src/main/assets/$it").asFile }
    doLast {
        println("Model cache: ${cache.path}" + if (cache.isDirectory) "" else " (absent: every bundled pack is downloaded)")
        val files = if (cache.isDirectory) {
            cache.walkTopDown().filter { it.isFile && !it.name.endsWith(".part") }.sortedBy { it.path }.toList()
        } else emptyList()
        if (files.isEmpty()) println("  nothing cached yet")
        files.forEach { println("  %7.1f MB  %s".format(it.length() / 1048576.0, it.relativeTo(cache).path)) }
        // What the assets on hand already satisfy, so a build can be predicted.
        val linked = assetDirs.filter { it.isDirectory }.sumOf { dir -> dir.walkTopDown().count { it.isFile } }
        println("Assets on hand: $linked file(s) under app/src/main/assets/{models,voices,bergamot}")
    }
}

// Release signing comes from environment variables (set by CI from repo
// secrets). Without them the release build falls back to the debug key.
// Terminal runtimes scrub secret-NAMED env vars down to a literal "***", so
// local signing builds point UNIVERSAL_SIGNING_FILE at a benign-named key=value
// file (keystore=, alias=, storepass=, keypass=) and the values are read from
// there; env vars still win wherever they survive intact (CI).
val signingFile = System.getenv("UNIVERSAL_SIGNING_FILE")?.let { File(it) }
val signingSecrets: Map<String, String> = signingFile?.takeIf { it.isFile }
    ?.readLines()
    ?.mapNotNull { line ->
        val i = line.indexOf('=')
        if (i <= 0 || line.startsWith("#")) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
    }
    ?.toMap() ?: emptyMap()

fun signingSecret(envName: String, fileKey: String): String? =
    System.getenv(envName)?.takeIf { it.isNotEmpty() && it != "***" }
        ?: signingSecrets[fileKey]?.takeIf { it.isNotEmpty() }

val keystorePath: String? = signingSecret("UNIVERSAL_KEYSTORE_PATH", "keystore")

android {
    namespace = "com.voicepad.app"
    compileSdk = 36

    defaultConfig {
        // Install identity only: the Kotlin package stays com.voicepad.app.
        applicationId = "com.universaltranslator.app"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("UNIVERSAL_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("UNIVERSAL_VERSION_NAME") ?: "1.0.0"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = signingSecret("UNIVERSAL_KEYSTORE_PASSWORD", "storepass")
                keyAlias = signingSecret("UNIVERSAL_KEY_ALIAS", "alias")
                keyPassword = signingSecret("UNIVERSAL_KEY_PASSWORD", "keypass")
            }
        }
    }

    buildTypes {
        debug {
            // x86_64 keeps the emulator working during development.
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            // Every current phone is arm64; leaving out the emulator ABI halves the APK.
            ndk { abiFilters += listOf("arm64-v8a") }
            isMinifyEnabled = true
            isShrinkResources = true
            // A one-off migration build: release-signed but debuggable, so `run-as` can
            // put an existing install's data back after the switch to the release key.
            // Never set for a shipped build.
            isDebuggable = (findProperty("universalDebuggable") as String?)?.toBoolean() ?: false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // The zh<->en release, installed beside the full app: same code, its own
        // application id (com.universaltranslator.app.zhen) and its own label so
        // both sit on the same phone. Built with -PbundleModel=true (and WITHOUT
        // -PbundleUniversal=true) so it bundles only the zh<->en pair.
        create("zhen") {
            initWith(getByName("release"))
            applicationIdSuffix = ".zhen"
            resValue("string", "app_name", "Universal zh-en")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // sherpa-onnx loads its native libraries from nativeLibraryDir.
        jniLibs.useLegacyPackaging = true
    }

    // The bundled .tar.bz2 is already compressed: keep it raw in the APK so it
    // streams straight to the unpacker and openFd() reports its true size.
    androidResources {
        noCompress += "bz2"
        // The bundleModel downloads live in gitignored asset dirs and are not
        // cleaned, so a later lite build must not pick them up by accident.
        if (!bundleAsrModel) ignoreAssetsPattern = "!models:!bergamot:!voices"
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(files(sherpaOnnxAar))
    implementation(files(engineAar))
    implementation(files(modelsLibraryAar))
    implementation(files(recorderAar))

    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Even Realities G1 glasses over Bluetooth LE (the vendored Basis protocol in
    // glasses/basis uses the Nordic BLE libraries).
    implementation("no.nordicsemi.android:ble-ktx:2.9.0")
    implementation("no.nordicsemi.android:ble-common:2.9.0")
    implementation("no.nordicsemi.android.support.v18:scanner:1.6.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-process:2.10.0")
    implementation("androidx.core:core-ktx:1.18.0")
    // A user-chosen folder that keeps downloaded models across reinstalls.
    implementation("androidx.documentfile:documentfile:1.1.0")
    // Fold state, to open conversation mode when a foldable is unfolded.
    implementation("androidx.window:window:1.5.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // Two phones (bump): one WebSocket to the pairing relay.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.apache.commons:commons-compress:1.28.0")
    // On-device translation between the two conversation languages.
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")

    testImplementation("junit:junit:4.13.2")
    // Same ICU transforms Android ships, for testing romanisation on the JVM.
    testImplementation("com.ibm.icu:icu4j:78.1")
}
