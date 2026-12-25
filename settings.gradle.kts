pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // No GitHub, primeiro a cópia que a Google tem do Maven Central: ele próprio recusa (429) quando as máquinas de lá pedem muito.
        if (System.getenv("CI") != null) maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        if (System.getenv("CI") != null) maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "i-tv"
include(":app")
include(":shared")
// A app do Windows só se compila no Windows; nos outros (o CI da Apple e o do Android) fica de fora.
if (System.getProperty("os.name").startsWith("Windows")) include(":desktop")
