plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
}

dependencies {
    api(project(":coach"))
    api(libs.kotlinx.serialization.json)
    implementation(libs.jna.platform)
    testImplementation(libs.kotlin.test)
}
