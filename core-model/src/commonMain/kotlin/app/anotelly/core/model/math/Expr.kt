package app.anotelly.core.model.math

import kotlin.math.*

/** What is wrong with what was typed, in words for the user. */
class MathException(message: String) : Exception(message)

/** A formula as a tree (docs/features/tables-and-maths.md). Immutable. */
sealed interface Expr {
    data class Num(val v: Double) : Expr
    data class Var(val name: String) : Expr
    data class Neg(val a: Expr) : Expr
    data class Bin(val op: Char, val a: Expr, val b: Expr) : Expr
    data class Call(val name: String, val args: List<Expr>) : Expr

    fun vars(): Set<String> = when (this) {
        is Num -> emptySet()
        is Var -> setOf(name)
        is Neg -> a.vars()
        is Bin -> a.vars() + b.vars()
        is Call -> args.fold(emptySet()) { s, e -> s + e.vars() }
    }
}

/** Functions of one or more numbers, by the name typed. */
object MathFunctions {
    /** Angles are in radians unless [degrees]. NaN where the function has no value. */
    fun call(name: String, a: List<Double>, degrees: Boolean): Double {
        fun one(): Double { if (a.size != 1) throw MathException("$name needs one number"); return a[0] }
        fun many(): List<Double> { if (a.isEmpty()) throw MathException("$name needs at least one number"); return a }
        fun rad(x: Double) = if (degrees) x * PI / 180 else x
        fun deg(x: Double) = if (degrees) x * 180 / PI else x
        return when (name) {
            "sin" -> tidy(sin(rad(one()))); "cos" -> tidy(cos(rad(one())))
            "tan" -> { val c = tidy(cos(rad(one()))); if (c == 0.0) Double.NaN else tidy(sin(rad(a[0]))) / c }
            "asin" -> deg(asin(one())); "acos" -> deg(acos(one())); "atan" -> deg(atan(one()))
            "sinh" -> sinh(one()); "cosh" -> cosh(one()); "tanh" -> tanh(one())
            "sqrt" -> sqrt(one()); "cbrt" -> cbrt(one()); "abs" -> abs(one())
            "exp" -> exp(one()); "ln" -> ln(one())
            "log" -> if (a.size == 2) ln(a[0]) / ln(a[1]) else log10(one())
            "log2" -> log2(one())
            "floor" -> floor(one()); "ceil" -> ceil(one())
            "round" -> if (a.size == 2) { val k = 10.0.pow(a[1].roundToInt()); kotlin.math.round(a[0] * k) / k } else kotlin.math.round(one())
            "sign" -> sign(one())
            "fact" -> factorial(one())
            "sum" -> many().sum(); "average", "avg", "mean" -> many().average()
            "min" -> many().min(); "max" -> many().max(); "count" -> a.size.toDouble(); "product" -> many().fold(1.0) { x, y -> x * y }
            "median" -> many().sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }
            else -> throw MathException("\"$name\" is not a function here")
        }
    }

    /** sin(pi) is 0, not 1.2e-16. */
    private fun tidy(x: Double) = if (abs(x) < 1e-15) 0.0 else x

    private fun factorial(x: Double): Double {
        if (x < 0 || x != floor(x) || x > 170) return Double.NaN
        var r = 1.0
        for (k in 2..x.toInt()) r *= k
        return r
    }

    val names = setOf("sin", "cos", "tan", "asin", "acos", "atan", "sinh", "cosh", "tanh", "sqrt", "cbrt", "abs", "exp", "ln", "log", "log2", "floor", "ceil",
        "round", "sign", "fact", "sum", "average", "avg", "mean", "min", "max", "count", "product", "median")
}

/**
 * Reads formulas as people write them: `2x(x+1)`, `3½`, `√2`, `5%`, `4!`, `x²`, `|x|`, `sin x`. [refs] turns names such as A1 into cell references
 * instead of products of letters. Everything after the first problem is reported, never guessed.
 */
