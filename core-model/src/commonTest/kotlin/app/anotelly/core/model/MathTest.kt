package app.anotelly.core.model

import app.anotelly.core.model.math.*
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.*

class MathTest {
    private fun v(t: String, deg: Boolean = false) = MathParser(t).parse().eval(degrees = deg)
    private fun near(a: Double, b: Double) = assertTrue(abs(a - b) < 1e-9 * maxOf(1.0, abs(b)), "$a is not $b")

    @Test fun readsSumsAsPeopleWriteThem() {
        for ((t, want) in listOf("2+3×4" to 14.0, "(2+3)*4" to 20.0, "2^3^2" to 512.0, "-2^2" to -4.0, "2^-1" to 0.5, "10÷4" to 2.5, "7−9" to -2.0, "3½" to 3.5, "½+¼" to 0.75,
            "√16" to 4.0, "√(9+16)" to 5.0, "5!" to 120.0, "20%×50" to 10.0, "|3−10|" to 7.0, "1,250+1" to 1251.0, "max(1,2,3)" to 3.0, "3²+4²" to 25.0, "10⁻²" to 0.01,
            "1.5e3" to 1500.0, "2(3)(4)" to 24.0, "log(1000)" to 3.0, "log2(8)" to 3.0, "ln(e)" to 1.0, "2pi/pi" to 2.0, "(-8)^(1/3)" to -2.0, "round(2.345, 2)" to 2.35)) near(v(t), want)
        near(v("sin(30)", deg = true), 0.5); near(v("cos 60", deg = true), 0.5)
        assertEquals("0.3", MathText.number(v("0.1+0.2")))
        assertTrue(v("1/0").isNaN())
    }

    @Test fun lettersSideBySideAreAProduct() {
        near(MathParser("2ab").parse().eval(mapOf("a" to 3.0, "b" to 5.0)), 30.0)
        near(MathParser("xsin(x)").parse().eval(mapOf("x" to 2.0)), 2 * sin(2.0))
    }

    @Test fun saysWhatIsWrongInsteadOfGuessing() {
        for (t in listOf("2+", "(3+4", "3+4)", "2..5", "foo(3)+", "", "2 = 3 = 4")) assertEquals(MathResult.Kind.Problem, MathSolver.solve(t).kind, t)
    }

    @Test fun solvesEquationsWithSteps() {
        val line = MathSolver.solve("2x + 3 = 11")
        assertEquals("x = 4", line.answer); assertTrue(line.steps.any { "Check: 11 = 11" in it }, "${line.steps}")
        assertEquals("x = 7/3", MathSolver.solve("3x = 7").answer)
        assertEquals("x = 2 or x = 3", MathSolver.solve("x² − 5x + 6 = 0").answer)
        assertTrue(MathSolver.solve("x^2=2").facts.any { it.first == "Exactly" && "2√2" in it.second }, "${MathSolver.solve("x^2=2").facts}")
        assertEquals("No real solution", MathSolver.solve("x²+1=0").answer)
        assertEquals("x = −1 or x = 0 or x = 1", MathSolver.solve("x^3 = x").answer)
        assertEquals("No solution", MathSolver.solve("x + 1 = x + 2").answer); assertEquals("True for every x", MathSolver.solve("2(x+1) = 2x+2").answer)
        assertEquals("True", MathSolver.solve("2+2=4").answer); assertEquals("Not true", MathSolver.solve("2+2=5").answer)
        assertTrue(MathSolver.solve("cos(x) = x").answer.startsWith("x ≈ 0.739085"))
        assertEquals("n = 5", MathSolver.solve("n/5 = 1").answer)
    }

    @Test fun solvesSystemsAndRearranges() {
        assertEquals("x = 3, y = 1", MathSolver.solve("x + y = 4\nx − y = 2").answer)
        assertEquals("a = 1, b = 2, c = 3", MathSolver.solve("a+b+c=6; 2a+b−c=1; a−b+2c=5").answer)
        assertTrue(MathSolver.solve("x+y=1\nx+y=2").answer.startsWith("No solution")); assertTrue(MathSolver.solve("x+y=1\n2x+2y=2").answer.startsWith("Many"))
        assertTrue(MathSolver.solve("F = ma").facts.any { it.first == "m =" }, "${MathSolver.solve("F = ma")}")
    }

    @Test fun expandsFactorsAndFindsTheSlope() {
        val r = MathSolver.solve("(x−1)(x+2)")
        assertEquals("x² + x − 2", r.answer); assertTrue("Factored" to "(x + 2)(x − 1)" in r.facts, "${r.facts}"); assertTrue("Slope" to "2x + 1" in r.facts, "${r.facts}")
        for (f in listOf("x^3*sin(x)", "exp(2x)/x", "ln(x^2+1)", "sqrt(x)", "tan(x)", "2^x", "atan(3x)")) {
            val e = MathParser(f).parse(); val d = e.derivative("x")
            for (x in listOf(0.4, 1.3, 2.2)) { val h = 1e-6; val slope = (e.eval(mapOf("x" to x + h)) - e.eval(mapOf("x" to x - h))) / (2 * h); assertTrue(abs(d.eval(mapOf("x" to x)) - slope) < 1e-4 * maxOf(1.0, abs(slope)), "$f at $x: ${MathText.of(d)}") }
        }
    }

