package app.anotelly.core.ink.recognition

import app.anotelly.core.model.Stroke

data class RecognitionLanguage(val tag: String, val label: String)

/** Whether a language can be recognised on this device right now. */
sealed interface ModelState {
    data object Ready : ModelState
    /** The model can be downloaded first. */
    data object Missing : ModelState
    data object Downloading : ModelState
    /** Cannot be had here; [reason] says what the user can do. */
    data class Unavailable(val reason: String) : ModelState
}

/** A failure with a message that can be shown to the user. */
class RecognitionException(message: String) : Exception(message)

/** One word or line of ink to read. All strokes are in page units. */
class RecognitionRequest(
    val strokes: List<Stroke>,
    /** Text before this ink on the same line. */
    val preContext: String = "",
    /** Size of the line the ink was written on. */
    val areaWidth: Float = 0f,
    val areaHeight: Float = 0f,
    /** The user's own words, for engines that take a word list. */
    val words: List<String> = emptyList(),
)

/** A platform handwriting engine. Calls may come from any coroutine; engines use their own threads. */
interface HandwritingRecognizer {
    val languages: List<RecognitionLanguage>

    /** Models are downloaded and removed by the user (Android). */
    val downloadable: Boolean

    suspend fun modelState(tag: String): ModelState

    /** Downloads the model for [tag]; throws [RecognitionException] when it cannot. */
    suspend fun download(tag: String) {}

    suspend fun delete(tag: String) {}

    /** The readings of the ink, best first; empty when nothing was read. */
    suspend fun recognize(tag: String, request: RecognitionRequest): List<String>
}

/** [preferred] (a BCP-47 tag) if the engine has it, else the same language, else English, else the first. */
fun defaultLanguage(languages: List<RecognitionLanguage>, preferred: String): String {
    val base = preferred.substringBefore('-').lowercase()
    return (
        languages.firstOrNull { it.tag.equals(preferred, ignoreCase = true) }
            ?: languages.firstOrNull { it.tag == "en-US" && base == "en" }
            ?: languages.firstOrNull { it.tag.substringBefore('-').equals(base, ignoreCase = true) }
            ?: languages.firstOrNull { it.tag == "en-US" }
            ?: languages.firstOrNull()
        )?.tag ?: "en-US"
}
