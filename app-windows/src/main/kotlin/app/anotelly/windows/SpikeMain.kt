package app.anotelly.windows

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.anotelly.core.ink.PointerKind
import app.anotelly.windows.input.PenEvent
import app.anotelly.windows.input.PenPhase
import app.anotelly.windows.ui.DebugOverlay
import app.anotelly.windows.ui.Toolbar
import javax.swing.SwingUtilities

/** The phase 4 pen spike (scripts/run-windows-spike.ps1). The app itself starts in AnotellyMain.kt. */
fun spikeMain() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Anotelly — Windows pen spike",
        state = rememberWindowState(width = 1280.dp, height = 860.dp),
    ) {
        val state = remember { SpikeState() }
        val density = LocalDensity.current.density
        // One page unit (a point) is 1/72 in; the screen is 96 dp per inch.
        state.ink.pxPerUnit = density * 96f / 72f
        DisposableEffect(window) {
            // The canvas HWND exists only once the window has a peer: attach on a later EDT event.
            SwingUtilities.invokeLater {
                state.attach(window)
                if (System.getenv("ANOTELLY_SELFTEST") == "1") {
                    SelfTest.run(state, window, java.io.File(System.getenv("ANOTELLY_SELFTEST_OUT") ?: "selftest.txt"))
                }
            }
            onDispose { state.dispose() }
        }
        // Redraw on the frame after any ink change, never more than once per frame.
        var frame by remember { mutableLongStateOf(0L) }
        LaunchedEffect(state) {
            var seen = -1L
            while (true) {
                withFrameNanos {
                    val v = state.ink.version.get()
                    if (v != seen) { seen = v; frame++ }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Color.White)) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull() ?: continue
                            val phase = when {
                                ev.type == PointerEventType.Press -> PenPhase.Down
                                ev.type == PointerEventType.Release -> PenPhase.Up
                                c.pressed -> PenPhase.Move
                                else -> PenPhase.Hover
                            }
                            state.onMouse(PenEvent(phase, PointerKind.Mouse, c.position.x, c.position.y, null))
                        }
                    }
                },
            ) {
                @Suppress("UNUSED_EXPRESSION") frame // read so the canvas redraws when it changes
                state.ink.draw(this)
            }
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp)
                    .onGloballyPositioned { state.ink.excludeTopPx = it.boundsInWindow().bottom }
                    .background(Color(0xF0F4F6F8), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
            ) { Toolbar(state) }
            DebugOverlay(state.stats, Modifier.align(Alignment.BottomStart).padding(12.dp))
        }
    }
}

/** `java -cp … app.anotelly.windows.PenSpike` starts the spike. */
object PenSpike {
    @JvmStatic
    fun main(args: Array<String>) = spikeMain()
}
