plugins {
    alias(libs.plugins.kotlinJvm)
}

dependencies {
    api(project(":engine"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}
