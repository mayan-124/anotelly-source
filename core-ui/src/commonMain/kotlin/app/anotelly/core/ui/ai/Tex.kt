package app.anotelly.core.ui.ai

/** A formula as it is set: what a student writes, not all of LaTeX (docs/features/ai-study.md). */
sealed interface Tex {
    data class Row(val items: List<Tex>) : Tex
    /** [slant]: a variable. [gap]: room around it, as around = or +. [big]: a sum or integral sign. */
    data class Sym(val text: String, val slant: Boolean = false, val gap: Boolean = false, val big: Boolean = false) : Tex
    data class Frac(val top: Tex, val bottom: Tex, val line: Boolean = true) : Tex
    data class Root(val body: Tex, val index: Tex?) : Tex
    data class Script(val base: Tex, val up: Tex?, val down: Tex?) : Tex
    data class Fence(val left: String, val body: Tex, val right: String) : Tex
    data class Grid(val rows: List<List<Tex>>) : Tex
    /** [mark]: "bar", "vec", "hat", "dot", "ddot", "tilde". */
    data class Mark(val mark: String, val body: Tex) : Tex
    data class Space(val em: Float) : Tex

    companion object {
        private const val DEEP = 24
        private const val LONG = 4000
        private val greek = mapOf(
            "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ε", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
            "pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ", "upsilon" to "υ", "phi" to "φ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω", "hbar" to "ħ", "ell" to "ℓ",
        )
        private val capital = mapOf("Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω", "infty" to "∞", "partial" to "∂", "nabla" to "∇", "degree" to "°", "circ" to "°", "prime" to "′", "emptyset" to "∅", "varnothing" to "∅",
            "ldots" to "…", "dots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱", "angle" to "∠", "triangle" to "△", "forall" to "∀", "exists" to "∃", "neg" to "¬", "Re" to "Re", "Im" to "Im", "aleph" to "ℵ", "bullet" to "•", "mid" to "|", "vert" to "|", "|" to "‖", "%" to "%", "$" to "$", "#" to "#", "&" to "&", "_" to "_", "{" to "{", "}" to "}")
        private val gaps = mapOf("times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥", "neq" to "≠", "ne" to "≠", "approx" to "≈", "equiv" to "≡", "sim" to "∼", "simeq" to "≃", "cong" to "≅", "propto" to "∝", "to" to "→", "rightarrow" to "→", "longrightarrow" to "⟶", "leftarrow" to "←",
            "leftrightarrow" to "↔", "rightleftharpoons" to "⇌", "Rightarrow" to "⇒", "implies" to "⇒", "Leftrightarrow" to "⇔", "iff" to "⇔", "in" to "∈", "notin" to "∉", "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃", "cup" to "∪", "cap" to "∩", "setminus" to "∖", "land" to "∧", "wedge" to "∧", "lor" to "∨", "vee" to "∨", "ll" to "≪", "gg" to "≫", "perp" to "⊥", "parallel" to "∥", "oplus" to "⊕", "otimes" to "⊗", "mapsto" to "↦", "ast" to "∗", "uparrow" to "↑", "downarrow" to "↓")
        private val bigs = mapOf("sum" to "∑", "prod" to "∏", "int" to "∫", "iint" to "∬", "oint" to "∮", "bigcup" to "⋃", "bigcap" to "⋂")
        private val words = setOf("sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "log", "ln", "lg", "exp", "lim", "max", "min", "sup", "inf", "det", "dim", "ker", "gcd", "deg", "arg", "mod")
        private val marks = mapOf("bar" to "bar", "overline" to "bar", "vec" to "vec", "overrightarrow" to "vec", "hat" to "hat", "widehat" to "hat", "dot" to "dot", "ddot" to "ddot", "tilde" to "tilde")
        private val spaces = mapOf("," to .17f, ":" to .22f, ";" to .28f, " " to .3f, "quad" to 1f, "qquad" to 2f, "!" to 0f)
        private val fences = mapOf("langle" to "⟨", "rangle" to "⟩", "lfloor" to "⌊", "rfloor" to "⌋", "lceil" to "⌈", "rceil" to "⌉", "{" to "{", "}" to "}", "|" to "‖", "vert" to "|", "lvert" to "|", "rvert" to "|")

        /** Never fails: what is not understood stays as its words. */
        fun parse(s: String): Tex = runCatching { Reader(s.take(LONG)).row(0) { false } }.getOrElse { Sym(s.take(LONG)) }

        private class Reader(val s: String) {
            var i = 0
            fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
            fun name(): String { i++; if (i >= s.length) return ""; val a = i; if (!s[i].isLetter()) { i++; return s.substring(a, i) }; while (i < s.length && s[i].isLetter()) i++; return s.substring(a, i) }
            fun peekName(): String? { if (i >= s.length || s[i] != '\\') return null; val k = i; val n = name(); i = k; return n }

            fun row(deep: Int, stop: () -> Boolean): Tex {
                val out = ArrayList<Tex>()
                while (true) {
                    skip(); if (i >= s.length || stop()) break
                    val c = s[i]
                    if (c == '}') { if (deep == 0) { i++; continue } else break }
                    if (c == '^' || c == '_') {
                        i++; val x = one(deep + 1); val b = out.removeLastOrNull() ?: Row(emptyList())
                        out += if (b is Script && (if (c == '^') b.up == null else b.down == null)) (if (c == '^') b.copy(up = x) else b.copy(down = x)) else if (c == '^') Script(b, x, null) else Script(b, null, x)
                    } else if (c == '\'') { i++; val b = out.removeLastOrNull() ?: Row(emptyList()); val p = Sym("′"); out += if (b is Script) b.copy(up = b.up?.let { Row(listOf(it, p)) } ?: p) else Script(b, p, null) } else out += one(deep + 1)
                }
                return out.singleOrNull() ?: Row(out)
            }

            /** One thing: a group, a command or a sign. */
            fun one(deep: Int): Tex {
                skip(); if (i >= s.length) return Row(emptyList()); if (deep > DEEP) error("too deep")
                return when (val c = s[i]) {
                    '{' -> { i++; row(deep) { s[i] == '}' }.also { if (i < s.length) i++ } }
                    '\\' -> command(name(), deep)
                    '&', '~' -> { i++; Space(.3f) }
                    in "+=<>" -> { i++; Sym(c.toString(), gap = true) }
                    '-' -> { i++; Sym("−", gap = true) }
                    '*' -> { i++; Sym("·", gap = true) }
                    ',', ';' -> { i++; Row(listOf(Sym(c.toString()), Space(.17f))) }
                    else -> if (c.isDigit()) { val a = i; while (i < s.length && (s[i].isDigit() || s[i] == '.' && s.getOrNull(i + 1)?.isDigit() == true)) i++; Sym(s.substring(a, i)) } else { i++; Sym(c.toString(), slant = c.isLetter()) }
                }
            }

            private fun raw(): String { skip(); if (s.getOrNull(i) != '{') return ""; var n = 0; val a = i + 1; while (i < s.length) { if (s[i] == '{') n++ else if (s[i] == '}' && --n == 0) { i++; return s.substring(a, i - 1) }; i++ }; return s.substring(a) }
            private fun fence(): String { skip(); if (i >= s.length) return ""; if (s[i] == '\\') { val n = name(); return fences[n] ?: n }; return s[i++].toString().let { if (it == ".") "" else it } }

            private fun command(n: String, deep: Int): Tex = when {
                n in greek -> Sym(greek.getValue(n), slant = true); n in capital -> Sym(capital.getValue(n)); n in gaps -> Sym(gaps.getValue(n), gap = true); n in bigs -> Sym(bigs.getValue(n), big = true)
                n in words -> Row(listOf(Sym(n), Space(.12f))).let { if (peek() == '_' || peek() == '^') Sym(n) else it }
                n in spaces -> Space(spaces.getValue(n)); n in marks -> Mark(marks.getValue(n), one(deep + 1))
                n == "frac" || n == "dfrac" || n == "tfrac" || n == "cfrac" -> { val a = one(deep + 1); Frac(a, one(deep + 1)) }
                n == "binom" -> { val a = one(deep + 1); Fence("(", Frac(a, one(deep + 1), line = false), ")") }
                n == "sqrt" -> { skip(); val k = if (s.getOrNull(i) == '[') { i++; row(deep) { s[i] == ']' }.also { if (i < s.length) i++ } } else null; Root(one(deep + 1), k) }
                n == "left" -> { val l = fence(); val b = row(deep + 1) { peekName() == "right" }; val r = if (i < s.length && s[i] == '\\') { name(); fence() } else ""; Fence(l, b, r) }
                n == "right" -> { fence(); Row(emptyList()) }
                n in setOf("text", "mathrm", "textbf", "mathbf", "textit", "operatorname", "mathit", "boldsymbol", "mathsf", "rm") -> if (peek() == '{') { val t = raw(); if (n == "mathbf" || n == "boldsymbol" || n == "mathit" || '\\' in t) Reader(t).row(deep + 1) { false } else Sym(t) } else Row(emptyList())
                n == "mathbb" -> Sym(raw().map { when (it) { 'R' -> 'ℝ'; 'N' -> 'ℕ'; 'Z' -> 'ℤ'; 'Q' -> 'ℚ'; 'C' -> 'ℂ'; 'P' -> 'ℙ'; else -> it } }.joinToString(""))
                n == "ce" -> chemistry(raw())
                n == "begin" -> grid(raw(), deep)
                n == "end" -> { raw(); Row(emptyList()) }
                n in setOf("limits", "nolimits", "displaystyle", "textstyle", "big", "Big", "bigg", "Bigg", "bigl", "bigr", "Bigl", "Bigr", "tag", "label", "nonumber", "") -> Row(emptyList())
                n == "\\" -> Space(.6f)
                else -> Sym(n)
            }
            private fun peek(): Char? { var k = i; while (k < s.length && s[k].isWhitespace()) k++; return s.getOrNull(k) }

            private fun grid(kind: String, deep: Int): Tex {
                if (kind == "array") raw()
                val rows = ArrayList<List<Tex>>(); var line = ArrayList<Tex>()
                while (i < s.length) {
                    line += row(deep + 1) { s[i] == '&' || peekName().let { it == "\\" || it == "end" } }
                    if (i >= s.length) break
                    if (s[i] == '&') { i++; continue }
                    if (s[i] == '}') { i++; continue }
                    val n = name(); rows += line; line = ArrayList(); if (n == "end") { raw(); break }
                }
                if (line.isNotEmpty()) rows += line
                val g = Grid(rows.filterNot { r -> r.all { it == Row(emptyList()) } })
                return when (kind.removeSuffix("*")) { "pmatrix" -> Fence("(", g, ")"); "bmatrix" -> Fence("[", g, "]"); "vmatrix" -> Fence("|", g, "|"); "cases" -> Fence("{", g, ""); else -> g }
            }

            /** \\ce{2H2 + O2 -> 2H2O}: numbers after a letter go down, charges up. */
            private fun chemistry(t: String): Tex {
                val out = ArrayList<Tex>(); var k = 0
                while (k < t.length) {
                    val c = t[k]
                    when {
                        t.startsWith("<=>", k) -> { out += Sym("⇌", gap = true); k += 3 }; t.startsWith("->", k) -> { out += Sym("→", gap = true); k += 2 }
                        c.isDigit() && k > 0 && (t[k - 1].isLetter() || t[k - 1] == ')') -> { val a = k; while (k < t.length && t[k].isDigit()) k++; val b = out.removeLast(); out += Script(b, null, Sym(t.substring(a, k))) }
                        c == '^' -> { k++; val a = if (t.getOrNull(k) == '{') { val e = t.indexOf('}', k).let { if (it < 0) t.length else it }; t.substring(k + 1, e).also { k = e + 1 } } else { val b = k; while (k < t.length && (t[k].isDigit() || t[k] in "+-")) k++; t.substring(b, k) }; val b = out.removeLastOrNull() ?: Row(emptyList()); val up = Sym(a.replace('-', '−')); out += if (b is Script) b.copy(up = up) else Script(b, up, null) }
                        c == '+' && (k + 1 == t.length || t[k + 1] in " )") && k > 0 && t[k - 1] != ' ' -> { k++; val b = out.removeLastOrNull() ?: Row(emptyList()); out += if (b is Script) b.copy(up = Sym("+")) else Script(b, Sym("+"), null) }
                        c == '+' -> { out += Sym("+", gap = true); k++ }
                        c.isUpperCase() -> { val a = k++; while (k < t.length && t[k].isLowerCase()) k++; out += Sym(t.substring(a, k)) }
                        c == ' ' -> k++
                        else -> { out += Sym(c.toString()); k++ }
                    }
                }
                return Row(out)
            }
        }

        private const val UP = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻ⁿⁱ"; private const val UPS = "0123456789+−ni"; private const val DOWN = "₀₁₂₃₄₅₆₇₈₉₊₋ₙᵢ"
        private fun shift(t: String, to: String): String? = t.map { c -> UPS.indexOf(if (c == '-') '−' else c).let { if (it < 0) return null else to[it] } }.joinToString("")
        /** Above or below the stroke: in brackets when it is more than one thing. */
        private fun side(x: Tex): String {
            val t = plain(x).trim(); val base = t.filter { it !in UP && it !in DOWN }; val single = base.length <= 1 || base.all { it.isDigit() || it == '.' }
            return if (single) t else "($t)"
        }
        /** The formula in ordinary characters, for a text box: x² + 1/2, √(a+b). */
        fun plain(t: Tex): String = when (t) {
            is Row -> t.items.joinToString("") { plain(it) }.replace(Regex(" {2,}"), " "); is Sym -> if (t.gap) " ${t.text} " else t.text; is Space -> if (t.em >= .3f) " " else ""
            is Frac -> side(t.top) + "/" + side(t.bottom)
            is Root -> {
                val b = plain(t.body).trim(); val n = t.index?.let { shift(plain(it).trim(), UP) }.orEmpty()
                n + "√" + (if (b.length == 1 || b.all { it.isDigit() }) b else "($b)")
            }
            is Script -> {
                val low = t.down?.let { val x = plain(it).trim().replace(" ", ""); shift(x, DOWN) ?: (if (x.length == 1) "_" + x else "_($x)") }.orEmpty()
                val high = t.up?.let { val x = plain(it).trim().replace(" ", ""); if (x.all { c -> c == '′' || c == '°' }) x else shift(x, UP) ?: (if (x.length == 1) "^" + x else "^($x)") }.orEmpty()
                plain(t.base).trimEnd() + low + high
            }
            is Fence -> t.left + plain(t.body).trim() + t.right; is Grid -> t.rows.joinToString("; ") { r -> r.joinToString(", ") { plain(it).trim() } }
            is Mark -> plain(t.body) + when (t.mark) { "vec" -> "\u20D7"; "bar" -> "\u0305"; "hat" -> "\u0302"; "dot" -> "\u0307"; "ddot" -> "\u0308"; else -> "\u0303" }
        }
    }
}
