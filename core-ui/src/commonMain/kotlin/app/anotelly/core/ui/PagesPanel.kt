package app.anotelly.core.ui



import app.anotelly.core.ui.design.Words
import androidx.compose.foundation.layout.width

import androidx.compose.foundation.background

import androidx.compose.foundation.Canvas

import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed

import androidx.compose.foundation.layout.fillMaxSize

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.aspectRatio

import androidx.compose.foundation.layout.fillMaxHeight

import androidx.compose.foundation.layout.height

import androidx.compose.foundation.layout.offset

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.alpha

import androidx.compose.ui.input.pointer.pointerInput

import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.size

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.Surface

import app.anotelly.core.ui.design.Text

import androidx.compose.runtime.Composable

import androidx.compose.runtime.getValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.remember

import androidx.compose.runtime.setValue

import androidx.compose.ui.Alignment

import androidx.compose.ui.Modifier

import androidx.compose.ui.semantics.contentDescription

import androidx.compose.ui.semantics.selected

import androidx.compose.ui.semantics.semantics

import androidx.compose.ui.unit.dp

import app.anotelly.core.model.PageInfo

import app.anotelly.core.model.Template

import app.anotelly.core.model.newId

import app.anotelly.core.model.oplog.MetaKeys

import app.anotelly.core.model.oplog.Operation

import app.anotelly.core.model.oplog.HistoryKind



// ---- Page editing (UI thread) ----



/**

 * Adds a page after [afterIndex] (default: at the end) with the notebook's default template.

 * Next to a PDF page it takes that page's size. Returns the new page's index.

 */

fun EditorState.addPage(afterIndex: Int = pages.size - 1, template: Template? = null): Int {

    val ref = pages.getOrNull(afterIndex)

    val size = state.meta.pageSize

    val tpl = template ?: state.meta.defaultTemplate

    val page = PageInfo(

        id = newId(),

        template = tpl,

        background = if (tpl == Template.Custom) state.meta.defaultBackground else null,

        width = if (ref != null && ref.pdfPageIndex != null) ref.width else size.width,

        height = if (ref != null && ref.pdfPageIndex != null) ref.height else size.height,

    )

    val index = (afterIndex + 1).coerceIn(0, pages.size)

    perform(listOf(Operation.AddPage(page, index)), HistoryKind.Page, "Add page")

    return index

}



/**

 * Copies [pages] of [source] (another notebook, or this one) into this notebook after

 * [afterIndex], with their ink, page elements and the images they use, as one undo step.

 * The platform appends PDF backgrounds before passing the first new index in pdfStart.
 * Returns the index of the first new page.

 */

fun EditorState.insertPages(source: app.anotelly.core.model.NotebookState, pages: List<PageInfo>, afterIndex: Int, pdfStart: Int? = null): Int {
    var nextPdf = pdfStart ?: 0
    val ops = ArrayList<Operation>()

    val start = (afterIndex + 1).coerceIn(0, this.pages.size)

    val transfer = AssetTransfer(state,source::asset)
    pages.forEachIndexed { k, src ->

        val fromPdf = src.pdfPageIndex != null && source !== state

        val copy = src.copy(

            id = newId(),

            background = transfer.id(src.background),
            pdfPageIndex = if (fromPdf && pdfStart != null) nextPdf++ else if (fromPdf) null else src.pdfPageIndex,
            template = if (fromPdf && pdfStart == null) Template.Blank else src.template,
        )

        ops += Operation.AddPage(copy, start + k)

        val strokeIds = source.strokes(src.id).associate { it.id to newId() }

        for (st in source.strokes(src.id)) ops += Operation.AddStroke(copy.id, st.copy(id = strokeIds.getValue(st.id)))

        for (e in source.elements(src.id)) {

            ops += Operation.PutElement(copy.id, transfer.remap(e).copy(id = newId(), strokeIds = e.strokeIds?.mapNotNull { strokeIds[it] }))
        }

    }

    val assets = transfer.operations
    perform(assets + ops, HistoryKind.Page, if (pages.size == 1) (if (source === state) "Duplicate page" else "Insert page") else "Insert ${pages.size} pages")

    return start

}



