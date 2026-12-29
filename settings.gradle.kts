pluginManagement {
    repositories {
        google()
        // The same files as Maven Central, from the mirror of Google. The original sometimes turns build servers away.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // The same files as Maven Central, from the mirror of Google. The original sometimes turns build servers away.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        // Only for the reader of Arabic print, which is published nowhere else.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("cz.adaptech.tesseract4android") }
        }
    }
}

rootProject.name = "mizan-budget"

include(":core:math")
include(":core:domain")
include(":core:parsing")
include(":core:data")
include(":core:scan")
include(":core:theme")
include(":app")
include(":benchmark")
include(":wear")
