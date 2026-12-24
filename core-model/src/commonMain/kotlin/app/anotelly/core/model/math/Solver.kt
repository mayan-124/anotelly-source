package app.anotelly.core.model.math

import kotlin.math.*

/** What the maths helper found: the [answer] first, then how ([steps]), then what else is true ([facts]). */
data class MathResult(
    val kind: Kind,
    val answer: String,
    val steps: List<String> = emptyList(),
    val facts: List<Pair<String, String>> = emptyList(),
    /** Formulas worth drawing, in the letter x. */
    val graphs: List<String> = emptyList(),
) {
    enum class Kind { Value, Formula, Equation, System, Problem }
}

/** Values, equations, systems and formulas (docs/features/tables-and-maths.md). Never guesses: what it cannot do it says. */
object MathSolver {
    fun solve(text: String, degrees: Boolean = false): MathResult = try {
        val lines = text.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val equations = lines.filter { '=' in it }
        when {
            lines.isEmpty() -> throw MathException("Nothing to work out yet")
            equations.size > 1 -> system(equations.map(::sides))
            lines.size > 1 -> throw MathException("One sum or equation at a time, or one equation on each line")
            equations.size == 1 -> equation(lines[0], degrees)
            else -> formula(lines[0], degrees)
        }
    } catch (e: MathException) { MathResult(MathResult.Kind.Problem, e.message!!) }

    private fun sides(t: String): Pair<Expr, Expr> {
        val p = t.split('=')
        if (p.size != 2 || p.any { it.isBlank() }) throw MathException("An equation has one = with something on both sides")
        return MathParser(p[0]).parse() to MathParser(p[1]).parse()
    }

    private fun formula(t: String, degrees: Boolean): MathResult {
        val e = MathParser(t).parse()
        val vars = e.vars()
        if (vars.isEmpty()) {
            val v = e.eval(degrees = degrees)
            if (v.isNaN()) return MathResult(MathResult.Kind.Problem, "This has no value: it divides by zero or takes the root of a negative number")
            val facts = ArrayList<Pair<String, String>>()
            MathText.fraction(v)?.let { (n, d) ->
                facts += "As a fraction" to MathText.exact(v).let { if ('/' in it) it else "$n/$d" }
                if (abs(n) > d) facts += "Mixed" to "${if (n < 0) "−" else ""}${abs(n) / d} ${abs(n) % d}/$d"
                facts += "As a percentage" to MathText.number(v * 100) + "%"
            }
            if (v == floor(v) && abs(v) in 2.0..1e12) factors(abs(v).toLong()).let { if (it.size > 1) facts += "Prime factors" to it.groupingBy { p -> p }.eachCount().entries.joinToString(" × ") { (p, c) -> if (c == 1) "$p" else "$p^$c" } }
            return MathResult(MathResult.Kind.Value, MathText.number(v), facts = facts)
        }
        if (vars.size > 1) return MathResult(MathResult.Kind.Formula, MathText.of(e.simplified()), facts = listOf("Letters" to vars.sorted().joinToString(", ")))
        val x = vars.first()
        val facts = ArrayList<Pair<String, String>>()
        val p = polynomial(e, x)
        if (p != null) {
            facts += "Expanded" to polyText(p, x)
            val roots = realRoots(p)
            if (roots.isNotEmpty()) facts += "Zero at" to roots.joinToString(" and ") { "$x = " + MathText.exact(it) }
            factored(p, x)?.let { facts += "Factored" to it }
        }
        runCatching { facts += "Slope" to MathText.of(polynomial(e.derivative(x), x)?.let { polyExpr(it, x) } ?: e.derivative(x)) }
        return MathResult(MathResult.Kind.Formula, if (p != null) polyText(p, x) else MathText.of(e.simplified()), facts = facts, graphs = listOf(inX(e, x)))
    }

    /** The formula with its letter written x, for the graph. */
    private fun inX(e: Expr, v: String): String = plain(rename(e, v))
    private fun rename(e: Expr, v: String): Expr = when (e) {
        is Expr.Num -> e; is Expr.Var -> if (e.name == v) Expr.Var("x") else e; is Expr.Neg -> Expr.Neg(rename(e.a, v))
        is Expr.Bin -> Expr.Bin(e.op, rename(e.a, v), rename(e.b, v)); is Expr.Call -> Expr.Call(e.name, e.args.map { rename(it, v) })
    }
    private fun plain(e: Expr) = MathText.of(e.simplified())

