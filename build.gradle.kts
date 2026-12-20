plugins {
    // AGP 9 ships built-in Kotlin support, so there is no separate kotlin-android plugin.
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10" apply false
}
