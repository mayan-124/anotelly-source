package app.anotelly.core.ui



import app.anotelly.core.ui.design.ConfirmButton
import app.anotelly.core.ui.design.FilterChip
import androidx.compose.foundation.Canvas

import androidx.compose.foundation.background

import androidx.compose.foundation.border

import androidx.compose.foundation.combinedClickable

import androidx.compose.foundation.gestures.awaitEachGesture

import androidx.compose.foundation.gestures.awaitFirstDown

import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.Row

import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.size

import androidx.compose.foundation.layout.width

import androidx.compose.foundation.layout.widthIn

import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.shape.CircleShape

import androidx.compose.foundation.verticalScroll

import androidx.compose.material3.AlertDialog


import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.OutlinedTextField

import androidx.compose.material3.Slider

import app.anotelly.core.ui.design.Text

import androidx.compose.material3.TextButton

import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.remember

import androidx.compose.runtime.rememberUpdatedState

import androidx.compose.runtime.setValue

import androidx.compose.ui.Alignment

import androidx.compose.ui.Modifier

import androidx.compose.ui.geometry.Offset

import androidx.compose.ui.graphics.Brush

import androidx.compose.ui.graphics.Color

import androidx.compose.ui.graphics.drawscope.Stroke

import androidx.compose.ui.input.pointer.PointerEventPass

import androidx.compose.ui.input.pointer.PointerEventType

import androidx.compose.ui.input.pointer.isSecondaryPressed

import androidx.compose.ui.input.pointer.pointerInput

import androidx.compose.ui.unit.dp

import app.anotelly.core.ink.ColorGrid

import kotlin.math.roundToInt



/** The in-app explanation of the colour picker. */

const val COLOR_HELP = "Tap a colour to use it. \"Save colour\" keeps the current one; right-click or long-press a saved colour to remove it. " +

    "The eyedropper takes a colour from the page."



/**

 * The colour picker. Colours page: preset grid, saved and recent colours. Custom page: a

 * saturation and brightness square, a hue strip and exact H S B / R G B sliders. Both: hex entry,

 * saving, and (where [onEyedropper] is given) the eyedropper.

 */

@Composable

fun ColorDialog(

    initial: Int,

    settings: AppSettings,

    onDismiss: () -> Unit,

    onEyedropper: (() -> Unit)? = null,

    onPick: (Int) -> Unit,

) {

    var custom by remember { mutableStateOf(false) }

    // Hue, saturation and brightness are kept apart from the colour, so greys keep their hue.

    var hsv by remember { mutableStateOf(ColorGrid.toHsv(initial)) }

    var color by remember { mutableStateOf(initial or (0xFF shl 24)) }

    var hex by remember { mutableStateOf(ColorGrid.toHex(initial)) }

    fun take(argb: Int) { color = argb; hsv = ColorGrid.toHsv(argb); hex = ColorGrid.toHex(argb) }

    fun takeHsv(h: Float, s: Float, v: Float) {

        hsv = floatArrayOf(h, s, v)

        color = ColorGrid.hsv(h.coerceIn(0f, 359.9f), s, v)

        hex = ColorGrid.toHex(color)

    }



    LayerAlertDialog(

        onDismissRequest = onDismiss,

        title = {

            Row(verticalAlignment = Alignment.CenterVertically) {

                Text("Colour", Modifier.weight(1f))

                FilterChip(!custom, { custom = false }, label = { Text("Colours") })

                FilterChip(custom, { custom = true }, label = { Text("Custom") }, modifier = Modifier.padding(start = 6.dp))

            }

        },

        text = {

            Column(Modifier.widthIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {

                if (!custom) {

                    app.anotelly.core.ui.shell.PaletteSection(settings, color, offer = { text, back -> settings.offer(text, back) }) { onPick(it) }

                    for (row in ColorGrid.colors.chunked(12)) {

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (c in row) Swatch(c, c == color, size = 26) { onPick(c) } }

                    }

                    Text("Saved", style = MaterialTheme.typography.labelLarge)

                    if (settings.savedColors.isEmpty()) Note("No saved colours yet.")

                    for (row in settings.savedColors.chunked(10)) {

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {

                            for (c in row) RemovableSwatch(c, c == color, removable = true, onRemove = { settings.removeSavedColor(c) }) { onPick(c) }

                        }

                    }

                    if (settings.recentColors.isNotEmpty()) {

                        Text("Recent", style = MaterialTheme.typography.labelLarge)

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (c in settings.recentColors) Swatch(c, c == color, size = 26) { onPick(c) } }

                    }

                } else {

                    val h = hsv[0]

                    val s = hsv[1]

                    val v = hsv[2]

                    SaturationSquare(h, s, v) { ns, nv -> takeHsv(h, ns, nv) }

                    HueStrip(h) { takeHsv(it, s, v) }

                    ValueSlider("Hue", h, 0f..360f, "°") { takeHsv(it, s, v) }

                    ValueSlider("Saturation", s * 100f, 0f..100f, " %") { takeHsv(h, it / 100f, v) }

                    ValueSlider("Brightness", v * 100f, 0f..100f, " %") { takeHsv(h, s, it / 100f) }

                    for ((name, shift) in listOf("Red" to 16, "Green" to 8, "Blue" to 0)) {

                        ValueSlider(name, ((color shr shift) and 0xFF).toFloat(), 0f..255f, "") {

                            take((color and (0xFF shl shift).inv()) or (it.roundToInt() shl shift))

                        }

                    }

                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {

                    // Old colour next to the new one.

                    Box(Modifier.size(width = 28.dp, height = 40.dp).background(Color(initial or (0xFF shl 24))))

                    Box(Modifier.size(width = 28.dp, height = 40.dp).background(Color(color)))

                    OutlinedTextField(

                        hex, { text -> hex = text; ColorGrid.parseHex(text)?.let { color = it; hsv = ColorGrid.toHsv(it) } },

                        label = { Text("Hex") }, singleLine = true, isError = ColorGrid.parseHex(hex) == null,

                        modifier = Modifier.leavesWithKeyboard().width(150.dp),

                    )

                }

                Row {

                    TextButton(onClick = { settings.saveColor(color) }, enabled = color !in settings.savedColors) { Text("Save colour") }

                    if (onEyedropper != null) TextButton(onClick = onEyedropper) { Text("Eyedropper") }

                }

                Note(COLOR_HELP)

            }

        },

        confirmButton = { ConfirmButton(onClick = { onPick(color) }, enabled = ColorGrid.parseHex(hex) != null) { Text("Use colour") } },

        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },

    )

}



