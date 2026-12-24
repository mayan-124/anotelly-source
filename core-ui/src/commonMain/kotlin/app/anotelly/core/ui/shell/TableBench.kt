package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenuItem
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.BrushCatalog
import app.anotelly.core.model.DrawnElement
import app.anotelly.core.model.ElementKind
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.TableData
import app.anotelly.core.model.math.CellRef
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** Makes or changes a table (docs/features/tables-and-maths.md). Nothing on the page changes until Done; then it is one undo step. */
@Composable
internal fun TableBench(ctx: ShellContext, bench: Bench.Table, close: () -> Unit) {
    val editor = ctx.editor
    val measurer = rememberTextMeasurer()
    val painter = remember(measurer) { ElementPainter(measurer, null) }
    val old = bench.on?.second
    var table by remember { mutableStateOf(old?.let(TableData::of)) }
    var colour by remember { mutableStateOf(old?.color ?: 0xFF2F3E9E.toInt()) }
    var size by remember { mutableStateOf(old?.fontSize ?: 12f) }
    val t = table
    if (t == null) { SizePick(ctx, close) { table = it }; return }
    fun done() {
        val pageW = bench.on?.let { editor.state.page(it.first)?.width } ?: editor.placement()?.let { editor.state.page(it.id)?.width } ?: 595f
        val (fit, w, h) = DrawnElement.fitted(t, size, pageW - 48f, painter.measure)
        if (bench.on == null) editor.placeNew(ElementKind.Table, w, h) { it.copy(text = fit.encode(), color = colour, fontSize = size * it.w / w) }
        else {
            val (page, e) = bench.on
            // The same shape keeps the size it was given by hand; more cells or longer words make it grow.
            val was = TableData.of(e)
            val keep = was != null && was.rows == t.rows && was.cols == t.cols && e.w >= w - 1 && e.h >= h - 1
            val next = if (keep) e.copy(text = t.copy(widths = was!!.widths, heights = was.heights).encode()) else e.copy(text = fit.encode(), w = w, h = h)
            editor.perform(listOf(Operation.PutElement(page, next.copy(color = colour, fontSize = size))))
        }
        close()
    }
    val clip = LocalClipboardManager.current
    BenchFrame("Table", close, action = if (old == null) "Insert" else "Done", onAction = ::done, extra = {
        var menu by remember { mutableStateOf(false) }
        Box {
            DsIconButton(DsIcon.MoreHorizontal, { menu = true }, name = "More table actions")
            LayerMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Copy as spreadsheet cells") }, { menu = false; clip.setText(AnnotatedString(t.toText())); ctx.app.message = "Table copied." })
                DropdownMenuItem({ Text("Copy as CSV") }, { menu = false; clip.setText(AnnotatedString(t.toText(','))); ctx.app.message = "Table copied as CSV." })
                DropdownMenuItem({ Text("Replace with copied cells") }, { menu = false; clip.getText()?.text?.let(TableData::parse)?.let { table = it.copy(header = t.header, side = t.side, banded = t.banded) } ?: run { ctx.app.message = "No cells are copied." } })
            }
        }
    }) {
        var at by remember { mutableStateOf<CellRef?>(null) }
        val c = Ds.colors
        // The cell in hand, in full: long words and formulas do not fit the grid.
        val here = at?.takeIf { it.row < t.rows && it.col < t.cols }
        Row(Modifier.fillMaxWidth().padding(bottom = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            Text(here?.toString() ?: "–", style = DsType.bodyStrong, color = c.onSurfaceMuted, modifier = Modifier.width(40.dp))
            ShellField(here?.let { t.cell(it.row, it.col) }.orEmpty(), { v -> here?.let { table = t.with(it.row, it.col, v) } }, "Cell text or a formula like =SUM(B2:B5)", ctx.shell, Modifier.weight(1f))
        }
        Grid(ctx, t, here, { at = it }) { table = it }
        TableLook(t, colour, size, { table = it }, { colour = it }, { size = it })
    }
}

@Composable
private fun SizePick(ctx: ShellContext, close: () -> Unit, pick: (TableData) -> Unit) = BenchFrame("New table", close, wide = 420.dp, tall = 560.dp) {
    var over by remember { mutableStateOf(3 to 3) }
    val c = Ds.colors
    val clip = LocalClipboardManager.current
    Text("${over.first} rows, ${over.second} columns", style = DsType.section, color = c.onSurface)
    Spacer(Modifier.height(DsSpace.sm))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (r in 1..8) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (k in 1..8) {
                val on = r <= over.first && k <= over.second
                Box(
                    Modifier.weight(1f).height(36.dp).background(if (on) c.accentSoft else c.surfaceSunken, DsShape.small).border(1.dp, if (on) c.accent else c.outline, DsShape.small)
                        .semantics { contentDescription = Words.say("$r by $k") }.clickable { if (over == r to k) pick(TableData.empty(r, k)) else over = r to k },
                )
            }
        }
    }
    Spacer(Modifier.height(DsSpace.md))
    DsButton("Make table", { pick(TableData.empty(over.first, over.second)) }, kind = DsButtonKind.Primary, modifier = Modifier.fillMaxWidth())
    DsButton("Use copied cells or CSV", { clip.getText()?.text?.let(TableData::parse)?.let(pick) ?: run { ctx.app.message = "Copy cells from a spreadsheet first." } }, kind = DsButtonKind.Quiet, modifier = Modifier.fillMaxWidth())
}

private val CELL = 132.dp
private val SIDE = 48.dp