    @Test fun whatIsWrittenCanBeReadBack() {
        for (t in listOf("2x+3", "(x+1)^2/(x-1)", "3*2^x", "-(x+2)", "sin(x)*cos(x)", "x!/2", "(x^2)^3", "2/(3*x)", "a-(b-c)")) {
            val e = MathParser(t).parse().simplified(); val back = MathParser(MathText.of(e)).parse()
            val at = mapOf("x" to 3.0, "a" to 7.0, "b" to 2.0, "c" to 5.0)
            near(back.eval(at), e.eval(at))
        }
    }

    @Test fun tablesWorkOutFormulasAndSaySoWhenTheyCannot() {
        var t = TableData.empty(4, 3).with(0, 0, "Item").with(0, 1, "Cost").with(1, 0, "Pens").with(1, 1, "4.50").with(2, 0, "Paper").with(2, 1, "1,200").with(3, 1, "=SUM(B1:B3)").with(3, 2, "=B2*2")
        assertEquals("1204.5", t.values()[3][1]); assertEquals("9", t.values()[3][2])
        t = t.addRow(1)
        assertEquals("=SUM(B1:B4)", t.cell(4, 1)); assertEquals("1204.5", t.values()[4][1])
        assertTrue(t.with(1, 2, "=C2").values()[1][2].startsWith("! Goes in a circle")); assertTrue(t.with(1, 2, "=A3").values()[1][2].startsWith("! A3 is not a number"))
        assertTrue(t.removeRow(2).values()[3][2].startsWith("! A cell it used was deleted"))
        assertEquals(t.copy(aligns = List(3) { null }), t.addCol(1).removeCol(1))
        assertEquals(t, TableData.decode(t.encode())); assertNull(TableData.decode("{}")); assertNull(TableData.decode("not json"))
    }

    @Test fun tablesSortAndTravelAsText() {
        val t = TableData.parse("Name,Mark\nZoe,9\nAdam,10\n\"Lee, B\",\nBen,2.5")!!
        assertEquals(5, t.rows); assertEquals("Lee, B", t.cell(3, 0))
        assertEquals(listOf("Name", "Ben", "Zoe", "Adam", "Lee, B"), t.sorted(1, false).cells.map { it[0] })
        assertEquals(listOf("Name", "Adam", "Zoe", "Ben", "Lee, B"), t.sorted(1, true).cells.map { it[0] })
        assertEquals(t.cells, TableData.parse(t.toText(','))!!.cells); assertEquals(t.cells, TableData.parse(t.toText())!!.cells)
    }

    @Test fun graphsFindWhatMatters() {
        val g = GraphData(listOf(GraphFn("x²−4", GraphData.COLOURS[0]), GraphFn("y = x − 2", GraphData.COLOURS[1])))
        val marks = g.findMarks()
        fun has(k: GraphData.MarkKind, x: Double, y: Double) = assertTrue(marks.any { it.kind == k && abs(it.x - x) < 1e-4 && abs(it.y - y) < 1e-4 }, "$k at $x, $y in $marks")
        has(GraphData.MarkKind.Zero, -2.0, 0.0); has(GraphData.MarkKind.Dip, 0.0, -4.0); has(GraphData.MarkKind.Crossing, -1.0, -3.0)
        assertTrue(GraphData(listOf(GraphFn("1/x", 0))).curve(GraphFn("1/x", 0)).size >= 2, "not joined across the pole")
        assertEquals(listOf("a"), GraphData(listOf(GraphFn("a*x+1", 0))).freeLetters())
        assertEquals(g, GraphData.decode(g.encode()))
    }

    @Test fun everyMarkStaysInsideItsBox() {
        val m = Measure { t, s, b -> t.length * s * if (b) 0.58f else 0.52f }
        val table = TableData.empty(3, 3).with(0, 0, "A rather long heading here").with(1, 1, "42")
        val (fit, w, h) = DrawnElement.fitted(table, 12f, 300f, m)
        val els = listOf(
            PageElement("t", ElementKind.Table.id, 40f, 60f, w, h, color = 0xFF2F3E9E.toInt(), text = fit.encode(), fontSize = 12f),
            PageElement("g", ElementKind.Graph.id, 40f, 60f, 300f, 220f, text = GraphData(listOf(GraphFn("tan(x)", 0xFF0000), GraphFn("x^3", 0xFF))).encode()),
        )
        for (e in els) {
            val marks = DrawnElement.marks(e, m)
            assertTrue(marks.size > 8, "${marks.size}")
            for (k in marks) when (k) {
                is Mark.Line -> for (i in k.points.indices step 2) assertTrue(k.points[i] in e.x - 0.1f..e.x + e.w + 0.1f && k.points[i + 1] in e.y - 0.1f..e.y + e.h + 0.1f, "${e.id} line")
                is Mark.Words -> assertTrue(k.x >= e.x && k.y >= e.y - 0.1f && k.y + k.size <= e.y + e.h + 2f, "${e.id} ${k.text} at ${k.x},${k.y}")
                else -> Unit
            }
        }
        assertTrue(DrawnElement.marks(els[0].copy(text = "broken"), m).isEmpty())
    }
}
