package app.anotelly.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

object BuildConfigInfo {
    @Composable
    fun versionName(): String {
        val context = LocalContext.current
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"
    }
}
