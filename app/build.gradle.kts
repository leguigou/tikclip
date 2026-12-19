plugins {
    id("com.chaquo.python") version "17.2.0"
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.21"
}
val releaseKeystore = providers.environmentVariable("TIKCLIP_RELEASE_KEYSTORE")
val releaseStorePassword = providers.environmentVariable("TIKCLIP_RELEASE_STORE_PASSWORD")

android {
    if (releaseKeystore.isPresent) {
        val distribution = signingConfigs.create("distribution") {
            storeFile = file(releaseKeystore.get())
            storeType = "PKCS12"
            storePassword = releaseStorePassword.get()
            keyAlias = "tikclip"
            keyPassword = releaseStorePassword.get()
        }
        buildTypes.named("release") {
            signingConfig = distribution
        }
    }

    namespace = "fr.tikclip"
    compileSdk = 35
    defaultConfig {
        val direct = providers.gradleProperty("direct").orNull == "true"
        applicationId = if (direct) "fr.tikclip.direct" else "fr.tikclip"
        manifestPlaceholders["appLabel"] = if (direct) "TikClip Direct" else "TikClip"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
        minSdk = 30
        targetSdk = 35
        versionCode = 17
        versionName = "0.15.0"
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
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core:1.13.1")
}
