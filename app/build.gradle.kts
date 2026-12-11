import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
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
            targetFormats(TargetFormat.Msi)
            packageName = "Chess Friend"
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

// The Android launcher icon, rendered from the logo (Android can't use the SVG itself).
tasks.register<JavaExec>("androidIcons") {
    group = "build"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.chessfriend.app.RenderAndroidIconsKt")
    args(rootProject.file("androidApp/src/main/res").absolutePath, rootProject.file("ui/src/androidMain/resources/logo/logo.png").absolutePath)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