    private fun equation(t: String, degrees: Boolean): MathResult {
        val (l, r) = sides(t)
        val vars = l.vars() + r.vars()
        if (vars.isEmpty()) {
            val a = l.eval(degrees = degrees); val b = r.eval(degrees = degrees)
            val same = abs(a - b) <= 1e-9 * maxOf(1.0, abs(a), abs(b))
            return MathResult(MathResult.Kind.Equation, if (same) "True" else "Not true", listOf("Left side: ${MathText.number(a)}", "Right side: ${MathText.number(b)}"))
        }
        // y = something in x is a curve, not a question.
        if (l is Expr.Var && l.name !in r.vars() && r.vars().size == 1) return formula(t.substringAfter('='), degrees).let { it.copy(answer = l.name + " = " + it.answer) }
        if (vars.size > 1) return rearranged(l, r, vars)
        val x = vars.first()
        val f = Expr.Bin('-', l, r)
        val graphs = listOf(inX(l, x), inX(r, x))
        val p = polynomial(f, x) ?: return numeric(f, x, degrees, graphs)
        val pl = polynomial(l, x)!!; val pr = polynomial(r, x)!!
        val steps = ArrayList<String>()
        steps += "${polyText(pl, x)} = ${polyText(pr, x)}"
        val degree = degreeOf(p)
        return when (degree) {
            0 -> MathResult(MathResult.Kind.Equation, if (abs(p[0]) < 1e-12) "True for every $x" else "No solution", steps + "$x disappears: ${MathText.exact(p[0])} = 0")
            1 -> {
                val a = p[1]; val b = -p[0]
                if (pr.getOrElse(1) { 0.0 } != 0.0 || pl[0] != 0.0) steps += "Bring $x to one side: ${term(a, x)} = ${MathText.exact(b)}"
                if (a != 1.0) steps += "Divide both sides by ${MathText.exact(a)}"
                val v = b / a
                val near = if (MathText.fraction(v) != null) listOf("In decimals" to MathText.number(v)) else emptyList()
                MathResult(MathResult.Kind.Equation, "$x = ${MathText.exact(v)}", steps + "Check: ${MathText.number(l.eval(mapOf(x to v), degrees))} = ${MathText.number(r.eval(mapOf(x to v), degrees))}", near, graphs)
            }
            2 -> quadratic(p, x, steps, graphs)
            else -> {
                steps += "Bring everything to one side: ${polyText(p, x)} = 0"
                val roots = realRoots(p)
                if (roots.isEmpty()) MathResult(MathResult.Kind.Equation, "No real solution", steps, graphs = graphs)
                else MathResult(MathResult.Kind.Equation, roots.joinToString(" or ") { "$x = " + MathText.exact(it) }, steps + listOfNotNull(factored(p, x)?.let { "Factored: $it = 0" }) + "Found by halving the gap around each change of sign", graphs = graphs)
            }
        }
    }

    private fun quadratic(p: DoubleArray, x: String, before: List<String>, graphs: List<String>): MathResult {
        val (c, b, a) = p
        val steps = ArrayList(before)
        steps += "Bring everything to one side: ${polyText(p, x)} = 0"
        steps += "a = ${MathText.exact(a)}, b = ${MathText.exact(b)}, c = ${MathText.exact(c)}"
        val d = b * b - 4 * a * c
        steps += "b² − 4ac = ${MathText.exact(d)}"
        val top = -b / (2 * a)
        val facts = listOf("Turning point" to "(${MathText.exact(top)}, ${MathText.exact(a * top * top + b * top + c)})", "Sum of solutions" to MathText.exact(-b / a), "Product of solutions" to MathText.exact(c / a))
        if (d < -1e-12) {
            steps += "It is below zero, so no real number works"
            return MathResult(MathResult.Kind.Equation, "No real solution", steps, facts + ("With i" to "$x = ${MathText.exact(top)} ± ${MathText.exact(sqrt(-d) / (2 * abs(a)))}i"), graphs)
        }
        if (abs(d) <= 1e-12) return MathResult(MathResult.Kind.Equation, "$x = ${MathText.exact(top)}", steps + "It is zero, so there is one solution: $x = −b / 2a", facts, graphs)
        val s = sqrt(d)
        steps += "$x = (−b ± √(b² − 4ac)) / 2a = (${MathText.exact(-b)} ± ${rootText(d)}) / ${MathText.exact(2 * a)}"
        val r = listOf((-b - s) / (2 * a), (-b + s) / (2 * a)).sorted()
        val exact = if (abs(s - round(s)) > 1e-9 && MathText.fraction(s) == null) facts + ("Exactly" to "$x = (${MathText.exact(-b)} ± ${rootText(d)}) / ${MathText.exact(2 * a)}") else facts
        return MathResult(MathResult.Kind.Equation, r.joinToString(" or ") { "$x = " + MathText.exact(it) }, steps + listOfNotNull(factored(p, x)?.let { "Factored: $it = 0" }), exact, graphs)
    }

