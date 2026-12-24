package app.anotelly.core.storage

import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke

data class CachedWord(val text: String, val alternatives: List<String>, val bounds: Rect)

/** Called serially on the search worker. Never part of a notebook or backup. */
interface SearchCache {
    fun revision(strokes: List<Stroke>, options: List<String>): String
    fun read(book: String, page: String, revision: String): List<CachedWord>?
    fun write(book: String, page: String, revision: String, words: List<CachedWord>)
    fun clear()
}
