package app.anotelly.core.ui

import app.anotelly.core.ui.design.WordTable
import app.anotelly.core.ui.design.Words
import java.io.File
import kotlin.test.*

class WordsTest {
    private val file = resourceBytes("lang/words.txt").decodeToString()
    private val holes = Regex("\\{\\d\\}")

    @Test fun everyRowIsWholeAndKeepsItsNumbersAndNames() {
        val rows = file.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trimEnd('\r').split('|') }
        for (r in rows) { assertEquals(Words.languages.size, r.size, r.toString()); assertTrue(r.all { it.isNotBlank() && it == it.trim() }, r.toString()); for (t in r) assertEquals(holes.findAll(r[0]).map { it.value }.toSet(), holes.findAll(t).map { it.value }.toSet(), t) }
        assertEquals(rows.size, rows.map { it[0] }.distinct().size, "no sentence twice")
        assertTrue(rows.all { r -> r[1].any { it in 'ऀ'..'ॿ' } || r[0] in setOf("OK", "Sans", "Serif", "Hex") }, "the Hindi column is Hindi")
    }
    @Test fun numbersAndNamesArePutIn() {
        val de = WordTable(Words.parse(file, 4)); val hi = WordTable(Words.parse(file, 1))
        assertEquals("12 Karten fällig", de.say("12 cards due")); assertEquals("1 Karte fällig", de.say("1 card due")); assertEquals("Seite 3 von 40", de.say("Page 3 of 40"))
        assertEquals("\"Cost {0} \$1\" liegt im Papierkorb.", de.say("\"Cost {0} \$1\" moved to Trash."))
        assertEquals("Heutiger Plan: 1 Std. 5 Min.", de.say("Today's plan: 1 h 5 min")); assertEquals("आज की योजना: 45 मि.", hi.say("Today's plan: 45 min"))
        assertEquals("Something nobody translated", de.say("Something nobody translated")); assertEquals("", de.say(""))
    }
    @Test fun theTableMatchesTheAppsOwnSentences() {
        // Sentences that were reworded in the code would silently fall back to English.
        val src = listOf("src", "../app-windows/src/main", "../app-android/src/main", "../core-storage/src").flatMap { File(it).walk().filter { f -> f.extension == "kt" && "Test" !in f.path } }.joinToString("\n") { it.readText() }.replace(Regex("\"\\s*\\+\\s*\""), "").replace(Regex("\\$\\{[^{}\"]*(\\{[^{}]*\\}[^{}\"]*)*\\}|\\$[a-zA-Z]+"), "{}").replace("\\\"", "\"")
        val gone = Words.parse(file, 1).map { it.first }.filter { it.replace(holes, "{}").let { s -> s !in src && s.replace("’", "'") !in src } }
        // These the app puts together from parts (one or many, Windows or Android), which this search cannot see.
        val built = listOf("in {0} days", "Flashcards added on", "The key is locked by", "With an API key", "{0} tagged", "{0} of {1}+", "{0} word", "The backup works", "Page {0} (this", "{0} ({1} page", "Today: {0} focus", "{0} · {1} reviews", "Backed up {0} notebook", "Exported {0} page image", "Replace {0} notebook", "{0} of them", "Pressure curve {0}", "Smoothing {0}", "Width {0} pt", "{0} with damaged pages", "{0}, {1} and {2} strokes", "Highlighter colour and width", "Pen colour and width", "Page {0} · {1} · lifted", "You reviewed {0} card")
        val lost = gone.filter { g -> built.none(g::startsWith) }; assertTrue(lost.isEmpty(), "no longer in the app: $lost")
    }
    @Test fun choosingALanguageAndGoingBack() {
        try { Words.use("fr") { file }; assertEquals("Paramètres", Words.say("Settings")); Words.use("xx") { file }; assertEquals("Settings", Words.say("Settings")); assertEquals("en", Words.tag) } finally { Words.use("en") { file } }
    }
}