    /** √12 is written 2√3. */
    fun rootText(d: Double): String {
        val r = sqrt(d)
        if (abs(r - round(r)) < 1e-9 || MathText.fraction(r) != null) return MathText.exact(r)
        if (d != floor(d) || d > 1e9) return "√${MathText.exact(d)}"
        var n = d.toLong(); var out = 1L; var k = 2L
        while (k * k <= n) { while (n % (k * k) == 0L) { n /= k * k; out *= k }; k++ }
        return (if (out == 1L) "" else "$out") + "√$n"
    }

    /** Zeros of any formula: changes of sign, and places where it only touches zero. */
    private fun numeric(f: Expr, x: String, degrees: Boolean, graphs: List<String>): MathResult {
        val span = if (degrees) 360.0 else 50.0
        val roots = zeros(-span, span, 8000) { v -> f.eval(mapOf(x to v), degrees) }
        val steps = listOf("No formula solves this one, so it was searched from −${span.toInt()} to ${span.toInt()}")
        if (roots.isEmpty()) return MathResult(MathResult.Kind.Equation, "No solution between −${span.toInt()} and ${span.toInt()}", steps, graphs = graphs)
        val shown = roots.sortedBy { abs(it) }.take(6).sorted()
        return MathResult(MathResult.Kind.Equation, shown.joinToString(" or ") { "$x ≈ " + MathText.number(it, 7) }, steps + if (roots.size > shown.size) listOf("The ${shown.size} nearest to zero of ${roots.size} are shown") else emptyList(), graphs = graphs)
    }

    fun zeros(from: Double, to: Double, steps: Int, f: (Double) -> Double): List<Double> {
        val out = ArrayList<Double>()
        fun add(v: Double) { val t = if (abs(v - round(v)) < 1e-7) round(v) else v; if (out.none { abs(it - t) < 1e-6 * maxOf(1.0, abs(t)) }) out += t }
        val h = (to - from) / steps
        var a = from; var fa = f(a); var before = Double.NaN
        for (k in 1..steps) {
            val b = from + k * h; val fb = f(b)
            if (fa == 0.0) add(a)
            else if (fa.isFinite() && fb.isFinite() && fa * fb < 0) {
                var lo = a; var hi = b; var flo = fa
                repeat(80) { val m = (lo + hi) / 2; val fm = f(m); if (fm == 0.0) { lo = m; hi = m } else if (flo * fm < 0) hi = m else { lo = m; flo = fm } }
                // A jump (tan at 90 degrees) also changes sign: there the value does not get small.
                if (abs(f((lo + hi) / 2)) < 1e-4 * maxOf(1.0, minOf(abs(fa), abs(fb)))) add((lo + hi) / 2)
            } else if (before.isFinite() && fa.isFinite() && fb.isFinite() && abs(fa) <= abs(before) && abs(fa) <= abs(fb) && abs(fa) < 0.05) {
                var lo = a - h; var hi = b
                repeat(80) { val m1 = lo + (hi - lo) / 3; val m2 = hi - (hi - lo) / 3; if (abs(f(m1)) < abs(f(m2))) hi = m2 else lo = m1 }
                val m = (lo + hi) / 2
                if (abs(f(m)) < 1e-10) add(m)
            }
            before = fa; a = b; fa = fb
        }
        if (fa == 0.0) add(a)
        return out.sorted()
    }

    /** Several letters: each one that appears plainly is put by itself. */
    private fun rearranged(l: Expr, r: Expr, vars: Set<String>): MathResult {
        val f = Expr.Bin('-', l, r)
        val out = ArrayList<Pair<String, String>>()
        for (v in vars.sorted()) {
            val k = runCatching { f.derivative(v) }.getOrNull() ?: continue
            if (v in k.vars()) continue
            val rest = substitute(f, v, Expr.Num(0.0)).simplified()
            out += v to MathText.of(Expr.Bin('/', Expr.Neg(rest), k).simplified())
        }
        if (out.isEmpty()) throw MathException("There are several letters here. Add another equation on a new line, or give some of them a number")
        return MathResult(MathResult.Kind.Equation, "${out[0].first} = ${out[0].second}", facts = out.drop(1).map { "${it.first} =" to it.second })
    }

