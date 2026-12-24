// Root build file. Plugins are declared here and applied per module.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    // AGP 9 has built-in Kotlin support for the app; declaring KGP here pins its version
    // so it matches the Compose compiler plugin and the multiplatform modules.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.sqldelight) apply false
}

// -Pfast leaves out the slow tests (see scripts/test.ps1). The full set runs everything.
subprojects {
    tasks.withType<Test>().configureEach {
        if (rootProject.hasProperty("fast")) {
            systemProperty("anotelly.fast", "true")
            filter.excludeTestsMatching("*NoteStoreTest.thousandStrokesSaveReload*")
            filter.excludeTestsMatching("*DeskShellTest.everyEdgeShowsTheWholeShelf*")
            filter.excludeTestsMatching("*PdfTextTest.aLargePdfImports*")
        }
    }
}
