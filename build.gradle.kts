plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 compiles Kotlin itself; this pins the Kotlin (and Compose compiler) version to 2.5.0.
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
