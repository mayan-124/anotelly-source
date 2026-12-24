package app.anotelly.core.ui

import app.anotelly.core.model.Asset
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Stroke
import app.anotelly.core.model.newId
import app.anotelly.core.model.oplog.HistoryKind
import app.anotelly.core.model.oplog.Operation
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * What the platforms draw for "selection as a picture": only the selected ink and elements of one page,
 * over [area] (page units), [widthPx] x [heightPx] pixels, through the same renderers the exports use.
 * Tape and hidden areas are never drawn. [background]: Transparent draws no paper; White a white sheet;
 * Paper the page's own template.
 */
class SelectionPictureRequest internal constructor(
    val page: PageInfo,
    val strokes: List<Stroke>,
    val elements: List<PageElement>,
    val asset: (String) -> ByteArray?,
    val area: Rect,
    val scale: Float,
    val widthPx: Int,
    val heightPx: Int,
    val background: PictureBackground,
    private val target: SelectionPictureTarget,
) {
    internal fun stillTargets(editor: EditorState, selection: Selection): Boolean =
        editor.state.page(page.id) == page && target.matches(editor, selection)
}

/** Freeze what an asynchronous conversion is allowed to remove, not just the IDs it renders. */
internal class SelectionPictureTarget(
    private val editor: EditorState,
    private val selection: Selection,
    private val inkRevision: Long,
    private val elements: List<PageElement>,
    private val assets: Map<String, Asset?>,
) {
    fun matches(current: EditorState, live: Selection): Boolean =
        current === editor && live.pageId == selection.pageId &&
            live.strokeIds == selection.strokeIds && live.elementIds == selection.elementIds &&
            live.splits == selection.splits &&
            current.state.strokeRevision(live.pageId) == inkRevision &&
            elements.all { current.state.element(live.pageId, it.id) == it } &&
            assets.all { (id, saved) -> current.state.asset(id) === saved }
}

/** Size rules of a selection picture. */
object SelectionPictureSize {
    /** Longest side in pixels, as for every picture on a page. */
    const val MAX_SIDE = 4096
    /** Space kept round the selection, in page units. */
    const val MARGIN = 8f

    /** The scale (pixels per page unit) for [area] when [wanted] times the page's units is asked, never past [MAX_SIDE]. */
    fun scaleFor(area: Rect, wanted: Int): Float = min(wanted.toFloat(), MAX_SIDE / max(max(area.width, area.height), 1f))

    fun widthPx(area: Rect, scale: Float) = max(1, ceil(area.width * scale).toInt())
    fun heightPx(area: Rect, scale: Float) = max(1, ceil(area.height * scale).toInt())

    /** Decoded bytes of a picture of [area] at [scale]: width x height x 4, as the page limit counts. */
    fun decodedBytes(area: Rect, scale: Float): Long = 4L * widthPx(area, scale) * heightPx(area, scale)
}

const val PICTURE_ROOM_MESSAGE = "Not enough room for a picture on this page. A page holds up to 64 MiB of pictures. Remove a picture, or use Copy as picture instead."
const val PICTURE_NOTHING_MESSAGE = "Nothing to turn into a picture."
private const val PICTURE_STALE_MESSAGE = "The selection changed. Nothing was replaced."

/** The strokes and elements of the selection as drawn (cut strokes only their selected pieces; hidden ink under converted text left to its element). */
private fun EditorState.pictureParts(s: Selection): Pair<List<Stroke>, List<PageElement>> {
    val strokes = selectedStrokes(s)
    val elements = s.elementIds.mapNotNull { state.element(s.pageId, it) }
        .filter { it.type != app.anotelly.core.model.ElementKind.Tape && it.type != app.anotelly.core.model.ElementKind.Mask && it.type != app.anotelly.core.model.ElementKind.Bookmark && it.type != app.anotelly.core.model.ElementKind.InkHeading }
    return app.anotelly.core.model.PaintOrder.of(strokes) to elements
}

