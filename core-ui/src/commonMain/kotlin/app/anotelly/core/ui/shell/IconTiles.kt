package app.anotelly.core.ui.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.design.*

/*
 * Pictures before words (docs/features/look-and-toolbar.md): a menu is a field of pictures with one short word each. The full name and
 * the shortcut are in the tooltip and in the spoken name.
 */

/** One picture of a menu. [name] is the full name, [word] the short one under the picture. */
internal class IconItem(val name: String, val word: String, val icon: DsIcon, val shortcut: String? = null, val enabled: Boolean = true, val selected: Boolean = false, val run: () -> Unit)

/** The short word of an action, where its name is too long to stand under a picture. */
private val SHORT_WORDS = mapOf(
    "addPage" to "Add page", "goToPage" to "Go to", "pageSetup" to "Paper", "bookmark" to "Bookmark", "contents" to "Contents", "find" to "Find",
    "flashcards" to "Cards", "timer" to "Timer", "record" to "Record", "recordings" to "Listen", "atlas" to "3D", "web" to "Web", "ai" to "AI", "scan" to "Scan",
    "focusMode" to "Focus", "sidePanel" to "Side panel", "split" to "Two notes", "newTab" to "Open", "arrangeTools" to "Tools", "tips" to "Tour", "lockBook" to "Lock",
    "laser" to "Laser", "cover" to "Retype", "picture" to "Picture", "tape" to "Tape", "card" to "Card", "table" to "Table", "maths" to "Maths", "graph" to "Graph", "mindmap" to "Mind map",
    "selectAll" to "All", "lock" to "Lock", "copyAsPicture" to "Copy image", "sharePicture" to "Share", "savePicture" to "Save image", "turnIntoPicture" to "To picture", "show3d" to "3D", "playHere" to "Listen",
    "changeShape" to "Shape", "shapeStyle" to "Lines", "textStyle" to "Text", "style" to "Style", "arrange" to "Arrange", "link" to "Link", "heading" to "Heading", "recolour" to "Colour", "transform" to "Turn",
    "branch" to "Branch", "sibling" to "Beside", "beautify" to "Beautify", "delete" to "Delete", "keep" to "Keep only", "locked" to "Locked", "similarColour" to "Same colour", "similarPen" to "Same pen",
    "showOriginal" to "My ink", "editText" to "Edit text", "copyTo" to "Copy to",
)

internal fun shortWord(id: String, name: String): String = SHORT_WORDS[id] ?: name

internal fun ShellAction.tile(selected: Boolean = false, run: () -> Unit = this.run) =
    IconItem(name, shortWord(id, name), if (id == "newTab") DsIcon.Library else icon ?: DsIcon.More, shortcut, enabled, selected, run)

/** A field of pictures, [columns] in a row. */
@Composable
internal fun IconTiles(items: List<IconItem>, columns: Int) = TileGrid(columns, items.map { item ->
    val tile: @Composable (Modifier) -> Unit = { m -> IconTile(item, m) }
    tile
}, 2.dp)

@Composable
/** The tooltip wraps its button, so the width of the cell goes on a box of its own. */
private fun IconTile(item: IconItem, modifier: Modifier) = Box(modifier, propagateMinConstraints = true) {
    val c = Ds.colors
    val tall = 62.dp
    DsTarget(
        name = item.name, onClick = item.run, enabled = item.enabled, selected = item.selected, select = if (item.selected) DsSelect.Toggle else DsSelect.None,
        shortcut = item.shortcut, shape = DsShape.medium, fillWidth = true, visualHeight = tall, visualMinWidth = 0.dp, touchWidth = 0.dp, touchHeight = tall,
        look = { i -> DsLook(if (i.selected) c.accentSoft else stateColor(Color.Transparent, c.onSurface, i)) },
    ) { i ->
        val ink = when { !i.enabled -> c.disabled(c.onSurface); i.selected -> c.onAccentSoft; else -> c.onSurface }
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DsIconImage(item.icon, ink, Modifier.size(24.dp), solid = item.selected)
            CappedFontScale(1.2f) { Text(item.word, style = DsType.caption, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
        }
    }
}

/** How something works, folded behind a small "i" until it is asked for. Messages and errors use [Explain], which always shows. */
@Composable
internal fun Help(text: String, modifier: Modifier = Modifier) {
    var open by remember(text) { mutableStateOf(false) }
    val c = Ds.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        InfoMark(open) { open = !open }
        if (open) Text(text, style = DsType.caption, color = c.onSurfaceMuted, modifier = Modifier.weight(1f, fill = false).clickable { open = false })
    }
}
