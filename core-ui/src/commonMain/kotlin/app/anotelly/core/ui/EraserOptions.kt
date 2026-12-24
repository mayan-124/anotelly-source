package app.anotelly.core.ui

import app.anotelly.core.ink.EraserFilter

fun eraserHelp(filter: EraserFilter, eraseTape: Boolean): String = when (filter) {
    EraserFilter.All -> "Removes pen, highlighter and converted text" + (if (eraseTape) ", and tape it touches." else ". Tape is left.")
    EraserFilter.PenOnly -> "Removes pen and brush ink and converted text. Highlighter and tape stay."
    EraserFilter.HighlighterOnly -> "Removes highlighter only. Pen ink and tape stay."
} + " The stylus eraser end and side button erase the same way."
