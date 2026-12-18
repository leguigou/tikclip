pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "TikClip"
include(":app")

if (providers.gradleProperty("direct").orNull == "true") include(":direct")
