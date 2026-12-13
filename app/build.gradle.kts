import org.gradle.kotlin.dsl.support.serviceOf
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

/**
 * ONNX Runtime, which runs the Maia opponent (see :maia), for this system only.
 * The published jar carries every system's native library plus debug symbols;
 * installers are built on their own system, so the rest is dead weight.
 */
val onnxRuntime = configurations.create("onnxRuntime")
val slimOnnxRuntime = tasks.register<Jar>("slimOnnxRuntime") {
    val os = System.getProperty("os.name").lowercase()
    val arch = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "aarch64" else "x64"
    val platform = when { "win" in os -> "win"; "mac" in os -> "osx"; else -> "linux" } + "-$arch"
    val archives = serviceOf<ArchiveOperations>()
    from(onnxRuntime.elements.map { jars -> jars.map { archives.zipTree(it) } })
    val native = "ai/onnxruntime/native/"
    exclude { it.path.contains(".dSYM") || (!it.isDirectory && it.path.startsWith(native) && !it.path.startsWith(native + platform)) }
    includeEmptyDirs = false
    archiveFileName.set("onnxruntime-$platform.jar")
    destinationDirectory.set(layout.buildDirectory.dir("onnxruntime"))
}

dependencies {
    onnxRuntime(libs.onnxruntime)
    runtimeOnly(files(slimOnnxRuntime))
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

compose.desktop {
    application {
        mainClass = "dev.chessfriend.app.MainKt"
        nativeDistributions {
            // Each one can only be built on its own OS (see .github/workflows/release.yml).
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            // Names the app's folder and program. No space on Linux, where people type the path.
            val onLinux = System.getProperty("os.name").lowercase().contains("linux")
            packageName = if (onLinux) "Chess-Friend" else "Chess Friend"
            packageVersion = providers.gradleProperty("chessfriend.version").get()
            licenseFile.set(rootProject.file("LICENSE"))
            // From :app:suggestRuntimeModules, plus jdk.crypto.ec for HTTPS to LLM providers on Java 21.
            modules("java.instrument", "java.management", "jdk.unsupported", "jdk.crypto.ec", "java.naming")
            windows {
                iconFile.set(project.file("icon.ico"))
                menu = true
                shortcut = true
                perUserInstall = true
                dirChooser = true
                // Never change: it is how Windows knows a newer MSI upgrades the installed one.
                upgradeUuid = "6f1d4b8e-2c3a-4e7f-9b1d-5a8c0e2f7d34"
            }
            macOS {
                iconFile.set(project.file("icon.icns"))
                // Never change: macOS identifies the app by it.
                bundleID = "dev.chessfriend"
                appCategory = "public.app-category.board-games"
            }
            linux {
                iconFile.set(project.file("icon.png"))
                // Debian package names can't have spaces or capitals.
                packageName = "chess-friend"
                debMaintainer = "daniella256k@users.noreply.github.com"
                menuGroup = "Game"
                appCategory = "games"
                shortcut = true
            }
        }
    }
}

// Headless render of the main screen to a PNG (layout checks without a display).
tasks.register<JavaExec>("snapshot") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.chessfriend.app.RenderSnapshotKt")
    args(providers.gradleProperty("out").getOrElse(layout.buildDirectory.file("snapshot.png").get().asFile.absolutePath))
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

// The README's screenshots (desktop and phone), with a hand-written chat (no LLM is called). Needs Stockfish.
tasks.register<JavaExec>("readmeScreenshot") {
    group = "documentation"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.chessfriend.app.RenderReadmeScreenshotKt")
    args(rootProject.file("docs").absolutePath)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

// End-to-end turn check against the real config: costs real LLM tokens.
tasks.register<JavaExec>("liveCheck") {
    group = "verification"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.chessfriend.app.LiveTurnCheckKt")
    args(
        providers.gradleProperty("turns").getOrElse("2"),
        providers.gradleProperty("out").getOrElse(layout.buildDirectory.file("live-check.md").get().asFile.absolutePath),
    )
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

// app's test sources are the snapshot and live-check runners above, not unit tests (those are in :ui).
tasks.test { failOnNoDiscoveredTests = false }

// The macOS and Linux app icons, rendered from the logo.
tasks.register<JavaExec>("desktopIcons") {
    group = "build"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.chessfriend.app.RenderDesktopIconsKt")
    args(projectDir.absolutePath)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

// The Android launcher icon, rendered from the logo (Android can't use the SVG itself).
tasks.register<JavaExec>("androidIcons") {
    group = "build"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.chessfriend.app.RenderAndroidIconsKt")
    args(rootProject.file("androidApp/src/main/res").absolutePath, rootProject.file("ui/src/androidMain/resources/logo/logo.png").absolutePath)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
