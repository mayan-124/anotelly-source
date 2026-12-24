package app.anotelly.android.recognition

import android.content.Context
import android.graphics.BitmapFactory
import app.anotelly.core.model.Rect
import app.anotelly.core.storage.CachedWord
import app.anotelly.core.ui.PictureReader
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** ML Kit's text reader with its model inside the app: it works without a network and pictures stay on the device. */
class MlKitPictureReader(private val context: Context) : PictureReader {
    private var client: TextRecognizer? = null
    override suspend fun read(picture: ByteArray): List<CachedWord> {
        val bmp = BitmapFactory.decodeByteArray(picture, 0, picture.size) ?: return emptyList()
        val c = client ?: run { MlKitStart.ready(context); TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { client = it } }
        val w = bmp.width.toFloat(); val h = bmp.height.toFloat()
        val text = suspendCancellableCoroutine { go -> c.process(InputImage.fromBitmap(bmp, 0)).addOnSuccessListener { go.resume(it) }.addOnFailureListener { go.resumeWithException(it) } }
        return text.textBlocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { e ->
            val b = e.boundingBox ?: return@mapNotNull null
            if (e.text.isBlank()) null else CachedWord(e.text, emptyList(), Rect((b.left / w).coerceIn(0f, 1f), (b.top / h).coerceIn(0f, 1f), (b.right / w).coerceIn(0f, 1f), (b.bottom / h).coerceIn(0f, 1f)))
        }
    }
}