/** The area a picture of the selection covers: its bounds plus the margin, inside the page. Null for nothing to draw. */
fun EditorState.selectionPictureArea(): Rect? {
    val s = liveSelection() ?: return null
    val page = state.page(s.pageId) ?: return null
    val (strokes, elements) = pictureParts(s)
    if (strokes.isEmpty() && elements.isEmpty()) return null
    val b = app.anotelly.core.model.union(strokes.map { it.bounds() } + elements.map { it.bounds }) ?: return null
    val m = b.inflate(SelectionPictureSize.MARGIN)
    val area = Rect(max(m.left, 0f), max(m.top, 0f), min(m.right, page.width), min(m.bottom, page.height))
    return area.takeIf { it.width > 0f && it.height > 0f }
}

/** The request for a picture at [wanted] times the page's units (the saved option when null), or null for nothing to draw. */
fun EditorState.selectionPictureRequest(wanted: Int? = null): SelectionPictureRequest? {
    val s = liveSelection() ?: return null
    val page = state.page(s.pageId) ?: return null
    val area = selectionPictureArea() ?: return null
    val (strokes, elements) = pictureParts(s)
    val prefs = tools.selectPrefs
    val scale = SelectionPictureSize.scaleFor(area, wanted ?: prefs.pictureScale)
    // The platform may render on a worker. Resolve asset references on the editor thread.
    val assetIds = elements.flatMap { listOfNotNull(it.assetId, it.outlineAsset) }.toMutableSet()
    if (prefs.pictureBackground == PictureBackground.Paper) page.background?.let { assetIds += it }
    val assets = assetIds.associateWith { state.asset(it) }
    val target = SelectionPictureTarget(
        this, s, state.strokeRevision(page.id), s.elementIds.mapNotNull { state.element(page.id, it) }, assets,
    )
    return SelectionPictureRequest(
        page, strokes, elements, { id -> assets[id]?.bytes }, area, scale,
        SelectionPictureSize.widthPx(area, scale), SelectionPictureSize.heightPx(area, scale), prefs.pictureBackground, target,
    )
}

/** A picture of the whole [page] on its paper, [longest] pixels on its longer side. */
internal fun EditorState.pagePictureRequest(page: PageInfo, longest: Float): SelectionPictureRequest {
    val strokes = app.anotelly.core.model.PaintOrder.of(state.visibleStrokes(page.id)); val elements = state.elements(page.id).filter { it.type != app.anotelly.core.model.ElementKind.Bookmark && it.type != app.anotelly.core.model.ElementKind.InkHeading }
    val area = Rect(0f, 0f, page.width, page.height); val scale = min(longest / max(page.width, page.height), 3f)
    val assets = (elements.flatMap { listOfNotNull(it.assetId, it.outlineAsset) } + listOfNotNull(page.background)).toSet().associateWith { state.asset(it) }
    return SelectionPictureRequest(page, strokes, elements, { id -> assets[id]?.bytes }, area, scale, SelectionPictureSize.widthPx(area, scale), SelectionPictureSize.heightPx(area, scale), PictureBackground.White,
        SelectionPictureTarget(this, Selection(page.id, emptySet(), emptySet()), state.strokeRevision(page.id), emptyList(), assets))
}

/** Decoded picture bytes the page holds once the selected elements are gone. */
private fun EditorState.usageWithout(s: Selection): Long {
    val keep = elements(s.pageId).filter { it.id !in s.elementIds }.mapNotNull { it.assetId }.toMutableSet()
    state.page(s.pageId)?.background?.let { keep += it }
    return keep.sumOf { state.asset(it)?.let { a -> pictureBytes(a.bytes) } ?: 0L }
}

/** The largest scale not above the chosen one (down to 1x) whose picture fits the page's 64 MiB, or null when even 1x does not. */
fun EditorState.fittingPictureScale(): Int? {
    val s = liveSelection() ?: return null
    val area = selectionPictureArea() ?: return null
    val used = usageWithout(s)
    for (wanted in tools.selectPrefs.pictureScale downTo 1) {
        if (used + SelectionPictureSize.decodedBytes(area, SelectionPictureSize.scaleFor(area, wanted)) <= PAGE_PICTURE_BYTES) return wanted
    }
    return null
}

