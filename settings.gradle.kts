// evsiu Home: the Zidoo's Apple-TV-style home screen. Its own project, separate from evsiu Media (github.com/evsiu/evsiu-cinema).
//   :app  — the Android launcher app (com.evsiu.home)
//   :core — plain Kotlin/JVM: shelf/dock/update/diagnostics logic, tested without a device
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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "evsiu-home"
include(":app", ":core")
