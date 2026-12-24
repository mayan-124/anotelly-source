package app.anotelly.core.ui

import app.anotelly.core.ui.design.ConfirmButton
import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*

val destinations = listOf("This page","New pages","Another notebook","New notebook")

@Composable
internal fun PictureOptions(settings: AppSettings) {
    val p = settings.pictures
    Column {
        Text("Pictures and imports", style = MaterialTheme.typography.titleMedium)
        Row {
            for (n in listOf(2400,4096)) FilterChip(p.side == n, { settings.updatePictures(p.copy(side=n)) }, { Text("$n px") })
        }
        Text("JPEG quality · "+p.quality+"%")
        Slider(p.quality.toFloat(), { settings.updatePictures(p.copy(quality=it.toInt())) }, valueRange=60f..100f)
        Text("Larger images use more space. Each page holds up to 64 MiB of decoded pictures.")
        Row { Checkbox(p.hold,{ settings.updatePictures(p.copy(hold=it)) }); Text("Hold to paste when fingers pan") }
        Text("Shared files")
        destinations.forEachIndexed { i,label ->
            FilterChip(p.destination == i, { settings.updatePictures(p.copy(destination=i)) }, { Text(label) })
        }
    }
}

@Composable
fun CaptureDialogs(app: AppState) {
    val c = app.capture
    if (c.cameraChoice) AlertDialog(onDismissRequest={ c.cameraChoice=false },title={ Text("Take photo") },
        text={ Text("Place a picture here or use the photo as new paper. Crop > Corners straightens a photographed document.") },
        confirmButton={ ConfirmButton({ c.cameraChoice=false; c.camera?.invoke(false) }) { Text("This page") } },
        dismissButton={ TextButton({ c.cameraChoice=false; c.camera?.invoke(true) }) { Text("New page") } })
    c.edit?.let { PictureDialog(c,it) }
    ImportChoices(c)
    if (c.share == null && c.pdf == null) c.progress?.let { status ->
        AlertDialog(onDismissRequest = {}, text = { Column { Text(status); LinearProgressIndicator() } },
            confirmButton = { TextButton({ c.cancel?.invoke() }) { Text("Cancel") } })
    }
}

@Composable
internal fun Modifier.pictureTarget(app: AppState, editor: EditorState): Modifier {
    val c = app.capture
    val color = MaterialTheme.colorScheme.primary
    // This stands at the top of the whole notebook screen: it may only change when the words do, not with every edit or scroll step.
    val descriptions by remember(editor) { derivedStateOf { editor.version; editor.pages.getOrNull(editor.viewport.currentPage)?.let { p -> editor.elements(p.id).mapNotNull { it.alt } }.orEmpty() } }
    return semantics { if (descriptions.isNotEmpty()) contentDescription = descriptions.joinToString(". ") }.onGloballyPositioned { c.origin = it.positionInWindow() }.pointerInput(editor) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val change = ev.changes.firstOrNull() ?: continue
                if (change.type == PointerType.Mouse) {
                    c.pointer = change.position.takeUnless { ev.type == PointerEventType.Exit }
                    if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                        change.consume()
                    }
                }
            }
        }
    }.drawWithContent {
        drawContent()
        val at = c.hover?.let { editor.placement(it) } ?: return@drawWithContent
        val i = editor.state.pageIndex(at.id)
        val p = editor.pages.getOrNull(i) ?: return@drawWithContent
        with(editor.viewport) {
            drawRect(color, Offset(pageOriginX(i),pageOriginY(i)),Size(p.width*scale,p.height*scale),style=Stroke(3.dp.toPx()))
        }
    }
}
