enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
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
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.marain87")
            }
        }
    }
}

rootProject.name = "reader"
include(":app", ":core:model", ":core:database", ":core:ui", ":core:network")
include(":feature:library", ":feature:reader", ":feature:sources", ":feature:tts")
include(":baselineprofile")
