import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Phase 5: the Windows app. Shared screens from core-ui, notebooks from core-storage, ink from
// core-ink; Windows-only code here: pen input (Windows Ink with a Wintab fallback, mouse), the
// page canvas, PDF (PDFBox), exports and file dialogs. The phase 4 pen spike stays in this
// module as a separate entry point (scripts/run-windows-spike.ps1).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core-ui"))
    // Developer measurements (ANOTELLY_PERF, scripts/perf-windows.ps1); inert without the switch.
    implementation(project(":core-perf"))
    implementation(libs.cmp.desktop.windows)
    implementation(libs.cmp.material3)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.sqldelight.sqlite.driver)
    implementation(libs.jna)
    implementation(libs.jna.platform)
    implementation(libs.pdfbox)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}

val appVersion = "1.9.0"

// Explicit opt-in only. No dataset in the app, build inputs, test reports or normal test runs.
tasks.register<JavaExec>("evaluateUji") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("app.anotelly.windows.EvaluateUjiKt")
    if (providers.gradleProperty("ujiKnownBoundary").isPresent) args("known-boundary")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

compose.desktop {
    application {
        mainClass = "app.anotelly.windows.app.AnotellyMainKt"
        // JNA calls native code; JDK 22+ warns without this.
        jvmArgs += "--enable-native-access=ALL-UNNAMED"
        jvmArgs += project.file("jvm.options").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        // Made by the app itself after its first start (StartCache); Java goes on without it while it is not there.
        jvmArgs += "-XX:AOTCache=\$APPDIR/start.aot"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Anotelly"
            packageVersion = appVersion
            description = "Handwritten notes and PDF annotation"
            vendor = "Anotelly"
            licenseFile.set(rootProject.file("LICENSES.md"))
            // From `suggestRuntimeModules`, plus java.sql for the SQLite JDBC driver. RuntimeModulesTest holds it to what jdeps finds.
            modules("java.desktop", "java.instrument", "java.management", "jdk.httpserver", "java.prefs", "java.sql", "java.naming", "jdk.unsupported", "java.logging")
            windows {
                iconFile.set(project.file("icons/anotelly.ico"))
                menu = true
                menuGroup = "Anotelly"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                // Fixed so later versions upgrade this install instead of adding a second one.
                upgradeUuid = "6f3c3b5e-7f0e-4b1a-9a43-2d4f6a1c9e21"
                fileAssociation(
                    mimeType = "application/x-anotelly-notebook",
                    extension = "anote",
                    description = "Anotelly notebook",
                )
            }
        }
    }
}

// A second launcher without the start cache: Java cannot note what a cache needs while it is told to use one (StartCache).
tasks.matching { it.name == "createDistributable" }.configureEach {
    val image = layout.buildDirectory.dir("compose/binaries/main/app/Anotelly")
    doLast {
        val dir = image.get().asFile
        // Left by trying the packaged app here: a start cache belongs to one PC.
        listOf("start.aot", "start.record", "start.version").forEach { dir.resolve("app/$it").delete() }
        // The database library carries files for every system; only the Windows ones are ever used here.
        dir.resolve("app").listFiles { f -> f.name.startsWith("sqlite-jdbc") && f.extension == "jar" }?.forEach { jar ->
            val slim = File(jar.path + ".tmp")
            ZipFile(jar).use { from ->
                ZipOutputStream(slim.outputStream().buffered()).use { to ->
                    for (e in from.entries()) {
                        if (e.name.startsWith("org/sqlite/native/") && !e.name.startsWith("org/sqlite/native/Windows/") && !e.isDirectory) continue
                        to.putNextEntry(ZipEntry(e.name).apply { time = e.time }); if (!e.isDirectory) from.getInputStream(e).use { it.copyTo(to) }; to.closeEntry()
                    }
                }
            }
            check(jar.delete() && slim.renameTo(jar)) { "could not replace ${jar.name}" }
        }
        dir.resolve("Anotelly.exe").copyTo(dir.resolve("AnotellyPrepare.exe"), overwrite = true)
        dir.resolve("app/AnotellyPrepare.cfg").writeText(dir.resolve("app/Anotelly.cfg").readLines().filter { "AOTCache" !in it }.joinToString("\r\n", postfix = "\r\n"))
    }
}

tasks.test {
    // Cross-platform fixtures live in core-storage's test resources.
    systemProperty("anotelly.fixtures", rootProject.file("core-storage/src/commonTest/resources/crossplatform").absolutePath)
}

// Writes the runtime classpath so the app or the spike can be launched directly with `java`
// (scripts/run-windows.ps1, scripts/run-windows-spike.ps1) without a Gradle daemon in between.
tasks.register("writeClasspath") {
    val cp = sourceSets.main.get().runtimeClasspath
    val out = layout.buildDirectory.file("classpath.txt")
    dependsOn(tasks.named("classes"))
    inputs.files(cp)
    outputs.file(out)
    doLast { out.get().asFile.writeText(cp.files.joinToString(File.pathSeparator)) }
}
