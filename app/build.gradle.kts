plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Nomor build dari GitHub Actions; harus sama dengan angka terakhir tag rilis.
val buildNumber = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 0

android {
    namespace = "com.multiakun"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.multiakun"
        minSdk = 26
        targetSdk = 34
        versionCode = 100 + buildNumber
        versionName = "1.4.$buildNumber"
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }

    buildFeatures { compose = true }

    // jvmTarget Kotlin otomatis mengikuti targetCompatibility.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    // Dipin di luar BOM: API expressive (MaterialExpressiveTheme dkk.) terbuka sejak 1.5.
    implementation("androidx.compose.material3:material3:1.5.0")
    // Bar navigasi di HP, rail di layar lebar.
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite:1.4.0")
    // Sejak Material 3 1.4 paket ikon tidak lagi ikut terbawa lewat material3.
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // Chrome Custom Tabs untuk tautan keluar dari halaman akun.
    implementation("androidx.browser:browser:1.8.0")
    // BiometricPrompt membutuhkan FragmentActivity; fragment dinaikkan agar cocok dengan activity 1.9.
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    testImplementation("junit:junit:4.13.2")
}
