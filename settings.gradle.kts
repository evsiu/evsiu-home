// evsiu Home: the Zidoo's Apple-TV-style home screen. Its own project, separate from evsiu Media (github.com/evsiu/evsiu-cinema).
//   :app  — the Android launcher app (com.evsiu.home)
//   :core — plain Kotlin/JVM: shelf/dock/update/diagnostics logic, tested without a device
pluginManagement {
    // Google's own copy of Maven Central, asked first: Maven Central refuses busy GitHub runners (429), and Gradle gives up on
    // a repository that refuses instead of trying the next one. Files too new for the copy still come from Maven Central.
    val centralMirror = "https://maven-central.storage-download.googleapis.com/maven2/"
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        maven(centralMirror) { name = "MavenCentralMirror" }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    val centralMirror = "https://maven-central.storage-download.googleapis.com/maven2/"
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven(centralMirror) { name = "MavenCentralMirror" }
        mavenCentral()
    }
}

rootProject.name = "evsiu-home"
include(":app", ":core")