class MathParser(text: String, private val refs: Boolean = false) {
    private val s = normal(text)
    private var i = 0

    fun parse(): Expr {
        if (s.isBlank()) throw MathException("Nothing to work out yet")
        // Each bracket is a step deeper: without a limit, thousands of them end the app.
        if (s.length > 1000) throw MathException("This formula is too long")
        val e = sum()
        skip()
        if (i < s.length) throw MathException(if (s[i] == ')') "There is a ) too many" else "Cannot read \"${s.substring(i).take(12)}\"")
        return e
    }

    private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
    private fun peek(): Char { skip(); return if (i < s.length) s[i] else '\u0000' }

    private fun sum(): Expr {
        var a = product()
        while (true) a = when (peek()) { '+' -> { i++; Expr.Bin('+', a, product()) } '-' -> { i++; Expr.Bin('-', a, product()) } else -> return a }
    }

    private fun product(): Expr {
        var a = unary()
        while (true) {
            val c = peek()
            a = when {
                c == '*' -> { i++; Expr.Bin('*', a, unary()) }
                c == '/' -> { i++; Expr.Bin('/', a, unary()) }
                // 2x, 3(x+1), (a)(b): a product with no sign.
                c == '(' || c.isLetter() || c.isDigit() || c == '.' -> Expr.Bin('*', a, power())
                else -> return a
            }
        }
    }

    private fun unary(): Expr = when (peek()) { '-' -> { i++; Expr.Neg(unary()) } '+' -> { i++; unary() } else -> power() }

    private fun power(): Expr {
        val base = postfix()
        // Right to left, and the sign belongs to the exponent: 2^-3.
        return if (peek() == '^') { i++; Expr.Bin('^', base, if (peek() == '-') { i++; Expr.Neg(power()) } else power()) } else base
    }

    private fun postfix(): Expr {
        var a = atom()
        while (true) a = when (peek()) { '!' -> { i++; Expr.Call("fact", listOf(a)) } '%' -> { i++; Expr.Bin('/', a, Expr.Num(100.0)) } else -> return a }
    }

    private fun atom(): Expr {
        val c = peek()
        return when {
            c == '(' -> { i++; val e = sum(); if (peek() != ')') throw MathException("A ) is missing"); i++; e }
            c == '|' -> { i++; val e = sum(); if (peek() != '|') throw MathException("A | is missing"); i++; Expr.Call("abs", listOf(e)) }
            c.isDigit() || c == '.' -> number()
            c.isLetter() -> name()
            c == '\u0000' -> throw MathException("Something is missing at the end")
            else -> throw MathException("Cannot read \"$c\" here")
        }
    }

    private fun number(): Expr {
        val from = i
        while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
        // 1.5e3 and 2E-4, but not 2e (twice Euler's number).
        if (i < s.length && s[i] in "eE" && (s.getOrNull(i + 1)?.isDigit() == true || s.getOrNull(i + 1) in setOf('-', '+') && s.getOrNull(i + 2)?.isDigit() == true)) {
            i += 2
            while (i < s.length && s[i].isDigit()) i++
        }
        val t = s.substring(from, i)
        return Expr.Num(t.toDoubleOrNull() ?: throw MathException("\"$t\" is not a number"))
    }

    private fun name(): Expr {
        val from = i
        while (i < s.length && s[i].isLetter()) i++
        val word = s.substring(from, i)
        val low = word.lowercase()
        if (refs && i < s.length && s[i].isDigit() && low !in MathFunctions.names) {
            while (i < s.length && s[i].isDigit()) i++
            return Expr.Var(s.substring(from, i).uppercase())
        }
        if (low == "log" && s.startsWith("2(", i)) { i++; return Expr.Call("log2", arguments()) }
        if (low in MathFunctions.names) return if (peek() == '(') Expr.Call(low, arguments()) else Expr.Call(low, listOf(power()))
        if (low == "pi") return Expr.Num(PI)
        // Letters side by side are a product: ab is a times b. A function's name inside them still counts: xsin(x).
        val fn = MathFunctions.names.filter { it.length > 2 }.sortedByDescending { it.length }.firstOrNull { low.contains(it) }
        val stop = if (fn != null) low.indexOf(fn) else 1
        if (stop == 0 || word.length == 1) return letter(word)
        i = from + if (fn != null) stop else 1
        return if (stop == 1) letter(word.take(1)) else MathParser(word.take(stop)).parse()
    }

