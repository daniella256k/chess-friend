import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.kotlinJvm)
}

dependencies {
    api(project(":core"))
    api(libs.kotlinx.coroutines.core)
    // Desktop and Android need different builds of the same library, so each app adds its own.
    compileOnly(libs.onnxruntime)
    testImplementation(libs.onnxruntime)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

/**
 * The Maia-3 network (5M size) as an ONNX file, bundled as a resource for both
 * apps. Like Stockfish on Android, it's downloaded at build time, checked
 * against a fixed SHA-256 and never committed. The conversion is a community
 * one, so it's pinned to a commit, and MaiaPlayerTest compares its moves with
 * the official model's.
 */
abstract class BundleMaia : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Internal abstract val download: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() {
        val file = download.get().asFile
        fun digest() = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        if (!file.isFile || digest() != sha256.get()) {
            logger.lifecycle("Downloading ${url.get()}")
            file.parentFile.mkdirs()
            URI(url.get()).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
            val actual = digest()
            if (actual != sha256.get()) {
                file.delete()
                throw GradleException("Maia download failed its checksum: expected ${sha256.get()}, got $actual")
            }
        }
        file.copyTo(outputDir.get().file("maia/maia3-5m.onnx").asFile, overwrite = true)
    }
}

val bundleMaia = tasks.register<BundleMaia>("bundleMaia") {
    url.set("https://huggingface.co/bqrio/maia3-onnx/resolve/923df9a2e9396b54a09b168bb858ebbd5e5b76bc/maia3-5m.fp32.onnx")
    sha256.set("02944645ab2454f628aa814887e5d4bdcd1b4f58b1aed6cfdbd1bbfbc55b7e4a")
    // Outside build/, so a clean build doesn't download it again.
    download.set(rootProject.layout.projectDirectory.file(".gradle/maia/maia3-5m.fp32.onnx"))
    outputDir.set(layout.buildDirectory.dir("generated/maia"))
}
sourceSets.main { resources.srcDir(bundleMaia) }
