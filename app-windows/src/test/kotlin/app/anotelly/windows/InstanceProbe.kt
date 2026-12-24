package app.anotelly.windows

import app.anotelly.windows.app.NotebookLocks
import app.anotelly.windows.app.SingleInstance
import java.io.File

/**
 * A second JVM for [SingleInstanceTest]. Modes (args: mode, home folder, [notebook id]):
 *  - `owner`: becomes the single instance, prints OWNER, then prints every forwarded request as
 *    `REQUEST <path>` or `REQUEST (focus)` until its input is closed.
 *  - `notebook`: holds the lock of one notebook, prints HELD, until its input is closed.
 */
object InstanceProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        val home = File(args[1])
        when (args[0]) {
            "owner" -> {
                val i = SingleInstance(home)
                println(if (i.acquire() == SingleInstance.Outcome.Owner) "OWNER" else "NOT-OWNER")
                System.out.flush()
                val closed = java.util.concurrent.atomic.AtomicBoolean(false)
                Thread { System.`in`.read(); closed.set(true) }.apply { isDaemon = true; start() }
                while (!closed.get()) {
                    for (r in i.takeRequests()) println("REQUEST " + (r.paths.firstOrNull()?.path ?: "(focus)"))
                    System.out.flush()
                    Thread.sleep(50)
                }
            }
            "notebook" -> {
                val lease = NotebookLocks(home).acquire(args[2])
                println(if (lease != null) "HELD" else "REFUSED")
                System.out.flush()
                System.`in`.read()
                lease?.close()
            }
        }
    }
}
