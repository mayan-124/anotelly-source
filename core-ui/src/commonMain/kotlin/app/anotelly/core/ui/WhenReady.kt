package app.anotelly.core.ui

/**
 * Holds work until a value (the app state) exists. Android delivers a file-picker result to a
 * new activity before the app state has finished loading, so a handler that needs the state
 * would have dropped the result; with this it waits and runs in the order it arrived.
 */
class WhenReady<T : Any> {
    private var value: T? = null
    private val waiting = ArrayList<(T) -> Unit>()

    /** Runs [block] now if the value is there, otherwise as soon as [set] is called. */
    fun perform(block: (T) -> Unit) {
        val v = synchronized(this) { value ?: kotlin.run { waiting += block; null } }
        if (v != null) block(v)
    }

    /** Makes the value available and runs everything that waited for it. */
    fun set(v: T) {
        val todo = synchronized(this) { value = v; waiting.toList().also { waiting.clear() } }
        for (b in todo) b(v)
    }
}