    private fun letter(w: String): Expr = if (w == "e") Expr.Num(E) else if (w == "π") Expr.Num(PI) else Expr.Var(w)

    private fun arguments(): List<Expr> {
        peek(); i++
        val out = ArrayList<Expr>()
        if (peek() == ')') { i++; return out }
        while (true) {
            val first = sum()
            if (refs && peek() == ':') { i++; val last = sum(); out += range(first, last) } else out += first
            when (peek()) { ',', ';' -> i++; ')' -> { i++; return out } else -> throw MathException("A ) is missing") }
        }
    }

    private fun range(a: Expr, b: Expr): List<Expr> {
        val from = (a as? Expr.Var)?.let { CellRef.parse(it.name) }; val to = (b as? Expr.Var)?.let { CellRef.parse(it.name) }
        if (from == null || to == null) throw MathException("A range looks like A1:A5")
        // A1:ZZ9999 would be seven million cells.
        if ((kotlin.math.abs(from.row - to.row) + 1L) * (kotlin.math.abs(from.col - to.col) + 1) > 4000) throw MathException("This range is too large")
        val out = ArrayList<Expr>()
        for (r in minOf(from.row, to.row)..maxOf(from.row, to.row)) for (c in minOf(from.col, to.col)..maxOf(from.col, to.col)) out += Expr.Var(CellRef(r, c).toString())
        return out
    }

    companion object {
        private val SUPER = "⁰¹²³⁴⁵⁶⁷⁸⁹"
        private val HALVES = mapOf('½' to "(1/2)", '¼' to "(1/4)", '¾' to "(3/4)", '⅓' to "(1/3)", '⅔' to "(2/3)")

        /** One way of writing every sign. Also what a handwriting reader makes of them. */
        fun normal(text: String): String {
            val out = StringBuilder()
            var k = 0
            while (k < text.length) {
                val c = text[k]
                when {
                    c in "×·∙⋅✕✖*" -> out.append('*')
                    c in "÷∕⁄" -> out.append('/')
                    c in "−–—‐" -> out.append('-')
                    c == '√' -> out.append("sqrt")
                    c in "[{" -> out.append('(')
                    c in "]}" -> out.append(')')
                    c == '⁻' -> { out.append("^-"); k++; while (k < text.length && text[k] in SUPER) out.append(SUPER.indexOf(text[k++])); continue }
                    c in SUPER -> { out.append("^"); while (k < text.length && text[k] in SUPER) out.append(SUPER.indexOf(text[k++])); continue }
                    // 3½ is three and a half, not three times a half.
                    c in HALVES -> if (out.lastOrNull()?.isDigit() == true) {
                        var b = out.length; while (b > 0 && (out[b - 1].isDigit() || out[b - 1] == '.')) b--
                        val whole = out.substring(b); out.setLength(b); out.append("($whole+${HALVES.getValue(c)})")
                    } else out.append(HALVES.getValue(c))
                    // 1,000 is a thousand; f(1,2) is two numbers.
                    c == ',' && out.lastOrNull()?.isDigit() == true && text.drop(k + 1).take(3).let { it.length == 3 && it.all(Char::isDigit) } &&
                        text.getOrNull(k + 4)?.isDigit() != true && '(' !in out -> Unit
                    else -> out.append(c)
                }
                k++
            }
            return out.toString()
        }
    }
}

/** A cell by its place, written A1. */
data class CellRef(val row: Int, val col: Int) {
    override fun toString() = columnName(col) + (row + 1)

