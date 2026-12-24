package app.anotelly.android

import android.app.Activity
import androidx.compose.runtime.Composable
import app.anotelly.core.ui.AppState

/** Release builds contain no measuring code: the debug source set has the real [PerfHook]. */
object PerfHook {
    fun install(activity: Activity, app: AppState) {}

    @Composable
    fun Host() {}
}
