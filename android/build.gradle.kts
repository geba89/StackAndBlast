// AGP 9 compiles Kotlin itself ("built-in Kotlin"). Naming the Kotlin Gradle plugin here only
// picks its version, which must match the Compose and serialization compiler plugins.
buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
