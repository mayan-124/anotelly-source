package app.anotelly.core.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Built-in stickers: simple shapes drawn as filled polygons in a 0..1 box, so the screen and
 * every export draw them alike and no image files are needed. Each layer is filled in the
 * sticker's colour ([Layer.light] false) or in white (true), in order.
 */
object Stickers {
    class Layer(val points: FloatArray, val light: Boolean = false)

    class Sticker(val name: String, val label: String, val layers: List<Layer>, val set: StickerSet = StickerSet.Marks)

    /** The sets, in the order the picker shows them. */
    enum class StickerSet(val label: String) { Marks("Marks"), Study("Study"), Feelings("Feelings"), Nature("Nature"), Arrows("Arrows") }

    val all: List<Sticker> by lazy {
        listOf(
            Sticker("star", "Star", listOf(Layer(star()))),
            Sticker("heart", "Heart", listOf(Layer(heart())), StickerSet.Feelings),
            Sticker("check", "Tick", listOf(Layer(floatArrayOf(0.08f, 0.55f, 0.22f, 0.41f, 0.40f, 0.60f, 0.80f, 0.14f, 0.94f, 0.28f, 0.40f, 0.88f)))),
            Sticker("cross", "Cross", listOf(Layer(cross()))),
            Sticker("alert", "Alert", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(rect(0.43f, 0.18f, 0.57f, 0.62f), true), Layer(circle(0.5f, 0.77f, 0.08f), true))),
            Sticker("info", "Info", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(circle(0.5f, 0.25f, 0.08f), true), Layer(rect(0.43f, 0.38f, 0.57f, 0.82f), true))),
            Sticker("arrow", "Arrow", listOf(Layer(floatArrayOf(0.05f, 0.38f, 0.55f, 0.38f, 0.55f, 0.15f, 0.95f, 0.5f, 0.55f, 0.85f, 0.55f, 0.62f, 0.05f, 0.62f))), StickerSet.Arrows),
            Sticker("smile", "Smile", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(circle(0.34f, 0.38f, 0.07f), true), Layer(circle(0.66f, 0.38f, 0.07f), true), Layer(smile(), true)), StickerSet.Feelings),
            Sticker("flag", "Flag", listOf(Layer(rect(0.14f, 0.06f, 0.22f, 0.96f)), Layer(floatArrayOf(0.22f, 0.08f, 0.88f, 0.08f, 0.72f, 0.3f, 0.88f, 0.52f, 0.22f, 0.52f)))),
            Sticker("bulb", "Idea", listOf(Layer(circle(0.5f, 0.4f, 0.32f)), Layer(rect(0.36f, 0.68f, 0.64f, 0.92f)), Layer(rect(0.36f, 0.76f, 0.64f, 0.79f), true)), StickerSet.Study),
            Sticker("bookmark", "Bookmark", listOf(Layer(floatArrayOf(0.22f, 0.04f, 0.78f, 0.04f, 0.78f, 0.96f, 0.5f, 0.72f, 0.22f, 0.96f)))),
            Sticker("pin", "Pin", listOf(Layer(pin()), Layer(circle(0.5f, 0.36f, 0.12f), true))),
            Sticker("question", "Question", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(hook(), true), Layer(circle(0.5f, 0.78f, 0.07f), true))),
            Sticker("one", "One", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(floatArrayOf(0.4f, 0.32f, 0.52f, 0.22f, 0.6f, 0.22f, 0.6f, 0.78f, 0.49f, 0.78f, 0.49f, 0.36f, 0.4f, 0.42f), true))),
            Sticker("two", "Two", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(two(), true))),
            Sticker("three", "Three", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(floatArrayOf(0.34f, 0.22f, 0.66f, 0.22f, 0.66f, 0.32f, 0.54f, 0.45f, 0.64f, 0.52f, 0.66f, 0.62f, 0.62f, 0.73f, 0.5f, 0.79f, 0.36f, 0.75f, 0.34f, 0.66f, 0.48f, 0.68f, 0.54f, 0.62f, 0.5f, 0.54f, 0.4f, 0.53f, 0.4f, 0.45f, 0.5f, 0.32f, 0.34f, 0.32f), true))),
            Sticker("book", "Book", listOf(Layer(floatArrayOf(0.04f, 0.2f, 0.26f, 0.14f, 0.5f, 0.24f, 0.74f, 0.14f, 0.96f, 0.2f, 0.96f, 0.82f, 0.74f, 0.76f, 0.5f, 0.86f, 0.26f, 0.76f, 0.04f, 0.82f)), Layer(rect(0.485f, 0.27f, 0.515f, 0.82f), true)), StickerSet.Study),
            Sticker("pencil", "Pencil", listOf(Layer(floatArrayOf(0.06f, 0.94f, 0.12f, 0.7f, 0.7f, 0.12f, 0.88f, 0.3f, 0.3f, 0.88f)), Layer(floatArrayOf(0.62f, 0.2f, 0.66f, 0.16f, 0.84f, 0.34f, 0.8f, 0.38f), true)), StickerSet.Study),
            Sticker("clock", "Clock", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(circle(0.5f, 0.5f, 0.37f), true), Layer(rect(0.47f, 0.22f, 0.53f, 0.53f)), Layer(rect(0.47f, 0.47f, 0.7f, 0.53f))), StickerSet.Study),
            Sticker("calendar", "Calendar", listOf(Layer(rect(0.08f, 0.14f, 0.92f, 0.92f)), Layer(rect(0.15f, 0.36f, 0.85f, 0.85f), true), Layer(rect(0.26f, 0.05f, 0.34f, 0.24f)), Layer(rect(0.66f, 0.05f, 0.74f, 0.24f)), Layer(rect(0.24f, 0.46f, 0.36f, 0.57f)), Layer(rect(0.44f, 0.46f, 0.56f, 0.57f)), Layer(rect(0.64f, 0.46f, 0.76f, 0.57f)), Layer(rect(0.24f, 0.65f, 0.36f, 0.76f)), Layer(rect(0.44f, 0.65f, 0.56f, 0.76f))), StickerSet.Study),
            Sticker("trophy", "Trophy", listOf(Layer(circle(0.24f, 0.28f, 0.16f)), Layer(circle(0.24f, 0.28f, 0.09f), true), Layer(circle(0.76f, 0.28f, 0.16f)), Layer(circle(0.76f, 0.28f, 0.09f), true), Layer(floatArrayOf(0.22f, 0.08f, 0.78f, 0.08f, 0.74f, 0.42f, 0.56f, 0.6f, 0.56f, 0.78f, 0.7f, 0.82f, 0.7f, 0.93f, 0.3f, 0.93f, 0.3f, 0.82f, 0.44f, 0.78f, 0.44f, 0.6f, 0.26f, 0.42f))), StickerSet.Study),
            Sticker("target", "Goal", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(circle(0.5f, 0.5f, 0.34f), true), Layer(circle(0.5f, 0.5f, 0.22f)), Layer(circle(0.5f, 0.5f, 0.09f), true)), StickerSet.Study),
            Sticker("flask", "Science", listOf(Layer(floatArrayOf(0.36f, 0.06f, 0.64f, 0.06f, 0.64f, 0.14f, 0.6f, 0.14f, 0.6f, 0.4f, 0.9f, 0.86f, 0.84f, 0.95f, 0.16f, 0.95f, 0.1f, 0.86f, 0.4f, 0.4f, 0.4f, 0.14f, 0.36f, 0.14f)), Layer(circle(0.42f, 0.76f, 0.06f), true), Layer(circle(0.6f, 0.82f, 0.045f), true), Layer(circle(0.54f, 0.64f, 0.035f), true)), StickerSet.Study),
            Sticker("cap", "Graduation", listOf(Layer(floatArrayOf(0.02f, 0.38f, 0.5f, 0.16f, 0.98f, 0.38f, 0.5f, 0.6f)), Layer(floatArrayOf(0.24f, 0.54f, 0.5f, 0.66f, 0.76f, 0.54f, 0.76f, 0.74f, 0.5f, 0.86f, 0.24f, 0.74f)), Layer(rect(0.88f, 0.42f, 0.92f, 0.76f))), StickerSet.Study),
            Sticker("sad", "Sad", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(circle(0.34f, 0.38f, 0.07f), true), Layer(circle(0.66f, 0.38f, 0.07f), true), Layer(flipped(smile(), 1.34f), true)), StickerSet.Feelings),
            Sticker("wow", "Wow", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(circle(0.34f, 0.36f, 0.08f), true), Layer(circle(0.66f, 0.36f, 0.08f), true), Layer(circle(0.5f, 0.68f, 0.13f), true)), StickerSet.Feelings),
            Sticker("wink", "Wink", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(rect(0.26f, 0.36f, 0.42f, 0.41f), true), Layer(circle(0.66f, 0.38f, 0.07f), true), Layer(smile(), true)), StickerSet.Feelings),
            Sticker("sleepy", "Tired", listOf(Layer(circle(0.5f, 0.5f, 0.47f)), Layer(rect(0.26f, 0.38f, 0.42f, 0.43f), true), Layer(rect(0.58f, 0.38f, 0.74f, 0.43f), true), Layer(circle(0.5f, 0.68f, 0.07f), true)), StickerSet.Feelings),
            Sticker("spark", "Sparkle", listOf(Layer(spark(0.44f, 0.54f, 0.42f)), Layer(spark(0.82f, 0.18f, 0.16f))), StickerSet.Feelings),
            Sticker("speech", "Speech", listOf(Layer(floatArrayOf(0.1f, 0.12f, 0.9f, 0.12f, 0.96f, 0.18f, 0.96f, 0.66f, 0.9f, 0.72f, 0.46f, 0.72f, 0.24f, 0.94f, 0.26f, 0.72f, 0.1f, 0.72f, 0.04f, 0.66f, 0.04f, 0.18f)), Layer(circle(0.3f, 0.42f, 0.055f), true), Layer(circle(0.5f, 0.42f, 0.055f), true), Layer(circle(0.7f, 0.42f, 0.055f), true)), StickerSet.Feelings),
            Sticker("sun", "Sun", (0 until 8).map { k -> Layer(turned(floatArrayOf(0.46f, 0.02f, 0.54f, 0.02f, 0.53f, 0.17f, 0.47f, 0.17f), k * 45.0)) } + Layer(circle(0.5f, 0.5f, 0.27f)), StickerSet.Nature),
            Sticker("moon", "Moon", listOf(Layer(moon())), StickerSet.Nature),
            Sticker("cloud", "Cloud", listOf(Layer(circle(0.28f, 0.58f, 0.2f)), Layer(circle(0.5f, 0.44f, 0.26f)), Layer(circle(0.74f, 0.58f, 0.19f)), Layer(rect(0.28f, 0.56f, 0.74f, 0.78f))), StickerSet.Nature),
            Sticker("drop", "Water", listOf(Layer(turned(pin(), 180.0))), StickerSet.Nature),
            Sticker("leaf", "Leaf", listOf(Layer(leaf()), Layer(floatArrayOf(0.1f, 0.94f, 0.06f, 0.9f, 0.68f, 0.28f, 0.72f, 0.32f), true)), StickerSet.Nature),
            Sticker("flower", "Flower", (0 until 6).map { k -> Layer(turned(circle(0.5f, 0.22f, 0.17f), k * 60.0)) } + Layer(circle(0.5f, 0.5f, 0.13f), true), StickerSet.Nature),
            Sticker("tree", "Tree", listOf(Layer(rect(0.44f, 0.72f, 0.56f, 0.96f)), Layer(floatArrayOf(0.5f, 0.04f, 0.76f, 0.38f, 0.24f, 0.38f)), Layer(floatArrayOf(0.5f, 0.2f, 0.84f, 0.58f, 0.16f, 0.58f)), Layer(floatArrayOf(0.5f, 0.38f, 0.92f, 0.78f, 0.08f, 0.78f))), StickerSet.Nature),
            Sticker("bolt", "Energy", listOf(Layer(floatArrayOf(0.58f, 0.03f, 0.16f, 0.56f, 0.46f, 0.56f, 0.38f, 0.97f, 0.84f, 0.4f, 0.54f, 0.4f))), StickerSet.Nature),
            Sticker("left", "Left", listOf(Layer(turned(right(), 180.0))), StickerSet.Arrows),
            Sticker("up", "Up", listOf(Layer(turned(right(), -90.0))), StickerSet.Arrows),
            Sticker("down", "Down", listOf(Layer(turned(right(), 90.0))), StickerSet.Arrows),
            Sticker("both", "Both ways", listOf(Layer(floatArrayOf(0.03f, 0.5f, 0.3f, 0.22f, 0.3f, 0.4f, 0.7f, 0.4f, 0.7f, 0.22f, 0.97f, 0.5f, 0.7f, 0.78f, 0.7f, 0.6f, 0.3f, 0.6f, 0.3f, 0.78f))), StickerSet.Arrows),
            Sticker("corner", "Then", listOf(Layer(floatArrayOf(0.12f, 0.08f, 0.3f, 0.08f, 0.3f, 0.56f, 0.6f, 0.56f, 0.6f, 0.36f, 0.94f, 0.65f, 0.6f, 0.94f, 0.6f, 0.74f, 0.12f, 0.74f))), StickerSet.Arrows),
            Sticker("chevrons", "Next", listOf(Layer(floatArrayOf(0.1f, 0.14f, 0.26f, 0.14f, 0.52f, 0.5f, 0.26f, 0.86f, 0.1f, 0.86f, 0.36f, 0.5f)), Layer(floatArrayOf(0.48f, 0.14f, 0.64f, 0.14f, 0.9f, 0.5f, 0.64f, 0.86f, 0.48f, 0.86f, 0.74f, 0.5f))), StickerSet.Arrows),
        )
    }

    fun get(name: String?): Sticker? = all.firstOrNull { it.name == name }

    /** Default sticker colours (ARGB). */
    val colors = listOf(0xFFF4B400.toInt(), 0xFFE53935.toInt(), 0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(), 0xFF212121.toInt())

    private fun circle(cx: Float, cy: Float, r: Float, n: Int = 28) =
        FloatArray(n * 2) { k -> val a = 2 * PI * (k / 2) / n; if (k % 2 == 0) cx + r * cos(a).toFloat() else cy + r * sin(a).toFloat() }

    private fun rect(l: Float, t: Float, r: Float, b: Float) = floatArrayOf(l, t, r, t, r, b, l, b)

    private fun right() = floatArrayOf(0.05f, 0.38f, 0.55f, 0.38f, 0.55f, 0.15f, 0.95f, 0.5f, 0.55f, 0.85f, 0.55f, 0.62f, 0.05f, 0.62f)

    /** [p] turned [deg] degrees about the middle of the box. */
    private fun turned(p: FloatArray, deg: Double): FloatArray {
        val c = cos(deg * PI / 180); val s = sin(deg * PI / 180)
        return FloatArray(p.size) { i ->
            val x = p[i / 2 * 2] - 0.5; val y = p[i / 2 * 2 + 1] - 0.5
            (0.5 + if (i % 2 == 0) x * c - y * s else x * s + y * c).toFloat()
        }
    }

    /** [p] upside down, moved so it stays in place ([sum] is top plus bottom). */
    private fun flipped(p: FloatArray, sum: Float) = FloatArray(p.size) { i -> if (i % 2 == 0) p[i] else sum - p[i] }

    private fun spark(cx: Float, cy: Float, r: Float) = FloatArray(16) { k ->
        val a = -PI / 2 + PI * (k / 2) / 4
        val d = if ((k / 2) % 2 == 0) r else r * 0.28f
        if (k % 2 == 0) cx + d * cos(a).toFloat() else cy + d * sin(a).toFloat()
    }

    private fun moon(n: Int = 30): FloatArray {
        val out = ArrayList<Float>()
        for (k in 0..n) { val a = PI * 0.28 + PI * 1.44 * k / n; out += (0.52 + 0.45 * cos(a)).toFloat(); out += (0.5 + 0.45 * sin(a)).toFloat() }
        for (k in n downTo 0) { val a = PI * 0.36 + PI * 1.28 * k / n; out += (0.7 + 0.36 * cos(a)).toFloat(); out += (0.5 + 0.36 * sin(a)).toFloat() }
        return out.toFloatArray()
    }

    private fun leaf(n: Int = 20): FloatArray {
        val out = ArrayList<Float>()
        for (k in 0..n) { val t = k / n.toDouble(); out += (0.16 + 0.76 * t).toFloat(); out += (0.84 - 0.76 * t - 0.3 * sin(PI * t)).toFloat() }
        for (k in n downTo 0) { val t = k / n.toDouble(); out += (0.16 + 0.76 * t + 0.02).toFloat(); out += (0.84 - 0.76 * t + 0.3 * sin(PI * t)).toFloat() }
        return FloatArray(out.size) { out[it].coerceIn(0.02f, 0.98f) }
    }

    /** The bent part of a question mark. */
    private fun hook(n: Int = 16): FloatArray {
        val out = ArrayList<Float>()
        for (k in 0..n) { val a = PI + PI * 1.4 * k / n; out += (0.5 + 0.2 * cos(a)).toFloat(); out += (0.36 + 0.2 * sin(a)).toFloat() }
        out += 0.56f; out += 0.66f; out += 0.44f; out += 0.66f; out += 0.44f; out += 0.52f
        for (k in n downTo 0) { val a = PI + PI * 1.25 * k / n; out += (0.5 + 0.1 * cos(a)).toFloat(); out += (0.36 + 0.1 * sin(a)).toFloat() }
        return out.toFloatArray()
    }

    private fun two(n: Int = 12): FloatArray {
        val out = ArrayList<Float>()
        for (k in 0..n) { val a = PI + PI * 1.2 * k / n; out += (0.5 + 0.17 * cos(a)).toFloat(); out += (0.38 + 0.17 * sin(a)).toFloat() }
        for (v in listOf(0.5f, 0.68f, 0.68f, 0.68f, 0.68f, 0.78f, 0.33f, 0.78f, 0.33f, 0.7f, 0.55f, 0.46f)) out += v
        for (k in n downTo 0) { val a = PI + PI * 1.1 * k / n; out += (0.5 + 0.07 * cos(a)).toFloat(); out += (0.38 + 0.07 * sin(a)).toFloat() }
        return out.toFloatArray()
    }

    private fun star(): FloatArray = FloatArray(20) { k ->
        val i = k / 2
        val r = if (i % 2 == 0) 0.48f else 0.2f
        val a = -PI / 2 + PI * i / 5
        if (k % 2 == 0) 0.5f + r * cos(a).toFloat() else 0.53f + r * sin(a).toFloat()
    }

    private fun heart(n: Int = 40): FloatArray = FloatArray(n * 2) { k ->
        val t = 2 * PI * (k / 2) / n
        val x = 16 * sin(t) * sin(t) * sin(t)
        val y = 13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)
        if (k % 2 == 0) (0.5 + x / 34).toFloat() else (0.47 - y / 34).toFloat()
    }

    private fun cross(): FloatArray {
        val a = 0.12f; val c = 0.5f
        return floatArrayOf(
            0.1f, 0.1f + a, 0.1f + a, 0.1f, c, c - a, 0.9f - a, 0.1f, 0.9f, 0.1f + a, c + a, c,
            0.9f, 0.9f - a, 0.9f - a, 0.9f, c, c + a, 0.1f + a, 0.9f, 0.1f, 0.9f - a, c - a, c,
        )
    }

    private fun smile(n: Int = 14): FloatArray {
        val out = ArrayList<Float>()
        for (k in 0..n) { val a = PI * k / n; out += (0.5 + 0.26 * cos(a)).toFloat(); out += (0.56 + 0.2 * sin(a)).toFloat() }
        for (k in n downTo 0) { val a = PI * k / n; out += (0.5 + 0.2 * cos(a)).toFloat(); out += (0.58 + 0.12 * sin(a)).toFloat() }
        return out.toFloatArray()
    }

    private fun pin(n: Int = 24): FloatArray {
        val out = ArrayList<Float>()
        // Round head from the lower right, over the top, to the lower left, then the point.
        for (k in 0..n) { val a = PI * 0.25 - PI * 1.5 * k / n; out += (0.5 + 0.3 * cos(a)).toFloat(); out += (0.36 + 0.3 * sin(a)).toFloat() }
        out += 0.5f; out += 0.96f
        return out.toFloatArray()
    }
}
