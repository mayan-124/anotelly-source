plugins { id("com.android.application") }

android {
    namespace = "spike.inkrecognition"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "spike.inkrecognition"
        minSdk = 26
        targetSdk = 37
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies { implementation("com.google.mlkit:digital-ink-recognition:19.0.0") }

// Exact approved versions, otherwise versions already in the Gradle cache, so nothing else is fetched.
configurations.all {
    resolutionStrategy.force(
        "androidx.profileinstaller:profileinstaller:1.4.0",
        "androidx.annotation:annotation:1.3.0",
        "androidx.appcompat:appcompat:1.6.1",
        "androidx.appcompat:appcompat-resources:1.6.1",
        "androidx.asynclayoutinflater:asynclayoutinflater:1.0.0",
        "androidx.collection:collection:1.1.0",
        "androidx.coordinatorlayout:coordinatorlayout:1.0.0",
        "androidx.cursoradapter:cursoradapter:1.0.0",
        "androidx.documentfile:documentfile:1.0.0",
        "androidx.drawerlayout:drawerlayout:1.0.0",
        "androidx.emoji2:emoji2-views-helper:1.2.0",
        "androidx.legacy:legacy-support-core-ui:1.0.0",
        "androidx.legacy:legacy-support-core-utils:1.0.0",
        "androidx.localbroadcastmanager:localbroadcastmanager:1.0.0",
        "androidx.print:print:1.0.0",
        "androidx.resourceinspection:resourceinspection-annotation:1.0.1",
        "androidx.room:room-common:2.2.5",
        "androidx.room:room-runtime:2.2.5",
        "androidx.savedstate:savedstate:1.2.0",
        "androidx.slidingpanelayout:slidingpanelayout:1.0.0",
        "androidx.sqlite:sqlite:2.1.0",
        "androidx.sqlite:sqlite-framework:2.1.0",
        "androidx.swiperefreshlayout:swiperefreshlayout:1.0.0",
        "androidx.vectordrawable:vectordrawable:1.1.0",
        "androidx.vectordrawable:vectordrawable-animated:1.1.0",
        "androidx.work:work-runtime:2.7.0",
        "com.google.android.datatransport:transport-api:2.2.1",
        "com.google.android.datatransport:transport-backend-cct:2.3.3",
        "com.google.android.datatransport:transport-runtime:2.2.6",
        "com.google.android.gms:play-services-base:18.5.0",
        "com.google.android.gms:play-services-basement:18.4.0",
        "com.google.android.gms:play-services-tasks:18.2.0",
        "com.google.firebase:firebase-annotations:16.0.0",
        "com.google.firebase:firebase-components:16.1.0",
        "com.google.firebase:firebase-encoders:16.1.0",
        "com.google.firebase:firebase-encoders-json:17.1.0",
        "com.google.mlkit:common:18.11.0",
        "com.google.mlkit:digital-ink-common:16.0.0",
        "com.squareup.okhttp3:okhttp:3.12.1",
        "com.squareup.okio:okio:2.0.0",
        "androidx.activity:activity:1.8.2",
        "androidx.annotation:annotation-experimental:1.4.1",
        "androidx.arch.core:core-common:2.2.0",
        "androidx.arch.core:core-runtime:2.2.0",
        "androidx.concurrent:concurrent-futures:1.1.0",
        "androidx.core:core:1.19.0",
        "androidx.core:core-ktx:1.19.0",
        "androidx.emoji2:emoji2:1.7.0",
        "androidx.fragment:fragment:1.5.7",
        "androidx.tracing:tracing:1.2.0",
        "org.jetbrains.kotlin:kotlin-stdlib:2.2.10",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.2.10",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.2.10",
        "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0",
        "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.8.0",
    )
}
// lifecycle libraries must all be the same release, or the app crashes at launch.
configurations.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "androidx.lifecycle") useVersion(if (requested.name == "lifecycle-service") "2.1.0" else "2.10.0")
    }
}
