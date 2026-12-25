package app.anotelly.windows.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.anotelly.core.ui.AnotellyTheme
import app.anotelly.core.ui.design.ComponentGalleryScreen
import app.anotelly.core.ui.LocalStampPainter
import app.anotelly.windows.canvas.StampCache
import app.anotelly.windows.canvas.WindowsStampPainter
import app.anotelly.core.ui.AppMessage
import app.anotelly.core.ui.AppState
import app.anotelly.core.ui.CaptureDialogs
import app.anotelly.core.ui.LibraryScreen
import app.anotelly.core.ui.LocalCoverLoader
import app.anotelly.core.ui.NotebookCoverThumbnail
import app.anotelly.core.ui.NotebookScreen
import app.anotelly.core.ui.PlatformActions
import app.anotelly.core.ui.Screen
import app.anotelly.core.ui.SettingsScreen
import app.anotelly.core.ui.ThemeMode
import app.anotelly.core.ui.design.appear
import app.anotelly.windows.canvas.InkPrefs
import app.anotelly.windows.canvas.NotebookCanvas
import app.anotelly.windows.canvas.PageBackgrounds
import app.anotelly.core.ui.EditorState
import app.anotelly.windows.input.PenInputService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val APP_VERSION = "1.9.0"

/** Windows, Settings, Accessibility, Visual effects: "Animation effects" is off. */
private fun lessMotion(): Boolean = runCatching { val on = com.sun.jna.ptr.IntByReference(1); com.sun.jna.Function.getFunction("user32", "SystemParametersInfoW", com.sun.jna.Function.ALT_CONVENTION).invokeInt(arrayOf(0x1042, 0, on, 0)) != 0 && on.value == 0 }.getOrDefault(false)

/** The Windows app: the shared screens from core-ui with the Windows canvas and settings. */
@Composable
fun WindowsRoot(
    app: AppState,
    win: WindowsSettings,
    pen: PenInputService,
    actions: PlatformActions,
    backgrounds: (EditorState) -> PageBackgrounds?,
) {
    val dark = when (app.settings.theme) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val coverLoader = remember(app) { coverLoader(app) }
    // Windows' own contrast themes; read again when the window comes back to the front.
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { app.settings.systemContrast = java.awt.Toolkit.getDefaultToolkit().getDesktopProperty("win.highContrast.on") == true; kotlinx.coroutines.delay(5000) } }
    AnotellyTheme(dark = dark, textScale = app.settings.textSize, strong = app.settings.strongContrast, darkPaperEnabled = app.settings.darkPaper, designTheme = app.settings.designTheme, reducedMotion = remember { lessMotion() }) {
        val stampPainter = androidx.compose.runtime.remember { WindowsStampPainter(StampCache(syncOnly = true) {}) }
        CompositionLocalProvider(LocalCoverLoader provides coverLoader, LocalStampPainter provides stampPainter) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize()) {
                    androidx.compose.runtime.key(app.screen::class) { Box(Modifier.fillMaxSize().appear(androidx.compose.ui.unit.Dp(0f))) { when (app.screen) {
                        is Screen.Notebook -> {
                            val editor = app.editor
                            if (editor != null) {
                                val prefs = InkPrefs(win.smoothing, win.sideButtonErases, win.curve, win.strength, win.sideButtonPreviousPen, win.sideButtonPicksColor)
                                NotebookScreen(app, editor, actions) { m ->
                                    NotebookCanvas(
                                        editor, pen, prefs,
                                        mouseDraws = { app.fingerDraws },
                                        showDebug = win.debugOverlay,
                                        backgrounds = backgrounds,
                                        isOpen = { app.editor === editor },
                                        inputMode = win.inputMode,
                                        onInputMode = { m -> win.updateInputMode(m); pen.setMode(m) },
                                        modifier = m,
                                        showPenStatus = win.penStatusPill,
                                    )
                                }
                            }
                        }
                        Screen.Library -> LibraryScreen(app, actions)
                        Screen.Settings -> SettingsScreen(
                            app, actions, APP_VERSION, onPenTest = null,
                            inputSection = { more -> InputSettingsSection(app, win, pen, more) },
                        )
                        // Android's pen test screen; on Windows the debug overlay replaces it.
                        Screen.PenTest -> SettingsScreen(app, actions, APP_VERSION, onPenTest = null)
                        Screen.Gallery -> ComponentGalleryScreen(app.settings.designTheme, onBack = { app.back() })
                    } } }
                    if (app.busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    AppMessage(app, Modifier.align(Alignment.BottomCenter))
                    // Inside the theme, or its dialogs are white in a dark app.
                    CaptureDialogs(app)
                }
            }
        }
    }
}

/** Loads a notebook's cover PNG from the store and decodes it off the UI thread. */
private fun coverLoader(app: AppState): @Composable (String, Long, Modifier) -> Unit = { id, modifiedAt, modifier ->
    val image by produceState<ImageBitmap?>(null, id, modifiedAt) {
        val bytes = app.onStore { cover(id) } ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
        }
    }
    image?.let { NotebookCoverThumbnail(it, modifier) }
}