/**
 * Replaces the selection with one picture element holding [png] over [request]'s area, as one undo step.
 * Returns an existing refusal message without changing anything if the request is stale or too large.
 */
private fun EditorState.applyPictureOf(request: SelectionPictureRequest, png: ByteArray): String? {
    val s = liveSelection() ?: return PICTURE_STALE_MESSAGE
    if (!request.stillTargets(this, s)) return PICTURE_STALE_MESSAGE
    // Other pictures may have been added while the worker was rendering this selection.
    val decoded = maxOf(pictureBytes(png), 4L * request.widthPx * request.heightPx)
    if (usageWithout(s) + decoded > PAGE_PICTURE_BYTES) return PICTURE_ROOM_MESSAGE
    val hidden = s.elementIds.mapNotNull { state.element(s.pageId, it) }.flatMap { coveredBy(s.pageId, it) }
    val asset = Asset(newId(), "image/png", png)
    val area = request.area
    val e = PageElement(newId(), "image", area.left, area.top, area.width, area.height, assetId = asset.id)
    val ops = ArrayList<Operation>()
    ops += Operation.PutAsset(asset)
    ops += splitOps(s)
    ops += (s.strokeIds + hidden.map { it.id }).map { Operation.EraseStroke(s.pageId, it) }
    ops += s.elementIds.map { Operation.RemoveElement(s.pageId, it) }
    ops += Operation.PutElement(s.pageId, e)
    perform(ops, HistoryKind.Object, "Turn into picture")
    selection = Selection(s.pageId, emptySet(), setOf(e.id))
    return null
}

/**
 * Turns the selection into one picture with [render]. Returns null when it worked, or the message to show.
 * It refuses before changing anything when there is nothing to draw or the page has no room for even a 1x picture.
 */
fun EditorState.turnIntoPicture(render: (SelectionPictureRequest) -> ByteArray?): String? {
    if (liveSelection() == null || selectionPictureArea() == null) return PICTURE_NOTHING_MESSAGE
    val scale = fittingPictureScale() ?: return PICTURE_ROOM_MESSAGE
    val req = selectionPictureRequest(scale) ?: return PICTURE_NOTHING_MESSAGE
    val png = render(req) ?: return "The picture could not be made."
    return applyPictureOf(req, png)
}

/** What "selection as a picture" does with the picture. */
enum class PictureOut(val label: String) {
    Copy("Copy as picture"), Share("Share"), Save("Save picture"), Turn("Turn into picture")
}

/**
 * Makes the picture off the UI thread (cancellable, with a progress line) and hands it on. The refusals
 * of "Turn into picture" are shown before any work starts.
 */
fun EditorState.pictureAction(out: PictureOut) {
    val app = searchApp ?: return
    val c = app.capture
    val render = c.renderSelection ?: run { app.message = "Pictures of a selection are not available here."; return }
    if (out == PictureOut.Share && c.sharePicture == null || out == PictureOut.Save && c.savePicture == null || out == PictureOut.Copy && c.copyImage == null) {
        app.message = "${out.label} is not available here."; return
    }
    if (liveSelection() == null || selectionPictureArea() == null) { app.message = PICTURE_NOTHING_MESSAGE; return }
    val scale = if (out == PictureOut.Turn) fittingPictureScale() ?: run { app.message = PICTURE_ROOM_MESSAGE; return } else null
    val req = selectionPictureRequest(scale) ?: run { app.message = PICTURE_NOTHING_MESSAGE; return }
    val editor = this
    c.run("Making picture") {
        val png = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { render(req) }
        if (png == null) { app.message = "The picture could not be made."; return@run }
        when (out) {
            PictureOut.Copy -> { copyImage?.invoke(Asset(newId(), "image/png", png)); app.message = "Copied as a picture" }
            PictureOut.Share -> sharePicture?.invoke(png, "selection.png")
            PictureOut.Save -> savePicture?.invoke(png, "selection.png")
            PictureOut.Turn -> {
                val refusal = if (app.editor === editor) editor.applyPictureOf(req, png) else PICTURE_STALE_MESSAGE
                if (refusal != null) app.message = refusal
            }
        }
    }
}
