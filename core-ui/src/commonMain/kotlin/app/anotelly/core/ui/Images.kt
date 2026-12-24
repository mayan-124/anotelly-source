package app.anotelly.core.ui

import androidx.compose.ui.graphics.ImageBitmap

/** Decodes PNG or JPEG bytes, or returns null. Call off the UI thread. */
expect fun decodeImage(bytes: ByteArray): ImageBitmap?

/** An image the platform's picker returned, already sized for a page (PDFs: page 1 rendered). */
class PickedImage(val bytes: ByteArray, val mime: String, val width: Int, val height: Int)
