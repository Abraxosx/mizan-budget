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

rootProject.name = "mizan-budget"

include(":core:math")
include(":core:domain")
include(":core:parsing")
include(":core:data")
include(":core:scan")
include(":app")
include(":benchmark")
