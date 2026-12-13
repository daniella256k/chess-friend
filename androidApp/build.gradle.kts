import java.net.URI
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

/**
 * Stockfish ships inside the APK as a "native library" (lib/arm64-v8a/libstockfish.so):
 * Android only lets an app run executables it installed that way. The official
 * Android build is downloaded at build time, checked against the release's
 * published SHA-256, and never committed. To update, change both values below
 * (the digest is on the GitHub release page, next to the asset).
 */
val stockfishRelease = "sf_19"
val stockfishSha256 = "ebb24051aa4a222b4daaf049b882ecf1163d370c128fe02316602643f4d5e426"

abstract class BundleStockfish : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Internal abstract val download: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val files: FileSystemOperations

    @TaskAction
    fun bundle() {
        val archive = download.get().asFile
        fun digest() = MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).joinToString("") { "%02x".format(it) }
        if (!archive.isFile || digest() != sha256.get()) {
            logger.lifecycle("Downloading ${url.get()}")
            archive.parentFile.mkdirs()
            URI(url.get()).toURL().openStream().use { input -> archive.outputStream().use { input.copyTo(it) } }
            val actual = digest()
            if (actual != sha256.get()) {
                archive.delete()
                throw GradleException("Stockfish download failed its checksum: expected ${sha256.get()}, got $actual")
            }
        }
        val out = outputDir.get().asFile
        files.delete { delete(out) }
        files.copy {
            from(archives.tarTree(archives.gzip(archive))) { include("stockfish/stockfish-android-arm64-*") }
            into(File(out, "arm64-v8a"))
            eachFile { path = "libstockfish.so" }
            includeEmptyDirs = false
        }
    }
}

val bundleStockfish = tasks.register<BundleStockfish>("bundleStockfish") {
    url.set("https://github.com/official-stockfish/Stockfish/releases/download/$stockfishRelease/stockfish-android-arm64-universal.tar.gz")
    sha256.set(stockfishSha256)
    // Outside build/, so a clean build doesn't download the 80 MB archive again.
    download.set(rootProject.layout.projectDirectory.file(".gradle/stockfish/$stockfishRelease-android-arm64.tar.gz"))
    outputDir.set(layout.buildDirectory.dir("generated/stockfish/jniLibs"))
}

/**
 * Release signing. The key lives outside the repo, in ~/.chess-friend-keys/release.jks
 * (see README). Its password comes from the CHESS_FRIEND_KEYSTORE_PASSWORD environment
 * variable or, failing that, from keystore.password in ~/.chess-friend-keys/signing.properties.
 * Every release must be signed with this same key, or phones refuse it as an update.
 */
val keysDir = File(System.getProperty("user.home"), ".chess-friend-keys")
val releaseKeystore = File(keysDir, "release.jks")
val releaseKeyAlias = "chess-friend"
val releaseKeystorePassword: String? = System.getenv("CHESS_FRIEND_KEYSTORE_PASSWORD")?.takeIf { it.isNotEmpty() }
    ?: File(keysDir, "signing.properties").takeIf { it.isFile }
        ?.let { f -> Properties().apply { f.inputStream().use { load(it) } }.getProperty("keystore.password") }
        ?.takeIf { it.isNotEmpty() }
val releaseSigningReady = releaseKeystore.isFile && releaseKeystorePassword != null
// For testing a shrunk release build on a phone that has the debug build: signs it with the
// debug key instead, so it installs over the debug app. Never for publishing.
val debugSignedRelease = providers.gradleProperty("chessfriend.debugSignedRelease").isPresent

// Without the key, stop with a clear message instead of quietly producing an unsigned APK.
val checkReleaseSigning = tasks.register("checkReleaseSigning") {
    val keystorePath = releaseKeystore.path
    val ready = releaseSigningReady || debugSignedRelease
    val hasKeystore = releaseKeystore.isFile
    doLast {
        if (!ready) throw GradleException(
            if (!hasKeystore) "No release key at $keystorePath. Create it first (see README, Releasing)."
            else "No password for $keystorePath. Set CHESS_FRIEND_KEYSTORE_PASSWORD, or keystore.password in signing.properties next to it."
        )
    }
}
tasks.configureEach { if (name == "preReleaseBuild") dependsOn(checkReleaseSigning) }

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(bundleStockfish, BundleStockfish::outputDir)
    }
}

// The Android app: a thin host around the shared :ui module, like :app is for desktop.
android {
    namespace = "dev.chessfriend.android"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.chessfriend"
        minSdk = 26
        targetSdk = 36
        // Both set in gradle.properties, shared with desktop.
        versionCode = providers.gradleProperty("chessfriend.versionCode").get().toInt()
        versionName = providers.gradleProperty("chessfriend.version").get()
        // Stockfish is only bundled for 64-bit ARM, which covers current phones.
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        create("release") {
            storeFile = releaseKeystore
            storePassword = releaseKeystorePassword
            keyAlias = releaseKeyAlias
            // PKCS12 keystores (keytool's default) use one password for the store and the key.
            keyPassword = releaseKeystorePassword
        }
    }
    buildTypes {
        release {
            signingConfig = when {
                debugSignedRelease -> signingConfigs.getByName("debug")
                releaseSigningReady -> signingConfigs.getByName("release")
                else -> null
            }
            // R8: drops unused code and optimises the rest. Rules for what it can't see are in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            manifestPlaceholders["appLabel"] = "Chess Friend"
        }
        debug {
            // A separate app, so a development build never replaces (or clashes with) the installed release.
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "Chess Friend Dev"
        }
    }
    packaging {
        // Unpack native libraries on install, so Stockfish is a real file the app can run.
        jniLibs { useLegacyPackaging = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// JNA is only for Windows DPAPI; Android encrypts keys with the Keystore instead.
configurations.configureEach { exclude(group = "net.java.dev.jna") }

dependencies {
    implementation(project(":ui"))
    implementation(libs.androidx.activity.compose)
    // Runs the Maia opponent (see :maia).
    implementation(libs.onnxruntime.android)
    implementation(libs.kotlinx.coroutines.android)
}
