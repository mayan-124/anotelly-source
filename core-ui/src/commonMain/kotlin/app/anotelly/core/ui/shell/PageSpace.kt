package app.anotelly.core.ui.shell

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import app.anotelly.core.model.Rect
import app.anotelly.core.ui.EditorState

/** The page area of the shell: the canvas fills it, so its coordinates are the canvas's pixels. */
internal class PageSpace { var coords: LayoutCoordinates? = null }

internal val LocalPageSpace = staticCompositionLocalOf { PageSpace() }

/**
 * For a control drawn over the page: a Windows pen does not click through Compose, so the canvas is told the control's rectangle
 * (in canvas pixels, under the name [owner]) and starts no stroke inside it. The rectangle is cleared when the control goes.
 */
@Composable
internal fun Modifier.blocksPen(editor: EditorState, owner: String): Modifier {
    val space = LocalPageSpace.current
    var rect by remember { mutableStateOf<Rect?>(null) }
    DisposableEffect(rect) {
        editor.setBlocked(owner, rect)
        onDispose { editor.setBlocked(owner, null) }
    }
    return onGloballyPositioned { g ->
        val area = space.coords
        if (area != null && area.isAttached && g.isAttached) {
            val r = area.localBoundingBoxOf(g, clipBounds = false)
            rect = Rect(r.left, r.top, r.right, r.bottom)
        }
    }
}
