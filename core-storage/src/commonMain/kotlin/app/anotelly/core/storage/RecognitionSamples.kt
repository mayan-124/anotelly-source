package app.anotelly.core.storage

import app.anotelly.core.model.Stroke

data class RecognitionSample(
    val session: String,
    val heldOut: Boolean,
    val language: String,
    val label: String,
    val negative: Boolean,
    val strokes: List<Stroke>,
)

interface RecognitionSamples {
    val platform: String
    fun load(): Map<String, RecognitionSample>
    /** Stable identity and validated personal samples from the same local read. */
    fun cohort(language: String): Pair<String, List<RecognitionSample>>
    fun save(sample: RecognitionSample)
    fun delete(id: String)
}
