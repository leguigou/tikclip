plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.21"
    id("com.chaquo.python") version "17.2.0"
}

android {
    namespace = "fr.tikclip.direct"
    compileSdk = 35
    defaultConfig {
        applicationId = "fr.tikclip.direct"
        minSdk = 30
        targetSdk = 35
        versionCode = 4
        versionName = "0.4.0-test"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
    }
    sourceSets["main"].apply {
        java.srcDir("../app/src/main/java")
        res.srcDir("../app/src/main/res")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
chaquopy {
    defaultConfig {
        version = "3.11"
        buildPython("python")
        pip {
            install("yt-dlp==2026.12.12")
            install("certifi==2026.2.25")
        }
    }
}
dependencies {
    implementation("androidx.core:core:1.13.1")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
}
