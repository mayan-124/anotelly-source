import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.anotelly.android"
    // Compose 1.13 (BOM 2026.12.00) requires compileSdk 37.1+.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.anotelly.android"
        minSdk = 26
        targetSdk = 37
        versionCode = 6
        versionName = "1.8.0"
        // Real phones and tablets, and 64-bit emulators. 32-bit x86 would add 22 MB for old emulators only.
        if (!project.hasProperty("splitApks")) ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    val keyFile = rootProject.file("keystore.properties")
    if (keyFile.exists()) {
        val key = Properties().apply { keyFile.inputStream().use(::load) }
        signingConfigs.create("owner") {
            storeFile = rootProject.file(key.getProperty("storeFile")); storePassword = key.getProperty("storePassword")
            keyAlias = key.getProperty("keyAlias"); keyPassword = key.getProperty("keyPassword")
        }
    }

    // `-PsplitApks`: one app file for each kind of processor, for handing out directly. The store makes its own from the bundle.
    if (project.hasProperty("splitApks")) splits.abi { isEnable = true; reset(); include("arm64-v8a", "armeabi-v7a", "x86_64"); isUniversalApk = false }

    if (project.hasProperty("publicBuild")) packaging.resources.excludes += "ink/strong.*"

    buildTypes {
        debug {
            // `-PperfApp` installs the debug build next to the real app as app.anotelly.android.perf, with its own
            // empty data, for the big-notebooks measurements (scripts/perf-android.ps1). Normal debug builds are unchanged.
            if (project.hasProperty("perfApp")) applicationIdSuffix = ".perf"
        }
        release {
            // Code and pictures nobody uses are left out; the rest is made faster (docs/features/android-release.md).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The owner's key, described in keystore.properties beside this project. Without it the build is unsigned.
            signingConfigs.findByName("owner")?.let { signingConfig = it }
        }
        // Not debuggable, optimised like release, with the measuring code in it, signed with the debug key.
        // Only with `-PperfApp`; installs as app.anotelly.android.perf (scripts/perf-android.ps1 -Release).
        if (project.hasProperty("perfApp")) {
            create("perfRelease") {
                initWith(getByName("release"))
                isDebuggable = false
                applicationIdSuffix = ".perf"
                signingConfig = signingConfigs.getByName("debug")
                matchingFallbacks += "release"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    if (project.hasProperty("perfApp")) {
        sourceSets.getByName("perfRelease").kotlin.directories.add("src/debug/java")
    }
}

dependencies {
    implementation(project(":core-ui"))
    // Measuring code for docs/features/big-notebooks.md: debug builds only, release builds contain none of it.
    debugImplementation(project(":core-perf"))
    if (project.hasProperty("perfApp")) add("perfReleaseImplementation", project(":core-perf"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)

    implementation(libs.ink.authoring)
    implementation(libs.ink.brush)
    implementation(libs.ink.geometry)
    implementation(libs.ink.rendering)
    implementation(libs.ink.strokes)
    implementation(libs.input.motionprediction)
    implementation(libs.graphics.core)
    implementation(libs.mlkit.digital.ink)
    // Words in photos and scans, for Find. The model is inside the app.
    implementation(libs.mlkit.text)
    // PDF text and outline for search (the platform PdfRenderer cannot read text). Apache-2.0.
    implementation(libs.pdfbox.android)
}

// ML Kit's dependencies ask for releases that are not approved or that clash with the app's own.
// These are the releases used in the recognition spike (docs/recognition-spike.md).
configurations.all {
    resolutionStrategy.force(
        "androidx.emoji2:emoji2-views-helper:1.2.0",
        "androidx.fragment:fragment:1.5.7",
        "androidx.lifecycle:lifecycle-service:2.1.0",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.2.10",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.2.10",
    )
}

// ML Kit's old Room and WorkManager name SQLite as plain AARs, which the SQLite the app already
// uses is not published as. The app's own SQLite stays; drop their duplicate request for it.
dependencies {
    components {
        for (module in listOf("androidx.room:room-runtime", "androidx.work:work-runtime")) {
            withModule(module) { allVariants { withDependencies { removeAll { it.group == "androidx.sqlite" } } } }
        }
    }
}
