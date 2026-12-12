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
    }
}

rootProject.name = "valence"

include(":app")    // the launcher (Android): home, drawer, search, widgets, Now screen, optional dock
include(":core")   // layouts, grid engine, fold policy, search ranking, compatibility rules (pure Kotlin, no Android)
include(":cosmos") // Cosmos Link v1 client protocol and trust rules (pure Kotlin, no Android)
