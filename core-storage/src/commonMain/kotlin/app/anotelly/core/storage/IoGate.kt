package app.anotelly.core.storage

import kotlinx.coroutines.CoroutineDispatcher

/**
 * Lets code on any thread run a [NoteStore] call on the storage thread and wait for it (used when a
 * page that is not in memory must be read on the spot). Called from the storage thread itself it
 * just runs the block, so it can never wait on itself.
 */
internal expect class IoGate() {
    /** Records the calling thread as the storage thread. */
    fun markIoThread()
    fun <T> run(io: CoroutineDispatcher, block: () -> T): T
}
