package app.anotelly.windows.app

import app.anotelly.core.model.audio.Sound
import app.anotelly.core.ui.SoundDevices
import app.anotelly.core.ui.SoundException
import app.anotelly.core.ui.SoundIn
import app.anotelly.core.ui.SoundOut
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

/** Microphone and speaker through Java's own sound system (Windows' default devices). */
object WindowsSound : SoundDevices {
    /** The rates to try: Windows drivers that refuse 16 kHz take 48, which is three samples for one. */
    private val rates = listOf(Sound.RATE, Sound.RATE * 3)
    private fun format(rate: Int) = AudioFormat(rate.toFloat(), 16, 1, true, false)

    private fun <T : DataLine> open(type: Class<T>, what: String): Pair<T, Int> {
        for (r in rates) {
            val info = DataLine.Info(type, format(r))
            if (!AudioSystem.isLineSupported(info)) continue
            try {
                val line = type.cast(AudioSystem.getLine(info))
                if (line is TargetDataLine) line.open(format(r), r / 2) else (line as SourceDataLine).open(format(r), r / 2)
                return line to r / Sound.RATE
            } catch (_: LineUnavailableException) { } catch (_: IllegalArgumentException) { } catch (_: SecurityException) { }
        }
        throw SoundException("No $what is ready. Check that one is connected, allowed in Windows' privacy settings, and not in use by another app.")
    }

    override fun microphone(): SoundIn {
        val (line, times) = open(TargetDataLine::class.java, "microphone")
        line.start()
        return object : SoundIn {
            private var bytes = ByteArray(0)
            override fun read(into: ShortArray): Int {
                val want = into.size * 2 * times
                if (bytes.size != want) bytes = ByteArray(want)
                if (!line.isOpen) return -1
                // Only what is there: a read that waits would never return once the microphone is unplugged.
                val ready = line.available().coerceAtMost(want) / (2 * times) * (2 * times)
                if (ready <= 0) return 0
                val n = line.read(bytes, 0, ready) / (2 * times)
                for (i in 0 until n) {
                    // Averaging the group is the filter that keeps hiss from folding down.
                    var sum = 0
                    for (k in 0 until times) { val b = (i * times + k) * 2; sum += (bytes[b].toInt() and 0xFF) or (bytes[b + 1].toInt() shl 8) }
                    into[i] = (sum / times).toShort()
                }
                return n
            }
            override fun close() { runCatching { line.stop() }; line.close() }
        }
    }

    override fun speaker(): SoundOut {
        val (line, times) = open(SourceDataLine::class.java, "speaker")
        line.start()
        return object : SoundOut {
            private var last = 0
            override fun write(pcm: ShortArray, n: Int) {
                val out = ByteArray(n * 2 * times)
                for (i in 0 until n) { val v = pcm[i].toInt(); for (k in 0 until times) { val x = last + (v - last) * (k + 1) / times; val b = (i * times + k) * 2; out[b] = x.toByte(); out[b + 1] = (x shr 8).toByte() }; last = v }
                line.write(out, 0, out.size)
            }
            override fun close(drain: Boolean) { if (drain) line.drain() else line.flush(); line.close() }
        }
    }
}