/** Adds a copy of [pageId] right after it. Returns the copy's index. */

fun EditorState.duplicatePage(pageId: String): Int {

    val page = state.page(pageId) ?: return -1

    return insertPages(state, listOf(page), state.pageIndex(pageId))

}



/** Deletes a page; the last page cannot be deleted. */

fun EditorState.deletePage(pageId: String): Boolean {

    if (pages.size <= 1) return false

    return perform(listOf(Operation.DeletePage(pageId))).isNotEmpty()

}



fun EditorState.movePage(pageId: String, toIndex: Int) {

    perform(listOf(Operation.MovePage(pageId, toIndex.coerceIn(0, pages.size - 1))))

}



fun EditorState.setPageTemplate(pageId: String, template: Template) {

    perform(listOf(Operation.SetPageTemplate(pageId, template)))

}



/**

 * Stores [image] in the notebook and makes it the paper of [pageId]; with [forNewPages], new

 * pages get it too. One undo step (the stored image itself stays).

 */

fun EditorState.setCustomPaper(pageId: String, image: PickedImage, forNewPages: Boolean) {

    val asset = assetFor(image)
    if (!fits(pageId,listOf(asset),paper = true)) return
    val ops = mutableListOf<Operation>(Operation.PutAsset(asset), Operation.SetPageTemplate(pageId, Template.Custom, asset.id))

    if (forNewPages) {

        ops += Operation.EditMeta(MetaKeys.DEFAULT_BACKGROUND, asset.id)

        ops += Operation.EditMeta(MetaKeys.DEFAULT_TEMPLATE, Template.Custom.id)

    }

    perform(ops)

}



fun EditorState.setDefaultTemplate(template: Template) {

    perform(listOf(Operation.EditMeta(MetaKeys.DEFAULT_TEMPLATE, template.id)))

}



/**

 * Every page as a thumbnail. Long-press and drag reorders (all the selected pages when a selected one is dragged);

 * [onPage] is a tap on a page. Used by the Pages dialog and the new layout's Pages sheet.

 */

@Composable

