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

rootProject.name = "Hondana"

include(":app")
include(":core:model")
include(":core:network")
include(":core:database")
include(":source:api")
include(":source:kavita")
include(":source:suwayomi")
include(":tracker:api")
include(":tracker:mal")
include(":tracker:anilist")
include(":tracker:mangaupdates")
include(":baselineprofile")
