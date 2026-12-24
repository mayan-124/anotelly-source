package app.anotelly.core.ui.design

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/** One language's words. A sentence it does not have stays English. */
class WordTable(rows: List<Pair<String, String>>) {
    private val exact = HashMap<String, String>()
    private class Pattern(val start: String, val fixed: Int, val find: Regex, val say: String)
    private val patterns = ArrayList<Pattern>()
    private val known = LinkedHashMap<String, String>()

    init {
        for ((en, own) in rows) if ("{0}" !in en) exact[en] = own else {
            val parts = en.split(HOLE)
            patterns += Pattern(parts[0], parts.sumOf { it.length }, Regex(parts.joinToString("(.+?)", "^", "$") { Regex.escape(it) }), own)
        }
        // The one with the most fixed words decides: "{0} cards due" before "{0} due".
        patterns.sortByDescending { it.fixed }
    }

    fun say(text: String): String {
        exact[text]?.let { return it }
        if (text.length > 400 || patterns.isEmpty()) return text
        known[text]?.let { return it }
        var out = text
        for (p in patterns) {
            if (!text.startsWith(p.start)) continue
            val m = p.find.matchEntire(text) ?: continue
            // A number or name goes in as it is; a time such as "45 min" is said in the language too.
            out = HOLE.replace(p.say) { h -> m.groupValues[h.groupValues[1].toInt() + 1].let { v -> if (v.firstOrNull()?.isDigit() == true && v.any { it.isLetter() }) say(v) else v } }
            break
        }
        if (known.size > 600) known.clear()
        known[text] = out
        return out
    }
    private companion object { val HOLE = Regex("\\{(\\d)\\}") }
}

/** The language on screen (docs/features/languages.md). English lives in the code; [Text] looks each sentence up here. */
object Words {
    /** Tag and own name, in the order of the columns in lang/words.txt. */
    val languages = listOf("en" to "English", "hi" to "हिन्दी", "es" to "Español", "fr" to "Français", "de" to "Deutsch")
    var tag by mutableStateOf("en")
        private set
    private var table by mutableStateOf<WordTable?>(null)

    fun use(tag: String, read: () -> String) {
        val at = languages.indexOfFirst { it.first == tag }
        table = if (at <= 0) null else WordTable(parse(read(), at))
        this.tag = if (at <= 0) "en" else tag
    }
    fun parse(file: String, column: Int): List<Pair<String, String>> = file.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.trimEnd('\r').split('|') }.filter { it.size == languages.size }.map { it[0] to it[column] }.toList()
    /** Android: the long and technical names are said in everyday English ([PLAIN_WORDS]). */
    var plain by mutableStateOf(false)
    fun say(text: String): String = table?.say(text) ?: if (plain) PLAIN_WORDS[text] ?: text else text
}

/** The app's own words, in the chosen language. */
@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontStyle: FontStyle? = null, fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified, textDecoration: TextDecoration? = null, textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, minLines: Int = 1, onTextLayout: ((TextLayoutResult) -> Unit)? = null, style: TextStyle = LocalTextStyle.current,
) = Verbatim(Words.say(text), modifier, style, color, maxLines, overflow, textAlign, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, lineHeight, softWrap, minLines, onTextLayout)

@Composable
fun Text(
    text: AnnotatedString, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true, maxLines: Int = Int.MAX_VALUE, onTextLayout: (TextLayoutResult) -> Unit = {}, style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(text, modifier, color, fontSize = fontSize, textAlign = textAlign, overflow = overflow, softWrap = softWrap, maxLines = maxLines, onTextLayout = onTextLayout, style = style)

/** Words the user wrote (titles, names, tags): never looked up in the app's own translations. */
@Composable
fun Verbatim(
    text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, textAlign: TextAlign? = null,
    fontSize: TextUnit = TextUnit.Unspecified, fontStyle: FontStyle? = null, fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified, textDecoration: TextDecoration? = null,
    lineHeight: TextUnit = TextUnit.Unspecified, softWrap: Boolean = true, minLines: Int = 1, onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) = androidx.compose.material3.Text(text, modifier, color, fontSize = fontSize, fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style)
