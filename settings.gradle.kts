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

rootProject.name = "rodin-control"

include(":app")
include(":core:model")
include(":core:common")
include(":core:designsystem")
include(":domain")
include(":data")
include(":feature:dashboard")
include(":feature:cpu")
include(":feature:gpu")
include(":feature:profiles")
include(":feature:settings")
