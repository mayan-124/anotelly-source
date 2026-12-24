package app.anotelly.windows

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.spi.ToolProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The installed app carries only the Java parts named in build.gradle.kts, while tests run with all of Java. 1.7.0 was given
 * out without java.management and closed as soon as it showed a notebook.
 */
class RuntimeModulesTest {
    @Test fun thePackagedRuntimeHasEveryPartTheAppNeeds() {
        val out = StringWriter()
        val jars = System.getProperty("java.class.path").split(File.pathSeparator).filter { p ->
            val f = File(p)
            // What the app ships: not the test classes and not the test libraries.
            f.exists() && !p.replace('\\', '/').contains("/test") && !f.name.startsWith("kotlin-test") && !f.name.startsWith("kotlinx-coroutines-test") && !f.name.startsWith("junit")
        }
        assertTrue(jars.size > 20, "the app's own class path: $jars")
        val code = ToolProvider.findFirst("jdeps").get().run(PrintWriter(out), PrintWriter(out), "--multi-release", "17", "--ignore-missing-deps", "--print-module-deps", *jars.toTypedArray())
        assertEquals(0, code, out.toString())
        val needed = out.toString().trim().lines().last().split(',').toSet()
        val named = Regex("""modules\(([^)]*)\)""").find(File("build.gradle.kts").readText())!!.groupValues[1].split(',').map { it.trim().trim('"') }.toSet()
        // java.base is always there.
        assertEquals(emptySet(), needed - named - "java.base", "missing from modules(...) in app-windows/build.gradle.kts")
    }
}