    fun substitute(e: Expr, v: String, by: Expr): Expr = when (e) {
        is Expr.Num -> e; is Expr.Var -> if (e.name == v) by else e; is Expr.Neg -> Expr.Neg(substitute(e.a, v, by))
        is Expr.Bin -> Expr.Bin(e.op, substitute(e.a, v, by), substitute(e.b, v, by)); is Expr.Call -> Expr.Call(e.name, e.args.map { substitute(it, v, by) })
    }

    private fun system(eqs: List<Pair<Expr, Expr>>): MathResult {
        val fs = eqs.map { (l, r) -> Expr.Bin('-', l, r) }
        val vars = fs.flatMap { it.vars() }.distinct().sorted()
        if (vars.size > 6) throw MathException("At most six letters at a time")
        val zero = vars.associateWith { 0.0 }
        // Straight lines only: the slope by each letter must be a plain number.
        val m = fs.map { f ->
            DoubleArray(vars.size + 1) { k ->
                if (k == vars.size) -f.eval(zero)
                else f.derivative(vars[k]).also { if (it.vars().isNotEmpty()) throw MathException("Only straight-line equations can be solved together") }.eval()
            }
        }.toTypedArray()
        val steps = ArrayList<String>()
        var row = 0
        val pivots = ArrayList<Int>()
        for (col in vars.indices) {
            val best = (row until m.size).maxByOrNull { abs(m[it][col]) } ?: break
            if (abs(m[best][col]) < 1e-12) continue
            val t = m[row]; m[row] = m[best]; m[best] = t
            val d = m[row][col]
            for (k in m[row].indices) m[row][k] /= d
            for (r in m.indices) if (r != row && abs(m[r][col]) > 1e-12) { val q = m[r][col]; for (k in m[r].indices) m[r][k] -= q * m[row][k] }
            pivots += col; row++
            steps += "Remove ${vars[col]} from the other equations: " + m.filter { eq -> eq.any { abs(it) > 1e-9 } }.joinToString(", ") { eq -> lineText(eq, vars) }
            if (row == m.size) break
        }
        if (m.any { eq -> (0 until vars.size).all { abs(eq[it]) < 1e-9 } && abs(eq.last()) > 1e-9 }) return MathResult(MathResult.Kind.System, "No solution: the equations disagree", steps)
        if (pivots.size < vars.size) return MathResult(MathResult.Kind.System, "Many solutions: ${vars.size - pivots.size} letter${if (vars.size - pivots.size == 1) "" else "s"} can be anything", steps)
        return MathResult(MathResult.Kind.System, vars.indices.joinToString(", ") { k -> "${vars[k]} = ${MathText.exact(m[pivots.indexOf(k)].last())}" }, steps)
    }

    private fun lineText(eq: DoubleArray, vars: List<String>): String {
        val left = vars.indices.filter { abs(eq[it]) > 1e-9 }.map { eq[it] to vars[it] }
        return joined(left.map { (k, v) -> k to (if (abs(abs(k) - 1) < 1e-12) v else MathText.exact(abs(k)) + v) }).ifEmpty { "0" } + " = " + MathText.exact(eq.last())
    }

    private fun joined(terms: List<Pair<Double, String>>) = buildString {
        terms.forEachIndexed { n, (k, t) -> append(if (n == 0) (if (k < 0) "−" else "") else if (k < 0) " − " else " + "); append(t) }
    }

    // ---- Polynomials: coefficients by power, lowest first.

    fun polynomial(e: Expr, x: String): DoubleArray? = when (e) {
        is Expr.Num -> doubleArrayOf(e.v)
        is Expr.Var -> if (e.name == x) doubleArrayOf(0.0, 1.0) else null
        is Expr.Neg -> polynomial(e.a, x)?.let { p -> DoubleArray(p.size) { -p[it] } }
        is Expr.Call -> if (x in e.vars()) null else runCatching { doubleArrayOf(e.eval()) }.getOrNull()
        is Expr.Bin -> {
            val a = polynomial(e.a, x); val b = polynomial(e.b, x)
            if (a == null || b == null) null else when (e.op) {
                '+', '-' -> DoubleArray(maxOf(a.size, b.size)) { k -> a.getOrElse(k) { 0.0 } + (if (e.op == '+') 1 else -1) * b.getOrElse(k) { 0.0 } }
                '*' -> if (a.size + b.size > 14) null else times(a, b)
                '/' -> if (degreeOf(b) == 0 && b[0] != 0.0) DoubleArray(a.size) { a[it] / b[0] } else null
                else -> {
                    val n = if (degreeOf(b) == 0) b[0] else -1.0
                    if (degreeOf(a) == 0 && n == b[0]) doubleArrayOf(a[0].pow(n)).takeIf { it[0].isFinite() }
                    else if (n < 0 || n > 12 || n != floor(n) || degreeOf(a) * n > 12) null
                    else { var r = doubleArrayOf(1.0); repeat(n.toInt()) { r = times(r, a) }; r }
                }
            }
        }
    }

