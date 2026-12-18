// Skills, MCP connectors and the tool-calling agent loop. Pure Kotlin (no Android), so it
// builds and tests on any JVM; the app supplies the screens, storage and phone tools.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    api(project(":automation:ui"))
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    // Prayer times computed on the phone (MIT, https://github.com/batoulapps/adhan-java): no service, works offline.
    implementation(libs.adhan)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
