pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Bật dòng dưới khi tích hợp VietMap SDK (xem README.md)
        // maven("https://jitpack.io")
    }
}
rootProject.name = "NavScreen"
include(":app")
