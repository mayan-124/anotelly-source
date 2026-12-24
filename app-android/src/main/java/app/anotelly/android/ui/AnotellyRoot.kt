package app.anotelly.android.ui

import android.app.Activity
import app.anotelly.core.ui.design.appear
import app.anotelly.core.ui.CaptureDialogs
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory
import app.anotelly.core.ui.LocalAndroidUi
import app.anotelly.core.ui.LocalCoverLoader
import app.anotelly.core.ui.design.Words
import app.anotelly.core.ui.NotebookCoverThumbnail
import app.anotelly.core.ui.LocalStampPainter
import app.anotelly.android.ink.AndroidStampPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.anotelly.android.ink.InputLog
import app.anotelly.android.ink.DevicePressure
import app.anotelly.core.ink.pressureCurve
import app.anotelly.android.ink.InputSettings
import app.anotelly.core.ui.AnotellyTheme
import app.anotelly.core.ui.design.ComponentGalleryScreen
import app.anotelly.core.ui.design.LocalShowShortcuts
import app.anotelly.core.ui.AppMessage
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.LibraryScreen
import app.anotelly.core.ui.NotebookScreen
import app.anotelly.core.ui.PlatformActions
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.SettingsScreen
import app.anotelly.core.ui.ThemeMode
import app.anotelly.core.ui.deskTokens

@Composable
fun AnotellyRoot(app: AppState, actions: PlatformActions, onExit: () -> Unit) {
    val inputSettings = remember { InputSettings() }
    // Everyday words on the buttons (docs/features/android-clean-ui.md).
    remember { Words.apply { plain = true } }
    // Fingers that do not draw never reach the controller as ink (router pans with them);
    // stylus-only also covers fingers forwarded inside a stylus gesture.
    // Read in composition (not only inside SideEffect) so toggling "finger draws" recomposes
    // and reaches the pen controller. Before, the controller kept the value from app start.
    val fingerDraws = app.fingerDraws
    val curve = pressureCurve(app.settings.pressurePosition)
    val strength = app.settings.pressureStrength
    SideEffect {
        DevicePressure.curve = curve
        DevicePressure.strength = strength
        inputSettings.stylusOnly = !fingerDraws
        InputLog.settings(fingerDraws)
    }

    val dark = when (app.settings.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val coverLoader = remember(app) { coverLoader(app) }
    // Settings, Accessibility, "Remove animations".
    val context = androidx.compose.ui.platform.LocalContext.current
    val lessMotion = remember { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val stampPainter = remember { AndroidStampPainter() }
    // Settings, Accessibility: high contrast text, and the contrast slider of newer Androids.
    androidx.compose.runtime.LaunchedEffect(context) {
        val text = runCatching { android.provider.Settings.Secure.getInt(context.contentResolver, "high_text_contrast_enabled", 0) == 1 }.getOrDefault(false)
        val slider = android.os.Build.VERSION.SDK_INT >= 34 && context.getSystemService(android.app.UiModeManager::class.java).contrast >= .5f
        app.settings.systemContrast = text || slider
    }
    AnotellyTheme(dark = dark, textScale = app.settings.textSize, strong = app.settings.strongContrast, darkPaperEnabled = app.settings.darkPaper, designTheme = app.settings.designTheme, reducedMotion = lessMotion) {
      CompositionLocalProvider(LocalCoverLoader provides coverLoader, LocalStampPainter provides stampPainter, LocalShowShortcuts provides false, LocalAndroidUi provides true) {
        BackHandler { if (!app.back()) onExit() }
        HideStatusBar(app.focus.quiet && app.screen is Screen.Notebook)
        StatusBarIcons()
        Secret(app.vault.secret)
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                androidx.compose.runtime.key(app.screen::class) { Box(Modifier.fillMaxSize().appear(androidx.compose.ui.unit.Dp(0f))) { when (app.screen) {
                    is Screen.Notebook -> {
                        val editor = app.editor
                        if (editor != null) {
                            NotebookScreen(app, editor, actions) { m ->
                                NotebookCanvas(
                                    editor, inputSettings, m, fingerDraws = { app.fingerDraws },
                                    quality = app.settings.brushQuality, showFrameTime = app.settings.diagnosticsOverlay, liveDrawing = app.settings.liveDrawing,
                                )
                            }
                        }
                    }
                    Screen.Library -> LibraryScreen(app, actions)
                    Screen.Settings -> SettingsScreen(app, actions, BuildConfigInfo.versionName(), onPenTest = { app.openPenTest() })
                    Screen.PenTest -> PenSpikeScreen()
                    Screen.Gallery -> ComponentGalleryScreen(app.settings.designTheme, onBack = { app.back() })
                } } }
                if (app.busy) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                AppMessage(app, Modifier.align(Alignment.BottomCenter))
                // Inside the theme, or its dialogs are white in a dark app.
                CaptureDialogs(app)
                // The strip behind the clock and battery is the app's deep band on every screen, so their white icons can always be read.
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(deskTokens(dark).band.background))
            }
        }
      }
    }
}

/** A locked notebook on screen stays out of screenshots and the list of recent apps. */
@Composable
private fun Secret(on: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/**
 * The status bar is see-through and lies on the app's deep band, by day and by night, so its icons are always white. The
 * navigation bar keeps its own scrim and is left alone.
 */
@Composable
private fun StatusBarIcons() {
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
    }
}

/**
 * Focus mode hides the status bar: its icons were unreadable over a white page. A swipe down from the top shows it for a
 * moment. It comes back on leaving Focus mode or the notebook.
 */
@Composable
private fun HideStatusBar(hide: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, hide) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        if (hide) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.statusBars())
        }
        onDispose { if (hide) bars?.show(WindowInsetsCompat.Type.statusBars()) }
    }
}

/** Loads a notebook's cover PNG from the store and decodes it off the UI thread. */
private fun coverLoader(app: AppState): @Composable (String, Long, Modifier) -> Unit = { id, modifiedAt, modifier ->
    val image by produceState<ImageBitmap?>(null, id, modifiedAt) {
        val bytes = app.onStore { cover(id) } ?: return@produceState
        value = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }
    image?.let { NotebookCoverThumbnail(it, modifier) }
}
