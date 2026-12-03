pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // VietMap Android SDK is distributed through JitPack.
        maven("https://jitpack.io")
    }
}
rootProject.name = "NavScreen"
include(":app")
