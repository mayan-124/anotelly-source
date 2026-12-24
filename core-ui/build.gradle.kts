import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Shared Compose Multiplatform screens: library, notebook, page, toolbar, settings.
// The live ink surface and page rendering are supplied by each platform.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.compose)
}

// -PpublicBuild leaves the Strong reader out. Not used now: the owner reports permission for its data (LICENSES.md).
if (project.hasProperty("publicBuild")) tasks.withType<ProcessResources>().configureEach { exclude("ink/strong.*") }

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    android {
        namespace = "app.anotelly.core.ui"
        // Compose 1.13 requires compileSdk 37.1+ (same as app-android).
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":core-ink"))
            api(project(":core-storage"))
            api(libs.cmp.runtime)
            api(libs.cmp.foundation)
            api(libs.cmp.ui)
            api(libs.cmp.material3)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        // Skia for drawing and text layout in the JVM tests (pixel checks of the shared drawing).
        jvmTest.dependencies {
            implementation(libs.cmp.desktop.windows)
        }
    }
}
