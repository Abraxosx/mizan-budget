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