internal fun PagesGrid(

    editor: EditorState,

    selecting: Boolean,

    selected: Set<String>,

    modifier: Modifier = Modifier,

    state: androidx.compose.foundation.lazy.grid.LazyGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(maxOf(0, editor.viewport.currentPage - 3)),

    cellMin: androidx.compose.ui.unit.Dp = 112.dp,

    /** One row that scrolls sideways (the Desk's drawer), with [trailing] after the last page. It must be given a height. */

    row: Boolean = false,

    trailing: (@Composable () -> Unit)? = null,

    onPage: (index: Int, page: PageInfo) -> Unit,

) {

    @Suppress("UNUSED_EXPRESSION") editor.version

    val grid = state

    val current = editor.viewport.currentPage

    val painter = rememberElementPainter(editor)

    val paper = LocalPaperColors.current

    // The pointer handler is set up once, so it reads the latest selection through these.

    val selectingNow by androidx.compose.runtime.rememberUpdatedState(selecting)

    val selectedNow by androidx.compose.runtime.rememberUpdatedState(selected)



    // Drag state: which pages move, where the pointer is, which cell it is over.

    var dragIds by remember { mutableStateOf<List<String>>(emptyList()) }

    var dragPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

    var dropIndex by remember { mutableStateOf(-1) }



    Box(

        modifier.pointerInput(editor) {

            detectDragGesturesAfterLongPress(

                onDragStart = { pos ->

                    val item = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.contains(pos) } ?: return@detectDragGesturesAfterLongPress

                    val id = editor.pages.getOrNull(item.index)?.id ?: return@detectDragGesturesAfterLongPress

                    dragIds = if (selectingNow && id in selectedNow) editor.pagesInOrder(selectedNow).map { it.id } else listOf(id)

                    dragPos = pos

                    dropIndex = item.index

                },

                onDrag = { change, delta ->

                    change.consume()

                    dragPos = change.position

                    val cells = grid.layoutInfo.visibleItemsInfo

                    // Scroll while the pointer is near the top or bottom edge.

                    val edge = 48f

                    val along = if (row) change.position.x else change.position.y

                    val length = if (row) grid.layoutInfo.viewportSize.width else grid.layoutInfo.viewportSize.height

                    if (along < edge) grid.dispatchRawDelta(-18f)

                    else if (along > length - edge) grid.dispatchRawDelta(18f)

                    val rects = cells.map { GridReorder.Cell(it.offset.x.toFloat(), it.offset.y.toFloat(), (it.offset.x + it.size.width).toFloat(), (it.offset.y + it.size.height).toFloat()) }

                    val k = GridReorder.cellAt(rects, change.position.x, change.position.y)

                    if (k >= 0 && cells[k].index < editor.pages.size) dropIndex = cells[k].index

                },

                onDragEnd = {

                    if (dragIds.isNotEmpty() && dropIndex >= 0) editor.movePagesTo(dragIds, dropIndex)

                    dragIds = emptyList(); dropIndex = -1

                },

                onDragCancel = { dragIds = emptyList(); dropIndex = -1 },

            )

        },

    ) {

        val cells: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit = {

            gridItemsIndexed(editor.pages, key = { _, p -> p.id }) { i, page ->

                Box(if (row) Modifier.width(cellMin) else Modifier) {

                    PageCell(

                        editor, painter, paper, page, i,

                        isCurrent = i == current,

                        selecting = selecting,

                        isSelected = page.id in selected,

                        isDragged = page.id in dragIds,

                        isDrop = dragIds.isNotEmpty() && i == dropIndex && page.id !in dragIds,

                        drawer = row,

                        onClick = { onPage(i, page) },

                    )

                }

            }

            if (trailing != null) item(key = "trailing") { Box(Modifier.width(cellMin)) { trailing() } }

        }

        if (row) androidx.compose.foundation.lazy.grid.LazyHorizontalGrid(

            rows = androidx.compose.foundation.lazy.grid.GridCells.Fixed(1),

            state = grid,

            horizontalArrangement = Arrangement.spacedBy(16.dp),

            contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),

            content = cells,

        ) else androidx.compose.foundation.lazy.grid.LazyVerticalGrid(

            columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(cellMin),

            state = grid,

            horizontalArrangement = Arrangement.spacedBy(10.dp),

            verticalArrangement = Arrangement.spacedBy(10.dp),

            contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),

            content = cells,

        )

        // The page being dragged follows the pointer.

        if (dragIds.isNotEmpty()) {

            Surface(

                shape = RoundedCornerShape(6.dp), tonalElevation = 8.dp, shadowElevation = 6.dp,

                color = MaterialTheme.colorScheme.primaryContainer,

                modifier = Modifier.offset { androidx.compose.ui.unit.IntOffset(dragPos.x.toInt() - 30, dragPos.y.toInt() - 30) },

            ) {

                Text(

                    if (dragIds.size == 1) "Page ${editor.state.pageIndex(dragIds[0]) + 1}" else "${dragIds.size} pages",

                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),

                    style = MaterialTheme.typography.labelLarge,

                )

            }

        }

    }

}



private fun androidx.compose.foundation.lazy.grid.LazyGridItemInfo.contains(p: androidx.compose.ui.geometry.Offset): Boolean =

    p.x >= offset.x && p.x <= offset.x + size.width && p.y >= offset.y && p.y <= offset.y + size.height



/** One thumbnail with its number and badges. */

@Composable

