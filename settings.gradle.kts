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

rootProject.name = "PersonalAiAgent"

include(":app")

// Pure Kotlin (JVM) modules: platform-independent agent logic, testable without Android.
include(":core:model")
include(":core:security")
include(":core:ai")
include(":core:orchestration")
include(":core:memory")
include(":core:perception")
include(":core:execution")
include(":core:voice")

// Android library modules: platform adapters.
include(":core:data")
include(":core:llm")
include(":platform:accessibility")
include(":platform:execution")
include(":platform:voice")