    companion object {
        fun columnName(col: Int): String { var c = col; val sb = StringBuilder(); do { sb.insert(0, 'A' + c % 26); c = c / 26 - 1 } while (c >= 0); return sb.toString() }
        fun parse(s: String): CellRef? {
            val m = Regex("([A-Za-z]{1,2})([0-9]{1,4})").matchEntire(s) ?: return null
            var col = 0
            for (ch in m.groupValues[1].uppercase()) col = col * 26 + (ch - 'A' + 1)
            return CellRef(m.groupValues[2].toInt() - 1, col - 1).takeIf { it.row >= 0 }
        }
    }
}

fun Expr.eval(vars: Map<String, Double> = emptyMap(), degrees: Boolean = false): Double = eval(degrees) { vars[it] }

fun Expr.eval(degrees: Boolean, lookup: (String) -> Double?): Double = when (this) {
    is Expr.Num -> v
    is Expr.Var -> lookup(name) ?: throw MathException("What is $name?")
    is Expr.Neg -> -a.eval(degrees, lookup)
    is Expr.Bin -> {
        val x = a.eval(degrees, lookup); val y = b.eval(degrees, lookup)
        when (op) { '+' -> x + y; '-' -> x - y; '*' -> x * y; '/' -> if (y == 0.0) Double.NaN else x / y; else -> realPower(x, y, b) }
    }
    is Expr.Call -> MathFunctions.call(name, args.map { it.eval(degrees, lookup) }, degrees)
}

/** (-8)^(1/3) is -2: an odd root of a negative number has a value. */
private fun realPower(x: Double, y: Double, e: Expr): Double {
    if (x >= 0 || y == floor(y)) return x.pow(y)
    val d = (e as? Expr.Bin)?.takeIf { it.op == '/' }?.let { (it.b as? Expr.Num)?.v }
    val n = (e as? Expr.Bin)?.takeIf { it.op == '/' }?.let { (it.a as? Expr.Num)?.v }
    return if (d != null && n != null && d % 2.0 != 0.0 && d == floor(d) && n == floor(n)) { val r = (-x).pow(y); if (n % 2.0 != 0.0) -r else r } else Double.NaN
}

/** Numbers and formulas as people write them. */
object MathText {
    /** A number without computer noise: 0.1+0.2 is 0.3. */
    fun number(v: Double, digits: Int = 10): String {
        if (v.isNaN()) return "no value"
        if (v.isInfinite()) return if (v > 0) "∞" else "−∞"
        if (v == 0.0) return "0"
        val mag = abs(v)
        if (mag >= 1e12 || mag < 1e-6) {
            var exp = floor(log10(mag)).toInt(); var m = v / 10.0.pow(exp)
            if (abs(m) >= 10) { m /= 10; exp++ }
            return trim(m, 6) + "×10^" + (if (exp < 0) "−${-exp}" else "$exp")
        }
        return trim(v, (digits - 1 - floor(log10(mag)).toInt()).coerceIn(0, 10))
    }

    private fun trim(v: Double, places: Int): String {
        val k = 10.0.pow(places)
        val r = kotlin.math.round(abs(v) * k)
        val whole = floor(r / k)
        val frac = (r - whole * k).toLong()
        val tail = if (places == 0 || frac == 0L) "" else "." + frac.toString().padStart(places, '0').trimEnd('0')
        val body = whole.toLong().toString() + tail
        return if (v < 0 && body != "0") "−$body" else body
    }