private fun PageCell(

    editor: EditorState,

    painter: ElementPainter,

    paper: PaperColors,

    page: PageInfo,

    index: Int,

    isCurrent: Boolean,

    selecting: Boolean,

    isSelected: Boolean,

    isDragged: Boolean,

    isDrop: Boolean,

    /** The Desk's drawer: a bookmarked page wears its ribbon and the page in view says so. */

    drawer: Boolean = false,

    onClick: () -> Unit,

) {

    val border = when {

        isDrop -> MaterialTheme.colorScheme.tertiary

        isSelected || isCurrent -> MaterialTheme.colorScheme.primary

        else -> MaterialTheme.colorScheme.outlineVariant

    }

    Column(

        Modifier.clickable(onClick = onClick).alpha(if (isDragged) 0.4f else 1f)

            .semantics(mergeDescendants = true) { contentDescription = Words.say("Page ${index + 1}"); if (selecting) selected = isSelected },

        horizontalAlignment = Alignment.CenterHorizontally,

    ) {

        // A fixed-size slot, so wide and tall pages line up; the page fits inside it.

        Box(Modifier.fillMaxWidth().height(136.dp), contentAlignment = Alignment.Center) {

            val aspect = (page.width / page.height).coerceIn(0.2f, 5f)

            val m = if (aspect >= 1f) Modifier.fillMaxWidth().aspectRatio(aspect) else Modifier.fillMaxHeight().aspectRatio(aspect)

            Surface(

                shape = RoundedCornerShape(3.dp), color = paper.paper,

                border = androidx.compose.foundation.BorderStroke(if (isSelected || isCurrent || isDrop) 3.dp else 1.dp, border),

                modifier = m,

            ) {

                var wide by remember { androidx.compose.runtime.mutableIntStateOf(0) }
                val ink = rememberPageSketch(editor, page, wide)
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize().onSizeChanged { wide = it.width }) {
                    @Suppress("UNUSED_EXPRESSION") editor.version // redraw when a PDF page arrives
                    PageThumbnail.draw(this, editor, painter, paper, page, size.width / page.width, ink)
                }

            }

            if (drawer && editor.isBookmarked(page.id)) Box(

                Modifier.align(Alignment.TopEnd).padding(end = 10.dp).size(width = 12.dp, height = 26.dp).background(BOOKMARK_RED, RibbonShape),

            )

            if (selecting) {

                androidx.compose.material3.Checkbox(isSelected, { onClick() }, modifier = Modifier.align(Alignment.TopStart))

            }

        }

        Text(

            buildString {

                if (drawer && isCurrent) append("p${index + 1}, you are here") else append(index + 1)

                if (page.pdfPageIndex != null) append(" · PDF")

            },

            style = MaterialTheme.typography.labelMedium,

            maxLines = 1,

            softWrap = false,

            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,

        )

    }

}



private val BOOKMARK_RED = androidx.compose.ui.graphics.Color(0xFFC0392B)



/** A bookmark's ribbon: a bar with a notch cut out of its foot. */

private val RibbonShape = androidx.compose.foundation.shape.GenericShape { size, _ ->

    lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(size.width / 2, size.height * 0.78f); lineTo(0f, size.height); close()

}



/** Cheap drawing of a page for the grid: PDF page, paper pattern, elements and a sketch of the ink. */

object PageThumbnail {

    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, editor: EditorState, painter: ElementPainter, paper: PaperColors, page: PageInfo, scale: Float, ink: androidx.compose.ui.graphics.ImageBitmap?) = with(scope) {

        page.pdfPageIndex?.let { pdf ->

            val dst = androidx.compose.ui.unit.IntSize((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1))

            editor.pdfThumbnail?.invoke(pdf, dst.width.toFloat())?.let { drawImage(it, dstSize = dst, filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium) }

        }

        drawPageBackground(editor, painter, page, 0f, 0f, scale, paper.forPage(page))

        drawPageElements(editor, painter, page.id, 0f, 0f, scale, ElementLayer.Below)

        ink?.let { drawImage(it, dstSize = androidx.compose.ui.unit.IntSize((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1))) }

        drawPageElements(editor, painter, page.id, 0f, 0f, scale, ElementLayer.Above)

    }
}
