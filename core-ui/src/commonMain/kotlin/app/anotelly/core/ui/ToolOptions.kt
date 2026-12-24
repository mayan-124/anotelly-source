package app.anotelly.core.ui



import androidx.compose.ui.Modifier




import androidx.compose.foundation.layout.size

import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue

import androidx.compose.runtime.setValue


import androidx.compose.foundation.layout.width

import androidx.compose.ui.unit.dp




/** Toolbar options of the non-ink tools. */

/** Pastes into the middle of the current page's visible part. */

fun EditorState.pasteAtView(pointer: androidx.compose.ui.geometry.Offset? = null) {
    searchApp?.capture?.readClipboard?.let { read -> placement(pointer)?.let(read); return }

    if (pointer != null) {
        // Ctrl+V with the pointer over the notebook: the copy lands centred under the pointer, on the page nearest to it.
        val at = placement(pointer)
        if (at != null) {
            val b = clipboardBounds()
            paste(at.id, at.x - (b?.width ?: 0f) / 2, at.y - (b?.height ?: 0f) / 2)
            return
        }
    }
    val vp = viewport

    val i = vp.currentPage

    if (i < 0) return

    val b = clipboardBounds()

    val cx = vp.screenToPageX(i, vp.viewWidth / 2) - (b?.width ?: 0f) / 2

    val cy = vp.screenToPageY(i, vp.viewHeight / 2) - (b?.height ?: 0f) / 2

    paste(vp.layout.ids[i], cx, cy)

}



/** Laser: colour and size on the toolbar; trail or dot and the fade time under Advanced. */

/** A sticker drawn small, for the toolbar. */

@Composable
fun StickerIcon(name: String, color: Int) {

    androidx.compose.foundation.Canvas(androidx.compose.ui.Modifier.size(22.dp)) {

        val e = app.anotelly.core.model.PageElement("icon", app.anotelly.core.model.ElementKind.Sticker.id, 0f, 0f, size.width, size.height, color = color, name = name)

        drawContentElement(null, e, 1f)

    }

}
