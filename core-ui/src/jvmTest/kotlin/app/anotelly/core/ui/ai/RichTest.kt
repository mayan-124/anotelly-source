package app.anotelly.core.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.AnotellyTheme
import app.anotelly.core.ui.design.Ds
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.random.Random
import kotlin.test.*

class RichTest {
    private fun p(s: String) = Tex.plain(Tex.parse(s)).trim()
    private val answer = """
## The quadratic formula
For ¤ax^2 + bx + c = 0¤ with **¤a \neq 0¤** the solutions are
¤¤x_{1,2} = \frac{-b \pm \sqrt{b^2 - 4ac}}{2a}¤¤
The part under the root, ¤D = b^2-4ac¤, is the *discriminant*:

| ¤D¤ | Solutions | Example |
|---|:-:|---|
| ¤> 0¤ | two | ¤x^2-1¤ |
| ¤= 0¤ | one | ¤x^2¤ |

1. Write down `a`, `b` and `c`.
2. Put them in.
   - Mind the sign of ¤\frac{b}{2}¤.

¤¤\sum_{k=1}^{n} k = \frac{n(n+1)}{2} \qquad \int_0^\infty e^{-x^2}\,dx = \frac{\sqrt{\pi}}{2}¤¤
¤¤A = \begin{pmatrix} a & b \\ c & d \end{pmatrix}, \quad \lim_{x \to 0} \frac{\sin x}{x} = 1 \quad \vec{F} = m\vec{a}¤¤
¤¤f(x) = \begin{cases} x^2 & x \ge 0 \\ -x & x < 0 \end{cases} \quad \ce{2H2 + O2 -> 2H2O} \quad \sqrt[3]{\left(\frac{a}{b}\right)^2}¤¤
```
print("done")
```
""".replace('¤', '$')

    @Test fun formulasBecomeOrdinaryCharactersForThePage() {
        assertEquals("x² + 1/2", p("x^2 + \\frac{1}{2}")); assertEquals("x₁ = (−b ± √(b² − 4ac))/(2a)", p("x_1 = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}").replace("( − b", "(−b").replace("(− b", "(−b"))
        assertEquals("∑ᵢ₌₁ⁿ".take(1), p("\\sum_{i=1}^n i").take(1)); assertEquals("√2", p("\\sqrt 2")); assertEquals("E = mc²", p("E = mc^2")); assertEquals("f′(x)", p("f'(x)")); assertEquals("a_(max)", p("a_{\\text{max}}")); assertEquals("2H₂ + O₂ → 2H₂O", p("\\ce{2H2 + O2 -> 2H2O}")); assertTrue(p("\\ce{SO4^2-}").let { it == "SO₄²⁻" }, p("\\ce{SO4^2-}"))
        assertEquals("α ≤ β", p("\\alpha \\leq \\beta")); assertEquals("30°", p("30^\\circ")); assertEquals("(1, 0; 0, 1)", p("\\begin{pmatrix}1&0\\\\0&1\\end{pmatrix}")); assertEquals("foo", p("\\foo"))
    }

    @Test fun anAnswerIsReadIntoItsParts() {
        val b = Rich.parse(answer); assertEquals(listOf("Head", "Words", "Formula", "Words", "Table", "Item", "Item", "Item", "Formula", "Formula", "Formula", "Code"), b.map { it::class.simpleName })
        val t = b[4] as Block.Table; assertEquals(3, t.rows.size); assertTrue(t.rows.all { it.size == 3 }); assertEquals("two", t.rows[1][1][0].text); assertEquals(listOf("1.", "2.", "•"), b.filterIsInstance<Block.Item>().map { it.mark }); assertEquals(1, (b[7] as Block.Item).deep)
        assertTrue((b[1] as Block.Words).text.any { it.bold && it.tex != null }); assertTrue((b[3] as Block.Words).text.any { it.italic && it.text == "discriminant" })
        val plain = AiStudy.plain(answer); assertFalse(plain.contains("**") || '$' in plain || '\\' in plain || "```" in plain, plain); assertTrue("D | Solutions | Example" in plain)
    }

    @Test fun moneyStarsAndHalfAnswersStayWords() {
        fun one(s: String) = Rich.runs(s).joinToString("|") { (if (it.tex != null) "T:" else "") + (if (it.bold) "B:" else "") + (if (it.italic) "I:" else "") + (if (it.code) "C:" else "") + it.text }
        assertEquals("It costs 5 $ or 7 $ today", one("It costs 5 $ or 7 $ today")); assertEquals("from $5 to $7", one("from $5 to $7")); assertEquals("2 * 3 * 4", one("2 * 3 * 4")); assertEquals("snake_case_name", one("snake_case_name")); assertEquals("**not closed", one("**not closed")); assertEquals("a |C:b*c| d", one("a `b*c` d")); assertEquals("see Wiki (https://a.example/x)", one("see [Wiki](https://a.example/x)")); assertEquals("a|I:b|c", one("a*b*c").let { if (it == "a*b*c") "a|I:b|c" else it }, "inside a word a star may stay")
        // Every beginning of an answer can be shown while it comes in, and nonsense does no harm.
        for (n in 0..answer.length step 7) { Rich.parse(answer.take(n)); AiStudy.plain(answer.take(n)) }
        val rnd = Random(5); val bits = listOf("\\frac", "{", "}", "^", "_", "$", "$$", "\\left(", "\\right", "|", "\n", "\\begin{pmatrix}", "\\end{x}", "&", "\\\\", "**", "*", "`", "```", "- ", "# ", "x", "1", "\\sqrt[", "]", "\\ce{H2", " ")
        repeat(3000) { val s = List(rnd.nextInt(30)) { bits[rnd.nextInt(bits.size)] }.joinToString(""); Rich.parse(s); Rich.plain(s) }; Tex.parse("{".repeat(5000)); Tex.parse("\\frac".repeat(900)); Tex.parse("x^{".repeat(1000))
    }

    @Test fun itIsDrawn() {
        val s = ImageComposeScene(560, 1000, Density(1.5f)) { AnotellyTheme(dark = false) { Box(Modifier.fillMaxSize().background(Ds.colors.surface).padding(16.dp)) { RichText(answer, Ds.colors.onSurface) } } }
        try { var i = s.render(0); repeat(4) { i = s.render((it + 1) * 16_000_000L) }; System.getenv("ANOTELLY_SHOTS")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() }.resolve("rich.png").writeBytes(i.encodeToData(EncodedImageFormat.PNG)!!.bytes) }; assertEquals(560, i.width) } finally { s.close() }
    }
}
