package app.anotelly.core.ink.recognition

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * The network that reads pen strokes: two steps of convolution, then layers that look along the line both ways (LSTM), then one score for each
 * letter. Plain Kotlin, so Android and Windows read the same ink the same way and nothing else has to be shipped. Trained with
 * scripts/beautify-reader; the weights are resources/ink/reader.bin.
 */
class InkNet private constructor(
    /** The letter of each output; output 0 means "nothing new". */
    val letters: String,
    private val first: Conv, private val second: Conv, private val layers: List<Array<Lstm>>, private val last: Dense,
) {
    /** Natural logarithms of the probabilities, [width] for each of [steps]; step k covers the points around 4k. */
    class Output(val steps: Int, val width: Int, val log: FloatArray, /** What the last layer saw at each step, [InkNet.sight] numbers. */ val seen: FloatArray = FloatArray(0))
    val sight: Int get() = last.inputs
    val width: Int get() = last.out

    fun run(f: StrokeFeatures): Output {
        val a = first.run(f.values, f.points); var x = a; var n = (f.points + 1) / 2
        x = second.run(x, n); n = (n + 1) / 2
        for (l in layers) {
            val h = l[0].size; val y = FloatArray(n * 2 * h)
            l[0].run(x, n, y, 0, false); l[1].run(x, n, y, h, true)
            x = y
        }
        val w = last.out; val out = FloatArray(n * w)
        for (t in 0 until n) {
            last.run(x, t * last.inputs, out, t * w)
            var top = Float.NEGATIVE_INFINITY
            for (k in 0 until w) top = max(top, out[t * w + k])
            var sum = 0.0
            for (k in 0 until w) sum += exp((out[t * w + k] - top).toDouble())
            val less = top + ln(sum).toFloat()
            for (k in 0 until w) out[t * w + k] -= less
        }
        return Output(n, w, out, x)
    }

    /**
     * Weights by input, so the inner loop is "add this column times a number", which both the desktop and the Android compiler turn into
     * vector instructions.
     */
    class Dense(val inputs: Int, val out: Int, val weights: FloatArray, val bias: FloatArray) {
        fun run(x: FloatArray, from: Int, y: FloatArray, to: Int) {
            for (k in 0 until out) y[to + k] = bias[k]
            sum(weights, 0, x, from, inputs, y, to, out)
        }
    }

    /** Five points wide, every second point; the training's normalisation is already part of the weights. */
    class Conv(val inputs: Int, val out: Int, val weights: FloatArray, val bias: FloatArray) {
        fun run(x: FloatArray, n: Int): FloatArray {
            val m = (n + 1) / 2; val y = FloatArray(m * out)
            for (t in 0 until m) {
                val to = t * out
                for (k in 0 until out) y[to + k] = bias[k]
                for (w in 0 until 5) {
                    val at = 2 * t + w - 2
                    if (at < 0 || at >= n) continue
                    sum(weights, w * inputs * out, x, at * inputs, inputs, y, to, out)
                }
                for (k in 0 until out) if (y[to + k] < 0f) y[to + k] = 0f
            }
            return y
        }
    }

    /** [ofInput] and [ofState] hold the four gates (in, forget, cell, out) under each other for every input. */
    class Lstm(val inputs: Int, val size: Int, val ofInput: FloatArray, val ofState: FloatArray, val bias: FloatArray) {
        fun run(x: FloatArray, n: Int, y: FloatArray, shift: Int, backwards: Boolean) {
            val g = FloatArray(4 * size); val h = FloatArray(size); val c = FloatArray(size); val row = y.size / n
            for (i in 0 until n) {
                val t = if (backwards) n - 1 - i else i
                bias.copyInto(g)
                val from = t * inputs
                sum(ofInput, 0, x, from, inputs, g, 0, 4 * size)
                if (i > 0) sum(ofState, 0, h, 0, size, g, 0, 4 * size)
                for (k in 0 until size) {
                    c[k] = sigmoid(g[size + k]) * c[k] + sigmoid(g[k]) * bend(g[2 * size + k])
                    h[k] = sigmoid(g[3 * size + k]) * bend(c[k])
                }
                h.copyInto(y, t * row + shift)
            }
        }
        private fun sigmoid(v: Float) = 1f / (1f + power(-v))
        private fun bend(v: Float): Float { val p = power(-2f * v); return (1f - p) / (1f + p) }
        /** e to the [v], right to about five digits and several times faster than the library's. */
        private fun power(v: Float): Float {
            val x = v.coerceIn(-80f, 80f) * 1.442695f; val whole = if (x < 0) (x - 1f).toInt() else x.toInt(); val f = x - whole
            return Float.fromBits((whole + 127) shl 23) * (1f + f * (0.6931472f + f * (0.2402265f + f * (0.0555041f + f * (0.0096181f + f * 0.0013334f)))))
        }
    }

    companion object {
        /** Adds column j of [w] (from [w0], each [n] long) times x[x0 + j] for all [m] columns to [y]. Four columns at a time: far fewer trips to memory. */
        private fun sum(w: FloatArray, w0: Int, x: FloatArray, x0: Int, m: Int, y: FloatArray, y0: Int, n: Int) {
            var j = 0
            while (j + 4 <= m) {
                val a = x[x0 + j]; val b = x[x0 + j + 1]; val c = x[x0 + j + 2]; val d = x[x0 + j + 3]
                if (a != 0f || b != 0f || c != 0f || d != 0f) four(w, w0 + j * n, a, b, c, d, y, y0, n)
                j += 4
            }
            while (j < m) { val a = x[x0 + j]; val p = w0 + j * n; for (k in 0 until n) y[y0 + k] += w[p + k] * a; j++ }
        }
        private fun four(w: FloatArray, p: Int, a: Float, b: Float, c: Float, d: Float, y: FloatArray, y0: Int, n: Int) {
            val q = p + n; val r = q + n; val s = r + n
            for (k in 0 until n) y[y0 + k] += w[p + k] * a + w[q + k] * b + w[r + k] * c + w[s + k] * d
        }

        /** Reads what scripts/beautify-reader/export.py writes: small whole numbers with one scale for each input. */
        fun decode(b: ByteArray): InkNet {
            var at = 0
            fun u8() = b[at++].toInt() and 255
            fun int() = u8() or (u8() shl 8) or (u8() shl 16) or (u8() shl 24)
            fun float() = Float.fromBits(int())
            require(int() == 0x314B4E49) { "Not a reader" } // "INK1"
            val letters = ByteArray(int()).also { t -> b.copyInto(t, 0, at, at + t.size); at += t.size }.decodeToString()
            fun matrix(columns: Int, rows: Int): FloatArray {
                val out = FloatArray(columns * rows)
                for (j in 0 until columns) { val scale = float(); for (k in 0 until rows) out[j * rows + k] = b[at++] * scale }
                return out
            }
            fun vector(n: Int) = FloatArray(n) { float() }
            val features = int(); val c1 = int(); val c2 = int(); val size = int(); val depth = int(); val width = int()
            require(features == StrokeFeatures.SIZE && width == letters.length + 1) { "A reader for another version" }
            val first = Conv(features, c1, matrix(5 * features, c1), vector(c1)); val second = Conv(c1, c2, matrix(5 * c1, c2), vector(c2))
            val layers = List(depth) { d -> val i = if (d == 0) c2 else 2 * size; Array(2) { Lstm(i, size, matrix(i, 4 * size), matrix(size, 4 * size), vector(4 * size)) } }
            return InkNet(letters, first, second, layers, Dense(2 * size, width, matrix(2 * size, width), vector(width)))
        }
    }
}
