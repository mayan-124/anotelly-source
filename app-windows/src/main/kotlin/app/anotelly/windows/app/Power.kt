package app.anotelly.windows.app

import com.sun.jna.Native
import com.sun.jna.win32.StdCallLibrary

private interface PowerApi : StdCallLibrary {
    fun GetSystemPowerStatus(status: ByteArray): Int
}

private val power by lazy { Native.load("kernel32", PowerApi::class.java) }

// ACLineStatus is the first byte in SYSTEM_POWER_STATUS. Defer work on unknown power.
internal fun onBattery(): Boolean = try {
    val status = ByteArray(12)
    power.GetSystemPowerStatus(status) == 0 || status[0].toInt() != 1
} catch (_: LinkageError) { true } catch (_: Exception) { true }
