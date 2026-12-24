package app.anotelly.core.ui

import app.anotelly.core.storage.RecognitionSample

internal data class LabPrompt(val label: String, val negative: Boolean = false)

internal object LabPrompts {
    private val tune = deck(false)
    private val held = deck(true)
    fun forSet(heldOut: Boolean) = if (heldOut) held else tune

    fun resume(heldOut: Boolean, language: String, saved: Collection<RecognitionSample>, start: Int = 0): Int {
        val done = saved.filter { it.language == language && it.heldOut == heldOut }
            .mapTo(mutableSetOf()) { it.label.trim().lowercase() }
        val prompts = forSet(heldOut)
        for (offset in prompts.indices) {
            val position = (start + offset) % prompts.size
            if (prompts[position].label.lowercase() !in done) return position
        }
        return -1
    }

    private fun deck(test: Boolean) = buildList {
        fun prompts(a: String, b: String) {
            (if (test) b else a).split('|').forEach { add(LabPrompt(it)) }
        }
        prompts("water|school|today|bread|quick|letter|friend|home|window|light",
            "garden|people|money|story|place|under|world|family|number|night")
        prompts("Tea time|Open slowly|Ask me tomorrow.|Turn it over.|Where is it?|Try once more!",
            "Good luck|Wait here|Read it aloud.|Take the bus.|Who was there?|Mind the step!")
        prompts("27|4096|19.75|00721|14/12/2026|09:35 am|₹250.50|$12.95|50% off|2,015.60",
            "83|5120|68.25|00314|23/07/2027|06:48 pm|₹180.75|$39.20|25% extra|9,801.05")
        prompts("ABC XYZ|NASA|HTTP 404|cache|matrix|Kotlin|SQLite|binary search|GPU memory|alpha_beta",
            "DEF UVW|ISRO|USB 3.0|kernel|vector|Python|JavaScript|hash table|CPU usage|delta_value")
        prompts("Yes, please.|It's ready.|Ready yet?|First: check.|Red, blue & green.|Don't stop!",
            "No, thanks.|We're early.|All done?|Next: write.|East, west & north.|Can't wait!")
        val verbs = if (test) listOf("Check", "Find", "Mark", "Sort", "Review", "Save", "Compare", "List")
            else listOf("Read", "Copy", "Print", "File", "Share", "Keep", "Collect", "Count")
        val nouns = if (test) listOf("tickets", "invoices", "tables", "answers", "diagrams", "articles", "maps", "photos", "folders")
            else listOf("notes", "reports", "pages", "receipts", "letters", "cards", "sketches", "forms", "records")
        val adjectives = if (test) listOf("old", "missing", "first", "small", "blue", "final", "new", "extra", "marked")
            else listOf("last", "short", "green", "updated", "early", "large", "recent", "revised", "printed")
        for (i in nouns.indices) for (j in verbs.indices) {
            add(LabPrompt("${verbs[(i+j)%verbs.size]} the ${adjectives[(i+2*j)%nouns.size]} ${nouns[(2*i+j)%nouns.size]}."))
        }
        prompts("Please bring your notebook to class on Friday.|The morning train leaves just before sunrise.|We bought apples and oranges at the market.",
            "A small boat crossed the lake at noon.|Leave the spare key by the front door.|Our next meeting starts after lunch on Tuesday.")
        val drawings = if (test) "triangle|oval|spiral|cylinder|tree|boat|clock|bicycle|bar chart|three linked boxes|y = 2x|3 × 8 = 24|a squared plus b squared|a square root|a fraction"
            else "circle|square|zigzag|cube|star|house|flower|kite|pie chart|two linked circles|x + 5 = 7|9 ÷ 3 = 3|a right angle|an integral|a matrix"
        drawings.split('|').forEach { add(LabPrompt("Draw $it", true)) }
    }
}
