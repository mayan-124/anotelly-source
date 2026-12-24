package app.anotelly.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** How long after the stylus was last seen finger taps stay ignored (palm rule; a little longer than the ink layer's own). */
private const val STYLUS_QUIET_MS = 600L

/**
 * Two-finger tap undoes, three-finger tap redoes ([EditorState.fingerTaps]). Watches every touch
 * over the page before the page or its tools see it, and never consumes anything, so panning,
 * zooming, finger drawing and palm rejection are exactly as before.
 *
 * A stylus (touching or hovering) or any non-finger contact cancels the tap; see [FingerTapDetector]
 * for the rest of the rules. The action runs once the touch has been handled by the page, so a
 * finger that erased or drew on touch has finished its step, which the tap then takes back too.
 */
fun Modifier.fingerTaps(editor: EditorState, slopPx: Float): Modifier = pointerInput(editor, slopPx) {
  coroutineScope {
    val scope = this
    var recordedAtStart = 0L
    val detector = FingerTapDetector(
        onStart = { recordedAtStart = editor.stepsRecorded },
        onTap = { fingers ->
            val start = recordedAtStart
            // After the other handlers of this event have run (an eraser finger ends its step).
            scope.launch {
                yield()
                editor.fingerTap(fingers, start)
            }
        },
    )
    var stylusSeenMs = Long.MIN_VALUE / 2
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val enabled = editor.fingerTaps
            if (!enabled.any) { detector.cancel(); continue }
            detector.maxDurationMs = enabled.speed.maxMs
            detector.slopPx = slopPx
            val now = event.changes.maxOf { it.uptimeMillis }
            // Hovering pens report as unpressed moves: they count as the stylus being near too.
            if (event.changes.any { it.type == PointerType.Stylus || it.type == PointerType.Eraser }) stylusSeenMs = now
            val down = event.changes.filter { it.pressed }
                .map { TapPointer(it.id.value.toInt(), it.position.x, it.position.y, it.type == PointerType.Touch) }
            detector.update(now, down, stylusNear = now - stylusSeenMs < STYLUS_QUIET_MS)
        }
    }
  }
}
