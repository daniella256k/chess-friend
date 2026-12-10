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
//   app -> config -> coach -> {analysis -> engine -> core, llm}
include(":core")
include(":engine")
include(":analysis")
include(":llm")
include(":coach")
include(":config")
include(":app")
