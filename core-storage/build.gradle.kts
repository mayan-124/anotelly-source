import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// SQLite access (SQLDelight), operation log, autosave, backup/export.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.sqldelight)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    android {
        namespace = "app.anotelly.core.storage"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        // Host (JVM) tests of the Android-compiled code: the cross-platform notebook tests.
        withHostTest {}
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        // java.io / java.util.zip code shared by the JVM (Windows) and Android targets.
        val jvmCommonMain = create("jvmCommonMain") {
            dependsOn(commonMain.get())
        }
        jvmMain {
            dependsOn(jvmCommonMain)
            dependencies { implementation(libs.sqldelight.sqlite.driver) }
        }
        androidMain {
            dependsOn(jvmCommonMain)
            dependencies { implementation(libs.sqldelight.android.driver) }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmTest {
            // Test code for the java.io parts (archive, backup), compiled into both test targets.
            kotlin.srcDir("src/jvmCommonTest/kotlin")
            dependencies { implementation(libs.sqldelight.sqlite.driver) }
        }
        getByName("androidHostTest").kotlin.srcDir("src/jvmCommonTest/kotlin")
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test"))
            // SQLite on the host JVM; the notebook code under test is the Android build of this module.
            implementation(libs.sqldelight.sqlite.driver)
        }
    }
}

sqldelight {
    databases {
        create("AnotellyDb") {
            packageName.set("app.anotelly.core.storage.db")
        }
    }
}

// Cross-platform notebook fixtures (see src/jvmCommonTest/.../CrossPlatformChecks.kt). Both the JVM
// and the Android host tests read and write them here; -PwriteFixtures rewrites them.
tasks.withType<Test>().configureEach {
    systemProperty("anotelly.fixtures", file("src/commonTest/resources/crossplatform").absolutePath)
    if (project.hasProperty("writeFixtures")) systemProperty("anotelly.writeFixtures", "true")
}
