import java.time.OffsetDateTime
import java.util.Properties
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** Short git revision, with -dirty for an uncommitted tree: lets About say what is installed. */
fun gitRevision(): String = try {
    fun git(vararg args: String): String {
        val process = ProcessBuilder("git", *args).directory(rootDir).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText().trim()
        process.waitFor()
        return out
    }
    val rev = git("rev-parse", "--short", "HEAD")
    if (git("status", "--porcelain").isNotEmpty()) "$rev-dirty" else rev
} catch (e: Exception) {
    ""
}

fun buildTimeUtc(): String =
    OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " UTC"

// Release signing comes from keystore.properties at the repo root (git-ignored), with keys
// storeFile, storePassword, keyAlias, keyPassword. Without it a release build is UNSIGNED and
// Android refuses to install it. `-PdebugSign` signs with the local debug key instead, which is
// enough to test a release build on a device that already has the debug build (same signature).
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// App keys identify the provider integration; they are supplied outside source control.
// A testing key may be used only in an explicitly requested, locally signed development APK.
val klipyKeyPath = providers.gradleProperty("klipyKeyFile").orNull
val klipyKey = klipyKeyPath?.let { file(it).readText().trim() }
    ?: providers.environmentVariable("KLIPY_APP_KEY").orNull.orEmpty().trim()
val klipyTesting = providers.gradleProperty("klipyTesting").isPresent
val klipyProduction = providers.gradleProperty("klipyProduction").isPresent
require(!klipyTesting || !klipyProduction) { "Choose one KLIPY key mode" }
require(klipyKey.isEmpty() || klipyTesting || klipyProduction) { "Declare -PklipyTesting or -PklipyProduction when providing a KLIPY key" }
require(klipyKey.isEmpty() || klipyKey.matches(Regex("[A-Za-z0-9_-]{8,160}"))) { "Invalid KLIPY key format" }
if (klipyTesting && gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }) {
    require(project.hasProperty("debugSign")) { "Testing KLIPY release builds require -PdebugSign" }
}

// Google Play builds (-PplayStore) leave out the optional swipe-library download, which Play's
// Device and Network Abuse policy forbids, and never carry a KLIPY testing key. Only Play takes
// app bundles, so a bundle must be a Play build. See docs/play-store/README.md.
val playStore = providers.gradleProperty("playStore").isPresent
val voiceModelBaseUrl = providers.gradleProperty("voiceModelBaseUrl").orNull
    ?: "https://github.com/unmukto-org/obadh-speech/releases/download/bn-streaming-int8-1/"
require(voiceModelBaseUrl.startsWith("https://")) { "The speech model is downloaded over HTTPS only" }
require(!playStore || !klipyTesting) { "Google Play builds cannot use the KLIPY testing key" }
if (gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) && it.contains("Release", ignoreCase = true) }) {
    require(playStore) { "Release app bundles are for Google Play: add -PplayStore" }
}

android {
    ndkVersion = "27.0.12077973"
    namespace = "org.unmukto.obadh"
    compileSdk { version = release(37) }

    buildFeatures { buildConfig = true }

    defaultConfig {
        applicationId = "org.unmukto.obadh"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.3.0"
        // Provenance shown in About: lets you tell what is actually installed.
        buildConfigField("String", "GIT_REVISION", "\"${gitRevision()}\"")
        buildConfigField("String", "BUILD_TIME", "\"${buildTimeUtc()}\"")
        buildConfigField("String", "KLIPY_APP_KEY", "\"$klipyKey\"")
        buildConfigField("boolean", "KLIPY_TESTING", klipyTesting.toString())
        buildConfigField("boolean", "PLAY_STORE", playStore.toString())
        // The speech runtime is built separately (scripts/build-sherpa-onnx-android.sh). A build
        // without it still works; it has no microphone key and no voice settings.
        buildConfigField("boolean", "VOICE_TYPING", file("src/main/jniLibs/arm64-v8a/libobadh_voice.so").exists().toString())
        // Where the pinned speech model is downloaded from (docs/voice-typing.md). What the
        // app accepts is fixed by the SHA-256 values in VoiceModel.kt, not by this address.
        buildConfigField("String", "VOICE_MODEL_BASE_URL", "\"${voiceModelBaseUrl}\"")
        // Engine ships as per-ABI .so under src/main/jniLibs (scripts/build-rust-android.sh).
        // Match the native keyboard module; don't ship ABIs missing its Latin JNI library.
        ndk { abiFilters += "arm64-v8a" }
    }
    sourceSets["main"].jniLibs.setSrcDirs(emptyList<String>())
    packaging.resources.excludes += "DebugProbesKt.bin"

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = when {
                project.hasProperty("debugSign") -> signingConfigs.getByName("debug")
                keystoreProps.isNotEmpty() -> signingConfigs.getByName("release")
                else -> null
            }
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // The real-engine tests load the host build of the bridge (cargo build --release in
    // rust/obadh-jni) and read the fetched models; without them they are skipped.
    testOptions { unitTests.all { it.systemProperty("java.library.path", rootProject.file("rust/obadh-jni/target/release").path) } }
    // The models are deflated in the APK. The engine opens them by path, so the first launch
    // copies them out of the APK to private storage regardless; deflating them cuts the download
    // by about 13 MB (obadh-lm to 80%, bn.fst to 51%, translit.bin to 63%) at the cost of one
    // slower first launch. See docs/build-and-release.md.
}

kotlin {
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
}

// The bundled models must be exactly the files the engine's models.lock pins (and the emoji
// catalogs scripts/fetch-models.py pins): an APK built after an engine bump with stale or
// missing assets fails here instead of shipping them. Runs before any asset merge, again only
// when the assets, the resolved engine or the script change.
val checkModels by tasks.registering(Exec::class) {
    description = "Verifies the bundled models against the engine's models.lock."
    workingDir = rootDir
    commandLine("python3", "scripts/fetch-models.py", "--check")
    inputs.files(fileTree("src/main/assets/ObadhModels"))
    inputs.files(rootProject.file("rust/obadh-jni/Cargo.lock"), rootProject.file("scripts/fetch-models.py"))
    val stamp = layout.buildDirectory.file("obadh/models-verified")
    outputs.file(stamp)
    isIgnoreExitValue = true
    doLast {
        if (executionResult.get().exitValue != 0) throw GradleException(
            "The bundled models do not match the engine's models.lock (listed above). Run: python3 scripts/fetch-models.py")
        stamp.get().asFile.writeText("verified\n")
    }
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach { dependsOn(checkModels) }

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(project(":keyboard"))
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    // Material 3 Expressive is currently public in the 1.5 beta channel.
    implementation("androidx.compose.material3:material3:1.5.0-beta01")
    implementation("androidx.compose.ui:ui")
    // Override Compose's older native path iterator with the current stable AndroidX build.
    implementation("androidx.graphics:graphics-path:1.1.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
