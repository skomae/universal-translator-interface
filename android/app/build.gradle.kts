import java.net.URI
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// sherpa-onnx (on-device Whisper / Parakeet) ships as an AAR on GitHub
// Releases rather than Maven, so fetch it once into app/libs.
val sherpaOnnxVersion = "2.0.3"
val sherpaOnnxAar = layout.projectDirectory.file("libs/sherpa-onnx-$sherpaOnnxVersion.aar")

val downloadSherpaOnnx by tasks.registering {
    description = "Downloads the sherpa-onnx Android library."
    val target = sherpaOnnxAar.asFile
    outputs.file(target)
    onlyIf { !target.exists() }
    doLast {
        target.parentFile.mkdirs()
        val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaOnnxVersion/sherpa-onnx-$sherpaOnnxVersion.aar"
        logger.lifecycle("Downloading $url")
        val tmp = File(target.path + ".part")
        URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.renameTo(target)
    }
}

// Silero voice-activity detector (MIT, ~640 KB), bundled so silence trimming
// and pause detection work offline from the very first utterance.
val sileroVad = layout.projectDirectory.file("src/main/assets/silero_vad.onnx")
val downloadSileroVad by tasks.registering {
    description = "Downloads the Silero VAD model into assets."
    val target = sileroVad.asFile
    outputs.file(target)
    onlyIf { !target.exists() }
    doLast {
        target.parentFile.mkdirs()
        val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"
        logger.lifecycle("Downloading $url")
        val tmp = File(target.path + ".part")
        URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.renameTo(target)
    }
}

// The on-device speech models bundled into the release APK so a fresh install
// in a network-restricted place (China, a de-Googled phone) transcribes with no
// download at all. SenseVoice + Parakeet cover the zh<->en pair, the
// predominant use case. Universal (all-languages) mode still downloads
// Whisper turbo on first use. Only fetched when -PbundleModel=true is passed
// (CI does); local debug builds stay small and quick, and install() falls back
// to the download URL when the asset is absent.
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
    onlyIf { bundleAsrModel && targets.any { !it.exists() } }
    doLast {
        for (archive in bundledAsrArchives) {
            val target = File(layout.projectDirectory.asFile, "src/main/assets/models/$archive")
            if (target.exists()) continue
            target.parentFile.mkdirs()
            val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$archive"
            logger.lifecycle("Downloading $url")
            val tmp = File(target.path + ".part")
            URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(target)
        }
    }
}

// The on-device voices bundled in the full build (-PbundleModel=true) so the
// APK can speak with no download at all; the lite build fetches them on first
// use. MeloTTS speaks Chinese (and Cantonese via the yue->zh mapping); Kitten
// speaks English, which the translate-to-English flow needs for its output.
// Kept as the raw .tar.bz2 (noCompress below) so install() can stream them
// through the same unpacker as a download.
val bundledVoiceArchives = listOf(
    "vits-melo-tts-zh_en.tar.bz2",
    "kitten-nano-en-v0_8-int8.tar.bz2",
)
val downloadBundledVoices by tasks.registering {
    description = "Fetches the bundled voices into assets for offline speech."
    val targets = bundledVoiceArchives.map {
        layout.projectDirectory.file("src/main/assets/voices/$it").asFile
    }
    outputs.files(targets)
    onlyIf { bundleAsrModel && targets.any { !it.exists() } }
    doLast {
        for (archive in bundledVoiceArchives) {
            val target = File(layout.projectDirectory.asFile, "src/main/assets/voices/$archive")
            if (target.exists()) continue
            target.parentFile.mkdirs()
            val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archive"
            logger.lifecycle("Downloading $url")
            val tmp = File(target.path + ".part")
            URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(target)
        }
    }
}

// Bergamot (Marian) NMT models for fully-offline Chinese <-> English. ~121 MB
// uncompressed, so they're fetched only when -PbundleModel=true (CI does); local
// debug builds stay small and the runtime falls back to ML Kit when the asset
// is absent. Files are copied from /tmp/bergamot/models when present, else
// downloaded from the Mozilla translations registry (URLs/sha256 from
// fetch_models.py); two config YAMLs are written alongside them.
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
        val local = File("/tmp/bergamot/models")
        // name -> download URL (each .gz is decompressed into the asset).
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
            if (dest.exists() && dest.length() > 0) continue
            val localFile = File(local, name)
            if (localFile.exists()) {
                logger.lifecycle("Copying $name from $local")
                localFile.copyTo(dest, overwrite = true)
            } else {
                logger.lifecycle("Downloading $url")
                val tmp = File(dest.path + ".gz.part")
                URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                GZIPInputStream(tmp.inputStream()).use { gz -> dest.outputStream().use { gz.copyTo(it) } }
                tmp.delete()
            }
            hashes[name]?.let { expected ->
                check(sha256(dest) == expected) { "Hash mismatch for $name: expected $expected, got ${sha256(dest)}" }
            }
        }
        File(target, "config.enzh.yml").writeText(bergamotConfigEnzh)
        File(target, "config.zhen.yml").writeText(bergamotConfigZhen)
    }
}

tasks.named("preBuild") { dependsOn(downloadSherpaOnnx, downloadSileroVad, downloadBundledAsrModel, downloadBundledVoices, downloadBundledBergamotModels) }

// Release signing comes from environment variables (set by CI from repo
// secrets). Without them the release build falls back to the debug key.
val keystorePath: String? = System.getenv("UNIVERSAL_KEYSTORE_PATH")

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
                storePassword = System.getenv("UNIVERSAL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("UNIVERSAL_KEY_ALIAS")
                keyPassword = System.getenv("UNIVERSAL_KEY_PASSWORD")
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
