package app.anotelly.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.math.hypot
import kotlin.math.max

/**
 * Touch behaviour around panning, added over the page without taking any touch away:
 * - a new finger stops a fling;
 * - when a pan (one finger with finger drawing off, or two fingers) ends with speed, the view
 *   keeps gliding ([Viewport.startFling]);
 * - a double tap with one finger zooms ([Viewport.doubleTap]), unless fingers draw (a double tap
 *   is then two dots of ink).
 *
 * It only watches (initial pass, nothing consumed), so the page's own pan, zoom, drawing and
 * palm rejection are exactly as they were. A stylus nearby cancels everything, like the finger
 * taps do. The fling starts after the page has handled the lift, so a last pan step cannot stop it.
 */
fun Modifier.pageMotion(editor: EditorState, fingerDraws: () -> Boolean, slopPx: Float): Modifier = pointerInput(editor, slopPx) {
    coroutineScope {
        val scope = this
        val tracker = VelocityTracker()
        var stylusSeenMs = Long.MIN_VALUE / 2
        var lastTapMs = Long.MIN_VALUE / 2
        var lastTapX = 0f
        var lastTapY = 0f
        var downMs = 0L
        var downX = 0f
        var downY = 0f
        var maxFingers = 0
        var lastCount = 0
        var moved = false
        var panning = false
        fun reset() { maxFingers = 0; lastCount = 0; moved = false; panning = false; tracker.reset() }
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val now = ev.changes.maxOf { it.uptimeMillis }
                if (ev.changes.any { it.type == PointerType.Stylus || it.type == PointerType.Eraser }) stylusSeenMs = now
                val touches = ev.changes.filter { it.pressed && it.type == PointerType.Touch }
                if (ev.changes.any { it.pressed && !it.previousPressed && it.type == PointerType.Touch }) editor.viewport.stopMotion()
                if (now - stylusSeenMs < PALM_QUIET_MS || ev.changes.any { it.pressed && it.type != PointerType.Touch }) { reset(); continue }
                if (touches.isEmpty()) {
                    if (maxFingers > 0) {
                        val tap = !moved && maxFingers == 1 && now - downMs <= TAP_MS && !fingerDraws()
                        if (!moved && maxFingers == 1 && now - downMs >= 550 && !fingerDraws() && editor.searchApp?.settings?.pictures?.hold == true) {
                            val point = androidx.compose.ui.geometry.Offset(downX,downY)
                            val at = editor.placement(point)
                            if (at != null && !editor.selectPicture(at) && editor.elements(at.id).none { it.bounds.contains(at.x,at.y) } &&
                                editor.state.visibleStrokes(at.id).none { it.bounds().contains(at.x,at.y) })
                                scope.launch { yield(); editor.pasteAtView(point) }
                        }
                        if (tap) {
                            val second = now - lastTapMs <= DOUBLE_TAP_MS && hypot(downX - lastTapX, downY - lastTapY) <= slopPx * 4
                            if (second) {
                                lastTapMs = Long.MIN_VALUE / 2
                                scope.launch { yield(); editor.viewport.doubleTap(downX, downY, editor.zoomSettings) }
                            } else {
                                lastTapMs = now; lastTapX = downX; lastTapY = downY
                            }
                        } else if (moved && panning && editor.zoomSettings.fling) {
                            val (vx, vy) = tracker.velocity(now)
                            scope.launch { yield(); editor.viewport.startFling(vx, vy) }
                        }
                    }
                    reset()
                    continue
                }
                val cx = touches.map { it.position.x }.average().toFloat()
                val cy = touches.map { it.position.y }.average().toFloat()
                if (maxFingers == 0) { downMs = now; downX = cx; downY = cy; tracker.reset() }
                maxFingers = max(maxFingers, touches.size)
                panning = touches.size >= 2 || !fingerDraws()
                if (touches.size != lastCount) tracker.reset()
                lastCount = touches.size
                tracker.add(now, cx, cy)
                if (touches.size >= 2 || hypot(cx - downX, cy - downY) > slopPx) moved = true
            }
        }
    }
}

private const val PALM_QUIET_MS = 600L
private const val TAP_MS = 260L
private const val DOUBLE_TAP_MS = 320L
