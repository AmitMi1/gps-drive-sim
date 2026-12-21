// Plugin versions live in gradle/libs.versions.toml.
// The Kotlin JVM plugin is declared here so that every module shares one Kotlin Gradle plugin version.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
