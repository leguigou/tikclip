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
        versionCode = 2
        versionName = "0.2.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core:1.13.1")
}
