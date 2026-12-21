import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin: no Android imports, so the simulation logic is unit tested on a plain JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // JSON tree parsing only (no serialization compiler plugin needed).
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
