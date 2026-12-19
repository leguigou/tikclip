// Miroir de Maven Central (Google) en secours : Maven Central refuse parfois les téléchargements des builds GitHub.
val centralMirror = "https://maven-central.storage-download.googleapis.com/maven2/"
pluginManagement { repositories { google(); mavenCentral(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven(centralMirror)
    }
}
rootProject.name = "TikClip"
include(":app")
