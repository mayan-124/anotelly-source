package app.anotelly.android

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import app.anotelly.core.storage.ReleaseFeed
import app.anotelly.core.storage.ReleaseFile
import app.anotelly.core.ui.UpdatePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Updates for an app file handed out directly (docs/features/updates.md). A store build must leave this out. */
class AndroidUpdates(private val context: Context) : UpdatePlatform {
    private val feed = ReleaseFeed()
    private var found: ReleaseFile? = null
    private val file get() = File(context.cacheDir, "update/anotelly.apk")

    override suspend fun latest(): String? = withContext(Dispatchers.IO) {
        val asset = when (Build.SUPPORTED_ABIS.firstOrNull()) { "arm64-v8a" -> "Anotelly-android.apk"; "armeabi-v7a" -> "Anotelly-android-32bit.apk"; else -> null } ?: return@withContext null
        feed.latest(asset).also { found = it }?.version
    }

    override suspend fun download(percent: (Int) -> Unit) = withContext(Dispatchers.IO) { feed.download(checkNotNull(found), file, percent) }

    /** Android checks that the new file is signed like this app and asks the user before installing it. */
    override fun install() {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
