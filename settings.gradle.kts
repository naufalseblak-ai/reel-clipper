pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // NewPipeExtractor (YouTube, tanpa API key) hanya ada di JitPack.
        maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "ReelClipper"
include(":app")
