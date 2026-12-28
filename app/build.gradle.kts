plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.mymusic"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "app.mymusic"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
        ndk {
            // Phones are ARM. Build with -Pemulator for an x86_64 emulator.
            abiFilters += if (project.hasProperty("emulator")) listOf("x86_64")
            else listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // yt-dlp's Python, ffmpeg and QuickJS run as programs, so they must be real files on disk.
        jniLibs {
            useLegacyPackaging = true
            // These are zip archives renamed to .so; strip would fail on them.
            keepDebugSymbols += "**/*.zip.so"
        }
        resources.excludes += "META-INF/{LICENSE,NOTICE,DEPENDENCIES}*"
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)

    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
    constraints {
        // youtubedl-android asks for 2017-2020 releases of these; use current, patched ones.
        implementation(libs.jackson.databind)
        implementation(libs.jackson.core)
        implementation(libs.jackson.annotations)
        implementation(libs.commons.io)
        implementation(libs.commons.compress)
    }

    testImplementation(libs.junit)
}
