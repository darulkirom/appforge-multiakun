plugins {
    id("com.android.application") version "9.5.3" apply false
    // Plugin kotlin-android tidak dipakai lagi (AGP 9 punya Kotlin bawaan). Versi plugin compose
    // ini juga menyelaraskan Kotlin Gradle plugin ke 2.2.10.
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}
