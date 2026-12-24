package app.anotelly.android.recognition

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.anotelly.core.ink.recognition.HandwritingRecognizer
import app.anotelly.core.ink.recognition.ModelState
import app.anotelly.core.ink.recognition.RecognitionException
import app.anotelly.core.ink.recognition.RecognitionLanguage
import app.anotelly.core.ink.recognition.RecognitionRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit Digital Ink Recognition. Ink and results stay on the device; the SDK sends Google usage
 * metrics, so it is started only when first used (its start-up provider is removed in the manifest).
 */
class MlKitRecognizer(private val context: Context) : HandwritingRecognizer {
    private var started = false
    private val clients = HashMap<String, DigitalInkRecognizer>()
    private val downloading = HashSet<String>()

    // Languages whose script the bundled font can show.
    override val languages: List<RecognitionLanguage> =
        listOf("en-US", "en-GB", "en-IN", "hi", "mr", "fr", "de", "es", "it", "pt-BR", "nl", "id")
            .map { RecognitionLanguage(it, Locale.forLanguageTag(it).getDisplayName(Locale.ENGLISH)) }

    override val downloadable = true

    private fun start() {
        if (started) return
        MlKitStart.ready(context)
        started = true
    }

    /**
     * The model manager, after ML Kit is started. Calling `RemoteModelManager.getInstance()` before
     * [start] is what threw "ML Kit context has not been initialized": the manifest removes ML Kit's
     * own start-up provider (privacy), and Kotlin evaluates `getInstance()` before the arguments of
     * the call (where `model(tag)` used to start ML Kit).
     */
    private fun manager(): RemoteModelManager {
        start()
        return RemoteModelManager.getInstance()
    }

    private fun model(tag: String): DigitalInkRecognitionModel {
        start()
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)
            ?: throw RecognitionException("ML Kit has no handwriting model for $tag.")
        return DigitalInkRecognitionModel.builder(id).build()
    }

    override suspend fun modelState(tag: String): ModelState = try {
        when {
            tag in downloading -> ModelState.Downloading
            manager().isModelDownloaded(model(tag)).await() -> ModelState.Ready
            else -> ModelState.Missing
        }
    } catch (e: RecognitionException) {
        ModelState.Unavailable(e.message!!)
    }

    private fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override suspend fun download(tag: String) {
        if (!online()) throw RecognitionException("You are offline. Connect to the internet once to download the handwriting model.")
        val model = model(tag)
        downloading += tag
        try {
            withTimeoutOrNull(DOWNLOAD_TIMEOUT_MS) {
                manager().download(model, DownloadConditions.Builder().build()).await()
                true
            } ?: throw RecognitionException("The download is taking too long. Check the connection and try again.")
        } finally {
            downloading -= tag
        }
    }

    override suspend fun delete(tag: String) {
        clients.remove(tag)?.close()
        manager().deleteDownloadedModel(model(tag)).await()
    }

    override suspend fun recognize(tag: String, request: RecognitionRequest): List<String> {
        val client = clients.getOrPut(tag) { DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model(tag)).build()) }
        val ink = Ink.builder()
        for (stroke in request.strokes) {
            val p = stroke.points
            if (p.size == 0) continue
            val s = Ink.Stroke.builder()
            for (i in 0 until p.size) {
                s.addPoint(
                    if (stroke.startMs > 0L) Ink.Point.create(p.x(i), p.y(i), stroke.startMs + p.timeMs(i))
                    else Ink.Point.create(p.x(i), p.y(i)),
                )
            }
            ink.addStroke(s.build())
        }
        val context = RecognitionContext.builder().setPreContext(request.preContext.takeLast(20))
        if (request.areaWidth > 0f && request.areaHeight > 0f) context.setWritingArea(WritingArea(request.areaWidth, request.areaHeight))
        return client.recognize(ink.build(), context.build()).await().candidates.map { it.text }.take(5)
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(RecognitionException("Handwriting recognition failed: ${it.message}")) }
        addOnCanceledListener { c.cancel() }
    }

    private companion object {
        const val DOWNLOAD_TIMEOUT_MS = 5 * 60_000L
    }
}
