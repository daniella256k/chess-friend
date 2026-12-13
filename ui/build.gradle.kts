plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

// The app's screens and state holder, shared by the desktop launcher (:app) and the Android app.
// Its only targets are JVM ones, so shared code can use the plain-JVM modules below and JDK APIs.
// What differs per platform is in desktopMain / androidMain (see Platform.kt).
kotlin {
    jvmToolchain(21)
    jvm("desktop")
    android {
        namespace = "dev.chessfriend.ui"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":coach"))
            api(project(":config"))
            implementation(project(":maia"))
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.compose.animation)
            api(libs.compose.material3)
            implementation(libs.markdown.renderer.m3)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        named("desktopTest").dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            runtimeOnly(libs.onnxruntime)
        }
    }
}

// The version as a resource both apps can read (About page). Set in gradle.properties.
val writeVersion = tasks.register("writeVersion") {
    val version = providers.gradleProperty("chessfriend.version")
    val out = layout.buildDirectory.dir("generated/version")
    inputs.property("version", version)
    outputs.dir(out)
    doLast { out.get().file("chess-friend/version.txt").asFile.apply { parentFile.mkdirs() }.writeText(version.get()) }
}
kotlin.sourceSets.commonMain { resources.srcDir(writeVersion) }

// So `gradlew test` at the root runs these too, like the other modules' tests.
tasks.register("test") { dependsOn("desktopTest") }
