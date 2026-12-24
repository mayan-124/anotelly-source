package app.anotelly.core.model

import kotlinx.serialization.Serializable

/** Normalised coordinates in the upright source. Corners run clockwise from top left. */
@Serializable
data class PictureEdit(
    val corners: List<Float> = listOf(0f,0f, 1f,0f, 1f,1f, 0f,1f),
    val outline: List<Float> = emptyList(),
    val turns: Int = 0,
    val degrees: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val opacity: Float = 1f,
    val grayscale: Boolean = false,
)
