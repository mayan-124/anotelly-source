package app.anotelly.core.storage

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runBlocking

internal actual class IoGate {
    @Volatile private var ioThread: Thread? = null

    actual fun markIoThread() { ioThread = Thread.currentThread() }

    actual fun <T> run(io: CoroutineDispatcher, block: () -> T): T =
        if (Thread.currentThread() === ioThread) block() else runBlocking(io) { block() }
}