    /** [v] as a fraction of small whole numbers, or null when it is whole or not one. */
    fun fraction(v: Double, most: Int = 1000): Pair<Long, Long>? {
        if (!v.isFinite() || abs(v) > 1e9 || abs(v - kotlin.math.round(v)) < 1e-11) return null
        // Continued fraction: the best approximations in turn.
        var h0 = 0L; var h1 = 1L; var k0 = 1L; var k1 = 0L; var x = abs(v)
        repeat(20) {
            val a = floor(x).toLong()
            val h2 = a * h1 + h0; val k2 = a * k1 + k0
            if (k2 > most) return null
            h0 = h1; h1 = h2; k0 = k1; k1 = k2
            if (abs(h1.toDouble() / k1 - abs(v)) < 1e-11 * maxOf(1.0, abs(v))) return (if (v < 0) -h1 else h1) to k1
            if (x == a.toDouble()) return null
            x = 1 / (x - a)
        }
        return null
    }

    /** A whole number, a small fraction, or decimals. */
    fun exact(v: Double): String = fraction(v)?.takeIf { it.second <= 100 }?.let { (n, d) -> "${if (n < 0) "−" else ""}${abs(n)}/$d" } ?: number(v)

    fun of(e: Expr): String = write(e, 0)

    private fun write(e: Expr, outer: Int): String {
        fun wrap(p: Int, t: String) = if (p < outer) "($t)" else t
        return when (e) {
            is Expr.Num -> when { e.v == PI -> "π"; e.v == E -> "e"; e.v < 0 -> wrap(1, number(e.v)); else -> number(e.v) }
            is Expr.Var -> e.name
            is Expr.Neg -> wrap(1, "−" + write(e.a, 2))
            is Expr.Call -> if (e.name == "fact") write(e.args[0], 5) + "!" else if (e.name == "sqrt") "√(" + write(e.args[0], 0) + ")" else e.name + "(" + e.args.joinToString(", ") { write(it, 0) } + ")"
            is Expr.Bin -> when (e.op) {
                '+' -> wrap(1, write(e.a, 1) + " + " + write(e.b, 1))
                '-' -> wrap(1, write(e.a, 1) + " − " + write(e.b, 2))
                '*' -> wrap(2, if (e.a is Expr.Num && e.b !is Expr.Num && !(e.b is Expr.Bin && e.b.op == '^' && e.b.a is Expr.Num)) write(e.a, 2) + write(e.b, 3) else write(e.a, 2) + "·" + write(e.b, 3))
                '/' -> wrap(2, write(e.a, 2) + "/" + write(e.b, 3))
                else -> wrap(4, write(e.a, 5) + "^" + write(e.b, 5))
            }
        }
    }
}

/** Makes [e] shorter without changing its value: 0·x, 1·x, x+0, numbers worked out. */
fun Expr.simplified(): Expr {
    fun num(e: Expr) = (e as? Expr.Num)?.v
    return when (this) {
        is Expr.Num, is Expr.Var -> this
        is Expr.Neg -> when (val x = a.simplified()) { is Expr.Num -> Expr.Num(-x.v); is Expr.Neg -> x.a; else -> Expr.Neg(x) }
        is Expr.Call -> Expr.Call(name, args.map { it.simplified() })
        is Expr.Bin -> {
            val x = a.simplified(); val y = b.simplified(); val m = num(x); val n = num(y)
            when {
                m != null && n != null && (op != '/' || n != 0.0 && MathText.fraction(m / n) == null) && m != PI && n != PI && m != E && n != E ->
                    Expr.Num(Expr.Bin(op, x, y).eval())
                op == '+' && m == 0.0 -> y
                (op == '+' || op == '-') && n == 0.0 -> x
                op == '+' && y is Expr.Neg -> Expr.Bin('-', x, y.a).simplified()
                op == '-' && y is Expr.Neg -> Expr.Bin('+', x, y.a).simplified()
                op == '-' && m == 0.0 -> Expr.Neg(y).simplified()
                op == '*' && (m == 0.0 || n == 0.0) -> Expr.Num(0.0)
                op == '*' && m == 1.0 -> y
                op == '*' && n == 1.0 -> x
                op == '*' && m == -1.0 -> Expr.Neg(y).simplified()
                op == '*' && x is Expr.Neg -> Expr.Neg(Expr.Bin('*', x.a, y)).simplified()
                op == '*' && y is Expr.Neg -> Expr.Neg(Expr.Bin('*', x, y.a)).simplified()
                op == '*' && n != null && m == null -> Expr.Bin('*', y, x).simplified()
                op == '*' && m != null && y is Expr.Bin && y.op == '*' && num(y.a) != null -> Expr.Bin('*', Expr.Num(m * num(y.a)!!), y.b).simplified()
                op == '/' && m == 0.0 && n != 0.0 -> Expr.Num(0.0)
                op == '/' && n == 1.0 -> x
                op == '^' && n == 1.0 -> x
                op == '^' && n == 0.0 -> Expr.Num(1.0)
                op == '^' && m == 1.0 -> Expr.Num(1.0)
                else -> Expr.Bin(op, x, y)
            }
        }
    }
}

