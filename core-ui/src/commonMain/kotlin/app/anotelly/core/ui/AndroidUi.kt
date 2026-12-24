package app.anotelly.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * True in the Android app: the clean screens of docs/features/android-clean-ui.md. Only `app-android` sets it, so
 * Windows is drawn as before.
 */
val LocalAndroidUi = staticCompositionLocalOf { false }
