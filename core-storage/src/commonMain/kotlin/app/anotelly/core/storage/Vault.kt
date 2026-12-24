package app.anotelly.core.storage

/**
 * Locked notebooks (docs/features/notebook-lock.md). A locked notebook is one encrypted block; the readable rows are gone and only its title is left.
 *
 * Sealing needs only the public key, so it always works: when a notebook closes, and at the next start after a crash. Opening needs the private key, which the
 * passcode protects. Calls block and belong on the storage thread, except [unlock] and [create], which only calculate.
 */
interface VaultEngine {
    /** A passcode has been chosen on this device. */
    fun exists(): Boolean
    /** Makes the keys, protected by [passcode], and returns the opened private key. */
    fun create(passcode: String): ByteArray
    /** The private key, or null for a wrong passcode. */
    fun unlock(passcode: String): ByteArray?
    /** The same keys under a new passcode. */
    fun change(key: ByteArray, passcode: String)
    /** Replaces the readable notebook with its sealed block, PDF included. */
    fun seal(id: String)
    /** Brings the readable notebook back. The block stays until the next [seal], so a crash loses nothing. False when [key] does not fit. */
    fun open(id: String, key: ByteArray): Boolean
    /** For a block sealed on another device or under an earlier passcode: the key that opens it, or null. */
    fun keyFor(id: String, passcode: String): ByteArray?
    /** Takes the lock off an open notebook. */
    fun release(id: String)
}

/** Ids of notebooks that have a sealed block (locked now, or open and to be sealed again). */
fun NoteStore.sealedIds(): Set<String> = sealedNotebooks()