/** Calls [onAt] with the fraction (0..1 each way) of the point pressed or dragged to. */

private fun Modifier.dragArea(onAt: (Float, Float) -> Unit) = pointerInput(Unit) {

    awaitEachGesture {

        var change = awaitFirstDown()

        while (change.pressed) {

            onAt((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))

            change.consume()

            change = awaitPointerEvent().changes.firstOrNull { it.id == change.id } ?: break

        }

    }

}



@Composable

internal fun SaturationSquare(h: Float, s: Float, v: Float, onChange: (Float, Float) -> Unit) {

    val change by rememberUpdatedState(onChange)

    Canvas(Modifier.fillMaxWidth().height(150.dp).dragArea { x, y -> change(x, 1f - y) }) {

        drawRect(Brush.horizontalGradient(listOf(Color.White, Color(ColorGrid.hsv(h.coerceIn(0f, 359.9f), 1f, 1f)))))

        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))

        val at = Offset(s * size.width, (1f - v) * size.height)

        drawCircle(Color.Black, 8.dp.toPx(), at, style = Stroke(3.dp.toPx()))

        drawCircle(Color.White, 8.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))

    }

}



@Composable

internal fun HueStrip(h: Float, onChange: (Float) -> Unit) {

    val change by rememberUpdatedState(onChange)

    Canvas(Modifier.fillMaxWidth().height(24.dp).dragArea { x, _ -> change(x * 360f) }) {

        drawRect(Brush.horizontalGradient((0..6).map { Color(ColorGrid.hsv(it * 60f, 1f, 1f)) }))

        val x = h / 360f * size.width

        drawLine(Color.Black, Offset(x, 0f), Offset(x, size.height), 4.dp.toPx())

        drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())

    }

}



@Composable

private fun ValueSlider(name: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, onChange: (Float) -> Unit) {

    Row(verticalAlignment = Alignment.CenterVertically) {

        Text(name, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(76.dp))

        Slider(value.coerceIn(range), onChange, valueRange = range, modifier = Modifier.weight(1f))

        Text("${value.roundToInt()}$unit", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(44.dp).padding(start = 6.dp))

    }

}



/** A colour dot that is removed by right-click (Windows) or long-press. */

@Composable

internal fun RemovableSwatch(argb: Int, selected: Boolean, removable: Boolean, onRemove: () -> Unit, onPick: () -> Unit) {

    val ring = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant

    val remove by rememberUpdatedState(onRemove)

    Box(

        Modifier

            .size(30.dp)

            .border(if (selected) 3.dp else 1.dp, ring, CircleShape)

            .pointerInput(argb, removable) {

                // Seen before the click handler takes the press.

                awaitPointerEventScope {

                    while (true) {

                        val e = awaitPointerEvent(PointerEventPass.Initial)

                        if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed && removable) {

                            e.changes.forEach { it.consume() }

                            remove()

                        }

                    }

                }

            }

            .combinedClickable(onLongClick = { if (removable) onRemove() }, onClick = onPick)

            .padding(4.dp)

            .background(Color(argb), CircleShape),

    )

}



@Composable

private fun Note(text: String) {

    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

}

