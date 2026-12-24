// Throwaway ML Kit test app for the recognition spike. Not part of the Anotelly build.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins { id("com.android.application") version "9.5.3" }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "inkspike"
