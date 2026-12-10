plugins {
    alias(libs.plugins.kotlinJvm)
}

dependencies {
    api(libs.chesslib)
    testImplementation(libs.kotlin.test)
}
