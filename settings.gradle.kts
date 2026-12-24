pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

buildscript {
    repositories { google() }
    dependencies {
        // The R8 that comes with AGP 8.5.2 sometimes crashes with a ConcurrentModificationException.
        classpath("com.android.tools:r8:8.7.18")
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "SpendSnap"
include(":app", ":server", ":e2e")
