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
        // sherpa-onnx, el motor de las voces naturales, solo se publica en las Releases de GitHub.
        ivy("https://github.com/k2-fsa/sherpa-onnx/releases/download") {
            patternLayout { artifact("v[revision]/[module]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeGroup("com.k2fsa.sherpa.onnx") }
        }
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