/** The slope of this formula as [v] changes. */
fun Expr.derivative(v: String): Expr = slope(v).simplified()

private fun Expr.slope(v: String): Expr {
    fun n(x: Double) = Expr.Num(x)
    fun mul(a: Expr, b: Expr) = Expr.Bin('*', a, b)
    fun div(a: Expr, b: Expr) = Expr.Bin('/', a, b)
    fun pow(a: Expr, b: Expr) = Expr.Bin('^', a, b)
    if (v !in vars()) return n(0.0)
    return when (this) {
        is Expr.Num -> n(0.0)
        is Expr.Var -> n(1.0)
        is Expr.Neg -> Expr.Neg(a.slope(v))
        is Expr.Bin -> when (op) {
            '+', '-' -> Expr.Bin(op, a.slope(v), b.slope(v))
            '*' -> Expr.Bin('+', mul(a.slope(v), b), mul(a, b.slope(v)))
            '/' -> if (v !in b.vars()) div(a.slope(v), b) else div(Expr.Bin('-', mul(a.slope(v), b), mul(a, b.slope(v))), pow(b, n(2.0)))
            else -> when {
                v !in b.vars() -> mul(mul(b, pow(a, Expr.Bin('-', b, n(1.0)).simplified())), a.slope(v))
                v !in a.vars() -> mul(mul(this, Expr.Call("ln", listOf(a))), b.slope(v))
                else -> mul(this, Expr.Bin('+', mul(b.slope(v), Expr.Call("ln", listOf(a))), mul(b, div(a.slope(v), a))))
            }
        }
        is Expr.Call -> {
            val u = args.singleOrNull() ?: throw MathException("The slope of $name is not supported")
            val outer = when (name) {
                "sin" -> Expr.Call("cos", listOf(u)); "cos" -> Expr.Neg(Expr.Call("sin", listOf(u)))
                "tan" -> div(n(1.0), pow(Expr.Call("cos", listOf(u)), n(2.0)))
                "exp" -> this; "ln" -> div(n(1.0), u); "log" -> div(n(1.0), mul(u, Expr.Call("ln", listOf(n(10.0))))); "log2" -> div(n(1.0), mul(u, Expr.Call("ln", listOf(n(2.0)))))
                "sqrt" -> div(n(1.0), mul(n(2.0), this)); "cbrt" -> div(n(1.0), mul(n(3.0), pow(this, n(2.0))))
                "asin" -> div(n(1.0), Expr.Call("sqrt", listOf(Expr.Bin('-', n(1.0), pow(u, n(2.0)))))); "acos" -> Expr.Neg(div(n(1.0), Expr.Call("sqrt", listOf(Expr.Bin('-', n(1.0), pow(u, n(2.0)))))))
                "atan" -> div(n(1.0), Expr.Bin('+', n(1.0), pow(u, n(2.0))))
                "sinh" -> Expr.Call("cosh", listOf(u)); "cosh" -> Expr.Call("sinh", listOf(u)); "abs" -> Expr.Call("sign", listOf(u))
                else -> throw MathException("The slope of $name is not supported")
            }
            mul(outer, u.slope(v))
        }
    }
}