    private fun times(a: DoubleArray, b: DoubleArray) = DoubleArray(a.size + b.size - 1).also { for (i in a.indices) for (j in b.indices) it[i + j] += a[i] * b[j] }
    private fun degreeOf(p: DoubleArray): Int = p.indices.lastOrNull { abs(p[it]) > 1e-12 } ?: 0

    private fun term(k: Double, x: String, power: Int = 1): String {
        val body = when (power) { 0 -> ""; 1 -> x; 2 -> "$x²"; 3 -> "$x³"; else -> "$x^$power" }
        val a = abs(k)
        val num = if (power > 0 && abs(a - 1) < 1e-12) "" else MathText.exact(a).let { if ('/' in it && power > 0) "($it)" else it }
        return (if (k < 0) "−" else "") + num + body
    }

    fun polyText(p: DoubleArray, x: String): String = joined(p.indices.reversed().filter { abs(p[it]) > 1e-12 }.map { p[it] to term(abs(p[it]), x, it) }).ifEmpty { "0" }

    private fun polyExpr(p: DoubleArray, x: String): Expr = p.indices.reversed().filter { abs(p[it]) > 1e-12 }
        .map { k -> Expr.Bin('*', Expr.Num(p[k]), Expr.Bin('^', Expr.Var(x), Expr.Num(k.toDouble()))) as Expr }
        .reduceOrNull { a, b -> Expr.Bin('+', a, b) }?.simplified() ?: Expr.Num(0.0)

    private fun realRoots(p: DoubleArray): List<Double> {
        val n = degreeOf(p)
        if (n == 0) return emptyList()
        if (n == 1) return listOf(-p[0] / p[1])
        // Every root is within this of zero (Cauchy).
        val bound = 1 + (0 until n).maxOf { abs(p[it] / p[n]) }
        fun f(v: Double): Double { var r = 0.0; for (k in n downTo 0) r = r * v + p[k]; return r }
        return zeros(-bound, bound, 6000, ::f).map { r -> MathText.fraction(r, 60)?.let { (a, b) -> a.toDouble() / b } ?: r }
    }

    /** (x − 1)(x + 2) when every root is a tidy number and all of them are real, else null. */
    private fun factored(p: DoubleArray, x: String): String? {
        val n = degreeOf(p)
        if (n < 2) return null
        var rest = p.copyOf(n + 1)
        val parts = LinkedHashMap<Double, Int>()
        for (r in realRoots(p)) {
            if (abs(r - round(r)) > 1e-7 && MathText.fraction(r, 60) == null) return null
            while (degreeOf(rest) > 0) {
                // Divide by (x − r); what is left over must be nothing.
                val d = degreeOf(rest); val q = DoubleArray(d); var carry = 0.0
                for (k in d downTo 1) { carry = rest[k] + carry * r; q[k - 1] = carry }
                if (abs(rest[0] + carry * r) > 1e-6 * maxOf(1.0, rest.maxOf { abs(it) })) break
                rest = q; parts[r] = (parts[r] ?: 0) + 1
            }
        }
        if (parts.values.sum() != n) return null
        val lead = p[n]
        return (if (abs(lead - 1) < 1e-12) "" else if (abs(lead + 1) < 1e-12) "−" else MathText.exact(lead)) + parts.entries.joinToString("") { (r, c) ->
            (if (r == 0.0) x else "($x ${if (r < 0) "+" else "−"} ${MathText.exact(abs(r))})") + when (c) { 1 -> ""; 2 -> "²"; 3 -> "³"; else -> "^$c" }
        }
    }

    private fun factors(n: Long): List<Long> {
        val out = ArrayList<Long>(); var m = n; var k = 2L
        while (k * k <= m) { while (m % k == 0L) { out += k; m /= k }; k++ }
        if (m > 1) out += m
        return out
    }
}
