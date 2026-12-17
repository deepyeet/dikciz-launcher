pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Hardened fork: no mavenLocal (unpinned local artifacts). Jitpack is
        // restricted to com.github.* groups so it cannot shadow other deps.
        maven {
            setUrl("https://www.jitpack.io")
            content { includeGroupByRegex("com\\.github\\..*") }
        }
    }
}
include(":app")
