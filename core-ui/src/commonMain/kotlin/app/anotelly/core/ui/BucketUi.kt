package app.anotelly.core.ui



import app.anotelly.core.ui.design.FilterChip
import app.anotelly.core.ui.design.DsIcon
import app.anotelly.core.ui.design.DsLabel

import androidx.compose.material3.MaterialTheme

import app.anotelly.core.ui.design.Text

import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.remember

import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.Row

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.width

import androidx.compose.material3.DropdownMenu

import androidx.compose.ui.Modifier

import androidx.compose.ui.unit.dp

import app.anotelly.core.ink.BrushCatalog



/** Toolbar options of the paint bucket: the colour to fill with, how strong, gap closing, and a short explanation. */

@Composable

internal fun BucketOptions(editor: EditorState) {

    val t = editor.tools

    val cfg = t.bucket

    Text("Fill colour", style = MaterialTheme.typography.labelMedium)

    for (c in BrushCatalog.colors) Swatch(c, (t.penColor and 0xFFFFFF) == (c and 0xFFFFFF), size = 26) { t.penColor = c }

    Divider()

    Text("Strength", style = MaterialTheme.typography.labelMedium)

    for ((a, label) in FILL_STRENGTHS.reversed()) FilterChip(cfg.strength == a, { t.bucket = cfg.copy(strength = a) }, label = { Text(label) })

    Divider()

    Text("Gap closing", style = MaterialTheme.typography.labelMedium)

    for ((g, label) in BucketConfig.GAPS) FilterChip(cfg.gap == g, { t.bucket = cfg.copy(gap = g) }, label = { Text(label) })

    BucketAdvanced(editor)

    Text(BUCKET_HELP, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

}



/** What the bucket fills, and whether the page edge closes an area. */

@Composable

private fun BucketAdvanced(editor: EditorState) {

    val t = editor.tools

    val c = t.bucket

    var open by remember { mutableStateOf(false) }

    Box {

        FilterChip(false, { open = true }, label = { DsLabel("More", trailing = DsIcon.ChevronDown) })

        LayerMenu(expanded = open, onDismissRequest = { open = false }) {

            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).width(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {

                Text("The bucket fills", style = MaterialTheme.typography.labelMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {

                    FilterChip(c.fillShapes, { t.bucket = c.copy(fillShapes = !c.fillShapes) }, label = { Text("Closed shapes") })

                    FilterChip(c.fillInk, { t.bucket = c.copy(fillInk = !c.fillInk) }, label = { Text("Loops of ink") })

                }

                FilterChip(c.pageEdge, { t.bucket = c.copy(pageEdge = !c.pageEdge) }, label = { Text("Page edge closes an area") })

                Text(

                    "Gap closing is how wide a hole in a loop may be. A bigger value closes bigger holes, but can also fill past thin gaps you meant to keep. " +

                        "The highlighter never stops the fill. Lines of shapes and ink pens do. An area may not leave the page unless Page edge closes an area is on.",

                    style = MaterialTheme.typography.bodySmall,

                    color = MaterialTheme.colorScheme.onSurfaceVariant,

                )

            }

        }

    }

}

