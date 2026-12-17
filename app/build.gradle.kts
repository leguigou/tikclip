plugins {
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
        applicationId = "fr.tikclip"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipeExtractor utilise des API Java récentes (java.nio.file…) absentes avant Android 13.
        isCoreLibraryDesugaringEnabled = true
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
    implementation("androidx.core:core:1.13.1")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    // Lecture directe (optionnelle) : extraction des flux YouTube et lecteur ExoPlayer.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}
