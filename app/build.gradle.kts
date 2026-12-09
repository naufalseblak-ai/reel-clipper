plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.naufalseblak.reelclipper"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.naufalseblak.reelclipper"
        minSdk = 26
        targetSdk = 34
        versionCode = 33
        versionName = "1.0.33"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipeExtractor memakai API Java 8+ (java.time, dsb.) —
        // desugaring supaya tetap jalan di minSdk 26.
        // Kotlin DSL: propertinya isCoreLibraryDesugaringEnabled
        // (coreLibraryDesugaringEnabled hanya ada di Groovy DSL).
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        // BuildConfig (dipakai HomeScreen untuk menampilkan nomor versi).
        // AGP 8 tidak menggenerate-nya secara default — harus diaktifkan.
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")

    // Media3 — gratis, bawaan ekosistem Android. ExoPlayer untuk preview,
    // Transformer untuk trim/export. Tanpa FFmpeg binary, tanpa library berbayar.
    val media3Version = "1.6.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-transformer:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-common:$media3Version")
    implementation("androidx.media3:media3-effect:$media3Version")
    // HLS: fallback untuk video tanpa stream gabungan (lihat YouTubeRepository).
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")

    // v2 — YouTube tanpa API key: NewPipeExtractor (GPLv3) + OkHttp.
    // Desugaring untuk API Java 8+ NewPipeExtractor di minSdk 26.
    // Varian _nio dipakai karena dokumentasi NewPipeExtractor mewajibkannya
    // untuk minSdk di bawah 33 (dipakai API java.nio di dalamnya).
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.0.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")

    // v2 — simpan API key Gemini user dengan enkripsi (tidak pernah hardcode).
    implementation("androidx.security:security-crypto:1.0.0")

    // Crop mengikuti wajah pembicara: ML Kit Face Detection on-device
    // (model bundled, gratis, tanpa API key).
    implementation("com.google.mlkit:face-detection:16.1.7")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
