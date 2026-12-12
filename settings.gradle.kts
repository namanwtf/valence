// Where artifacts come from. Maven Central rate-limits the shared addresses of CI runners (HTTP 429), and Gradle then
// turns the repository off for the rest of the build, so every later lookup fails as "not found". Its artifacts are read
// first from Google's public mirror of Maven Central, and from Maven Central itself only when the mirror does not have
// one yet. Google's own repository is asked only for Android and Google groups.
fun RepositoryHandler.valenceRepositories() {
    google {
        content {
            includeGroupByRegex("com\\.android.*")
            includeGroupByRegex("com\\.google.*")
            includeGroupByRegex("androidx.*")
        }
    }
    maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
    mavenCentral()
}

pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { valenceRepositories() }
}

rootProject.name = "valence"

include(":app")    // the launcher (Android): home, drawer, search, widgets, Now screen, optional dock
include(":core")   // layouts, grid engine, fold policy, search ranking, compatibility rules (pure Kotlin, no Android)
include(":cosmos") // Cosmos Link v1 client protocol and trust rules (pure Kotlin, no Android)
