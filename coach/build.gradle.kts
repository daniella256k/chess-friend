plugins {
    alias(libs.plugins.kotlinJvm)
}

dependencies {
    api(project(":analysis"))
    api(project(":llm"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}
