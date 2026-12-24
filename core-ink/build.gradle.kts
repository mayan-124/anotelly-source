import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Input normalizer, pressure curve, eraser hit-testing, brush definitions, vector outlines.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    android {
        namespace = "app.anotelly.core.ink"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
