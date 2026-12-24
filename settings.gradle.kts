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

rootProject.name = "anotelly"
include(":core-model")
include(":core-ink")
include(":core-storage")
include(":core-ui")
// Phase 0 of big notebooks: test-notebook generator and scripted measurements. Debug builds / developer runs only.
include(":core-perf")
include(":app-android")
include(":app-windows")