@Composable
private fun ColumnScope.Grid(ctx: ShellContext, t: TableData, at: CellRef?, onAt: (CellRef) -> Unit, change: (TableData) -> Unit) {
    val c = Ds.colors
    val shown = remember(t) { t.values() }
    val across = rememberScrollState()
    Column(Modifier.weight(1f).fillMaxWidth().border(1.dp, c.outline, DsShape.small)) {
        Row(Modifier.horizontalScroll(across)) {
            Spacer(Modifier.width(SIDE))
            for (k in 0 until t.cols) Handle(CellRef.columnName(k), "Column ${CellRef.columnName(k)}", Modifier.width(CELL)) { shut ->
                fun item(label: String, enabled: Boolean = true, run: () -> TableData) = Triple(label, enabled, run)
                for ((label, enabled, run) in listOf(
                    item("Sort A to Z") { t.sorted(k, false) }, item("Sort Z to A") { t.sorted(k, true) },
                    item("Add column before", t.cols < TableData.MAX_COLS) { t.addCol(k) }, item("Add column after", t.cols < TableData.MAX_COLS) { t.addCol(k + 1) },
                    item("Move left", k > 0) { t.moveCol(k, k - 1) }, item("Move right", k < t.cols - 1) { t.moveCol(k, k + 1) },
                    item("Align left") { t.align(k, "start") }, item("Align centre") { t.align(k, "center") }, item("Align right") { t.align(k, "end") },
                    item("Delete column", t.cols > 1) { t.removeCol(k) },
                )) DropdownMenuItem({ Text(label) }, { shut(); change(run()) }, enabled = enabled)
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(t.cells) { r, row ->
                Row(Modifier.horizontalScroll(across)) {
                    Handle("${r + 1}", "Row ${r + 1}", Modifier.width(SIDE)) { shut ->
                        DropdownMenuItem({ Text("Add row above") }, { shut(); change(t.addRow(r)) }, enabled = t.rows < TableData.MAX_ROWS)
                        DropdownMenuItem({ Text("Add row below") }, { shut(); change(t.addRow(r + 1)) }, enabled = t.rows < TableData.MAX_ROWS)
                        DropdownMenuItem({ Text("Move up") }, { shut(); change(t.moveRow(r, r - 1)) }, enabled = r > 0)
                        DropdownMenuItem({ Text("Move down") }, { shut(); change(t.moveRow(r, r + 1)) }, enabled = r < t.rows - 1)
                        DropdownMenuItem({ Text("Delete row") }, { shut(); change(t.removeRow(r)) }, enabled = t.rows > 1)
                    }
                    for (k in row.indices) {
                        val here = at == CellRef(r, k)
                        val head = t.header && r == 0 || t.side && k == 0
                        val formula = row[k].startsWith("=")
                        val bad = formula && shown[r][k].startsWith("! ")
                        var focused by remember { mutableStateOf(false) }
                        BasicTextField(
                            // A formula shows its result until it is being edited.
                            if (formula && !focused) shown[r][k] else row[k], { change(t.with(r, k, it)) }, singleLine = true, cursorBrush = SolidColor(c.accent),
                            textStyle = (if (head) DsType.bodyStrong else DsType.body).copy(color = if (bad && !focused) c.danger else c.onSurface, textAlign = when (t.aligns.getOrNull(k)) { "center" -> TextAlign.Center; "end" -> TextAlign.End; else -> TextAlign.Start }),
                            modifier = Modifier.width(CELL).height(44.dp).background(if (head) c.accentSoft else if (here) c.surfaceSunken else Color.Transparent)
                                .border(if (here) 2.dp else 0.5.dp, if (here) c.accent else c.outline).tracksTyping(ctx.shell).onFocusChanged { focused = it.isFocused; if (it.isFocused) onAt(CellRef(r, k)) }
                                .semantics { contentDescription = Words.say("Cell ${CellRef(r, k)}") },
                            decorationBox = { inner -> Box(Modifier.fillMaxSize().padding(horizontal = DsSpace.sm), contentAlignment = Alignment.CenterStart) { inner() } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Handle(text: String, name: String, modifier: Modifier, menu: @Composable (shut: () -> Unit) -> Unit) {
    val c = Ds.colors
    var open by remember { mutableStateOf(false) }
    Box(modifier.height(44.dp).background(c.surfaceSunken).border(0.5.dp, c.outline).clickable { open = true }.semantics { contentDescription = Words.say(name) }, contentAlignment = Alignment.Center) {
        Text(text, style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1, overflow = TextOverflow.Clip)
        LayerMenu(open, { open = false }) { menu { open = false } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TableLook(t: TableData, colour: Int, size: Float, change: (TableData) -> Unit, onColour: (Int) -> Unit, onSize: (Float) -> Unit) = FlowRow(
    Modifier.fillMaxWidth().padding(vertical = DsSpace.sm), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.xs), itemVerticalAlignment = Alignment.CenterVertically,
) {
    DsButton("Row", { change(t.addRow(t.rows)) }, icon = DsIcon.Add, enabled = t.rows < TableData.MAX_ROWS)
    DsButton("Column", { change(t.addCol(t.cols)) }, icon = DsIcon.Add, enabled = t.cols < TableData.MAX_COLS)
    DsChip("Header row", t.header, { change(t.copy(header = !t.header)) })
    DsChip("Header column", t.side, { change(t.copy(side = !t.side)) })
    DsChip("Bands", t.banded, { change(t.copy(banded = !t.banded)) })
    for ((s, label) in listOf(10f to "Small", 12f to "Normal", 15f to "Large")) DsChip(label, size == s, { onSize(s) }, checkMark = false)
    Row { for (argb in listOf(0xFF2F3E9E.toInt()) + BrushCatalog.colors.take(6)) DsColorSwatch(argb, colour == argb, { onColour(argb) }, dot = true, touchWidth = 36.dp, touchHeight = 40.dp) }
}
