package app.anotelly.windows.export

/** Greedy word wrap for text boxes in exports: [width] in the units [measure] returns. */
object TextWrap {
    fun lines(text: String, width: Float, measure: (String) -> Float): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            var line = ""
            for (word in para.split(' ')) {
                val candidate = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && measure(candidate) > width) {
                    out += line
                    line = word
                } else {
                    line = candidate
                }
            }
            out += line
        }
        return out
    }
}
