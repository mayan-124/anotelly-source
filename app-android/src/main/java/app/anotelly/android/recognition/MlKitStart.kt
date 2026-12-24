package app.anotelly.android.recognition

import android.content.Context
import com.google.mlkit.common.MlKit

/** Google's engine may be started only once in a process: the handwriting reader and the picture reader share it, in any order. */
internal object MlKitStart {
    private var started = false

    @Synchronized fun ready(context: Context) {
        if (started) return
        MlKit.initialize(context.applicationContext)
        started = true
    }
}
