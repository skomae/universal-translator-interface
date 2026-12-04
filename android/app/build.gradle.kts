import java.net.URI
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

// The universal Whisper model bundled into the release APK so a fresh install
// in a network-restricted place (China, a de-Googled phone) transcribes with no
// download at all. 563 MB, so it is only fetched when -PbundleModel=true is
// passed (CI does); local debug builds stay small and quick, and install()
// falls back to the download URL when the asset is absent.
val bundleAsrModel = (findProperty("bundleModel") as String?)?.toBoolean() ?: false
val bundledAsrArchive = "sherpa-onnx-whisper-turbo.tar.bz2"
val bundledAsrModel = layout.projectDirectory.file("src/main/assets/models/$bundledAsrArchive")
val downloadBundledAsrModel by tasks.registering {
    description = "Fetches the universal ASR model into assets for offline first run."
    val target = bundledAsrModel.asFile
    outputs.file(target)
    onlyIf { bundleAsrModel && !target.exists() }
    doLast {
        target.parentFile.mkdirs()
        val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$bundledAsrArchive"
        logger.lifecycle("Downloading $url")
        val tmp = File(target.path + ".part")
        URI(url).toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        tmp.renameTo(target)
    }
}

tasks.named("preBuild") { dependsOn(downloadSherpaOnnx, downloadSileroVad, downloadBundledAsrModel) }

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
    androidResources { noCompress += "bz2" }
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
    implementation("org.apache.commons:commons-compress:1.28.0")
    // On-device translation between the two conversation languages.
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")

    testImplementation("junit:junit:4.13.2")
    // Same ICU transforms Android ships, for testing romanisation on the JVM.
    testImplementation("com.ibm.icu:icu4j:78.1")
}
