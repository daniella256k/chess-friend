import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(project(":coach"))
    implementation(project(":config"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.markdown.renderer.m3)
    testImplementation(libs.kotlin.test)
}

compose.desktop {
    application {
        mainClass = "dev.chessfriend.app.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Chess Friend"
            packageVersion = "0.1.0"
            licenseFile.set(rootProject.file("LICENSE"))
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

// The test source set only holds the snapshot tool for now.
tasks.test { failOnNoDiscoveredTests = false }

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
