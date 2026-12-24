package app.anotelly.windows.web

import com.sun.jna.Callback
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import java.util.UUID

/** The little of COM that WebView2 needs: calling a method by its place in the table, and objects of ours that WebView2 calls back. */
internal class Com(val at: Pointer) {
    /** Calls method [index]; the result is an HRESULT, below 0 when it failed. */
    fun call(index: Int, vararg args: Any?): Int = Function.getFunction(at.getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION).invokeInt(arrayOf(at, *args))
    fun object_(index: Int): Com? = PointerByReference().let { r -> if (call(index, r) < 0) null else r.value?.let(::Com) }
    fun flag(index: Int): Boolean = IntByReference().let { r -> call(index, r) >= 0 && r.value != 0 }
    fun text(index: Int): String? = PointerByReference().let { r -> if (call(index, r) < 0) null else r.value?.let { p -> p.getWideString(0).also { Ole.I.CoTaskMemFree(p) } } }
    fun release() { call(2) }
    fun ask(iid: String): Com? = PointerByReference().let { r -> if (call(0, guid(iid), r) < 0) null else r.value?.let(::Com) }

    companion object {
        fun guid(s: String): Memory { val u = UUID.fromString(s); return Memory(16).apply { setInt(0, (u.mostSignificantBits ushr 32).toInt()); setShort(4, (u.mostSignificantBits ushr 16).toShort()); setShort(6, u.mostSignificantBits.toShort()); for (i in 0..7) setByte(8L + i, (u.leastSignificantBits ushr (56 - 8 * i)).toByte()) } }
    }
}

/**
 * An object WebView2 calls: [run] gets the two arguments every handler has. It lives until the browser it belongs to is closed, so counting
 * references is only answered, not acted on.
 */
internal class ComHandler(iid: String, private val run: (first: Pointer?, second: Pointer?) -> Unit) {
    private fun interface Ask : Callback { fun invoke(self: Pointer?, iid: Pointer?, out: Pointer?): Int }
    private fun interface Count : Callback { fun invoke(self: Pointer?): Int }
    private fun interface Run : Callback { fun invoke(self: Pointer?, a: Pointer?, b: Pointer?): Int }
    private val mine = listOf(Com.guid(iid), Com.guid("00000000-0000-0000-c000-000000000046")).map { it.getByteArray(0, 16) }
    private val ask = Ask { self, wanted, out -> if (out == null) return@Ask BAD_POINTER; if (wanted != null && mine.any { it.contentEquals(wanted.getByteArray(0, 16)) }) { out.setPointer(0, self); 0 } else { out.setPointer(0, null); NO_INTERFACE } }
    private val count = Count { 1 }
    // Nothing thrown here may reach the native side.
    private val call = Run { _, a, b -> runCatching { run(a, b) }; 0 }
    private val table = Memory(4L * Native.POINTER_SIZE).apply { listOf<Callback>(ask, count, count, call).forEachIndexed { i, c -> setPointer(i.toLong() * Native.POINTER_SIZE, com.sun.jna.CallbackReference.getFunctionPointer(c)) } }
    val at: Memory = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, table) }
    private companion object { const val NO_INTERFACE = 0x80004002.toInt(); const val BAD_POINTER = 0x80004003.toInt() }
}

internal interface Ole : StdCallLibrary { fun CoInitializeEx(p: Pointer?, how: Int): Int; fun CoUninitialize(); fun CoTaskMemFree(p: Pointer?); companion object { val I: Ole = Native.load("ole32", Ole::class.java) } }

internal interface Shlwapi : StdCallLibrary { fun SHCreateMemStream(p: ByteArray, n: Int): Pointer?; companion object { val I: Shlwapi = Native.load("shlwapi", Shlwapi::class.java) } }

internal interface Win : StdCallLibrary {
    fun CreateWindowExW(ex: Int, cls: WString, name: WString?, style: Int, x: Int, y: Int, w: Int, h: Int, parent: Pointer?, menu: Pointer?, inst: Pointer?, p: Pointer?): Pointer?
    fun DestroyWindow(h: Pointer): Boolean
    fun MoveWindow(h: Pointer, x: Int, y: Int, w: Int, ht: Int, paint: Boolean): Boolean
    fun GetClientRect(h: Pointer, r: Pointer): Boolean
    fun GetMessageW(m: Pointer, h: Pointer?, a: Int, b: Int): Int
    fun PeekMessageW(m: Pointer, h: Pointer?, a: Int, b: Int, remove: Int): Boolean
    fun TranslateMessage(m: Pointer): Boolean
    fun DispatchMessageW(m: Pointer): Pointer?
    fun PostThreadMessageW(thread: Int, msg: Int, w: Pointer?, l: Pointer?): Boolean
    companion object { val I: Win = Native.load("user32", Win::class.java, W32APIOptions.DEFAULT_OPTIONS) }
}

internal interface Loader : StdCallLibrary {
    fun CreateCoreWebView2EnvironmentWithOptions(folder: WString?, data: WString?, options: Pointer?, done: Pointer): Int
    fun GetAvailableCoreWebView2BrowserVersionString(folder: WString?, version: PointerByReference): Int
}
