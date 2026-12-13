rootProject.name = "chess-friend"

pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
        // chesslib is published through JitPack only.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.bhlangonijr") }
        }
    }
}

// Dependencies point downward only:
//   app -> ui -> {config -> coach -> {analysis -> engine -> core, llm}, maia -> core}
// app is the desktop launcher and androidApp the Android one; both host ui.
include(":core")
include(":engine")
include(":maia")
include(":analysis")
include(":llm")
include(":coach")
include(":config")
include(":ui")
include(":app")
include(":androidApp")
