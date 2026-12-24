package app.anotelly.core.ui

import app.anotelly.core.ui.design.ConfirmButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.CoverLook
import app.anotelly.core.model.CoverStyle
import app.anotelly.core.storage.NotebookSummary
import app.anotelly.core.ui.design.*

/** Colours a cover can have, with their names. The first six are the ones a notebook gets by itself. */
internal val COVER_COLOURS: List<Pair<String, Int>> = listOf(
    "Teal" to 0x1B6B66, "Blue" to 0x2C4596, "Rust" to 0xBF5636, "Violet" to 0x6A4A9C, "Forest" to 0x2F6B45, "Wine" to 0x7C2743,
    "Sky" to 0x2F7BA6, "Rose" to 0xBE5273, "Mustard" to 0xB8861F, "Tan" to 0x96693F, "Slate" to 0x46535F, "Black" to 0x25272E,
)

private const val OWN_COLOURS = 6
private val ART = listOf(CoverStyle.Hills, CoverStyle.Arches, CoverStyle.Leaves, CoverStyle.Orbit)

/** The cover of a notebook nobody chose one for: artwork and a colour picked from its id, so it never changes. */
internal fun defaultLook(id: String): CoverLook {
    // Spread the hash: ids that differ in one letter should not come out as neighbours.
    val h = (id.hashCode() * -0x61c88647).ushr(8)
    return CoverLook(ART[h % ART.size], COVER_COLOURS[h / ART.size % OWN_COLOURS].second)
}

internal fun lookOf(nb: NotebookSummary): CoverLook = CoverLook.decode(nb.cover) ?: defaultLook(nb.id)

internal val CoverLook.cloth: Color get() = Color(0xFF000000.toInt() or rgb)

private val boardShape = RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 7.dp, bottomEnd = 7.dp)

/** A bound book: the back board, the block of pages, then the front board with its spine, cloth and light. */
private fun Modifier.bookBody(look: CoverLook, small: Boolean): Modifier = drawBehind {
    val base = look.cloth
    val u = if (small) 0.6.dp.toPx() else 1.dp.toPx()
    val w = size.width; val h = size.height
    val r = CornerRadius(5 * u)
    // It stands on something: a soft shadow, darker near the foot.
    for (n in 1..4) drawRoundRect(Color.Black.copy(alpha = 0.035f), Offset(-n * u, 3 * u), Size(w + 2 * n * u, h + n * 1.5f * u - 1 * u), CornerRadius((5 + n) * u))
    drawRoundRect(lerp(base, Color.Black, 0.35f), Offset(2 * u, 4 * u), Size(w - 2 * u, h - 4 * u), r)
    // The pages, a hair inside the boards, with their edges.
    val paper = Color(0xFFF6F1E4)
    drawRoundRect(paper, Offset(3 * u, 3 * u), Size(w - 4.5f * u, h - 5 * u), CornerRadius(3 * u))
    for (n in 0..1) {
        val d = (1.7f + n * 1.4f) * u
        drawLine(Color(0x33604A20), Offset(w - d, 8 * u), Offset(w - d, h - 6 * u), 0.5f * u)
        drawLine(Color(0x33604A20), Offset(8 * u, h - d - 0.6f * u), Offset(w - 7 * u, h - d - 0.6f * u), 0.5f * u)
    }
}

/** What the front board leaves free for the pages at the right and the foot. */
private fun edgeOf(small: Boolean): Dp = if (small) 2.dp else 4.5.dp

/** The front board: cloth, artwork, the groove by the spine and the light across it. */
private fun Modifier.board(look: CoverLook, small: Boolean): Modifier = drawWithContent {
    val base = look.cloth
    val w = size.width; val h = size.height
    val u = if (small) 0.6.dp.toPx() else 1.dp.toPx()
    drawRect(base)
    drawCoverBack(look, w, h)
    // Cloth: a fine weave, felt more than seen.
    if (!small) {
        val step = 3 * u
        var x = 0f
        while (x < w) { drawLine(Color.White.copy(alpha = 0.030f), Offset(x, 0f), Offset(x, h), u); x += step }
        var y = 0f
        while (y < h) { drawLine(Color.Black.copy(alpha = 0.030f), Offset(0f, y), Offset(w, y), u); y += step }
    }
    drawRect(Brush.linearGradient(0f to Color(0x2EFFFFFF), 0.45f to Color(0x00FFFFFF), 1f to Color(0x24000000), start = Offset.Zero, end = Offset(w, h)))
    // The page: no weave, light or shade falls on it. Then the art that stands in front of its foot.
    if (look.style != CoverStyle.Band) drawContent()
    drawCoverFront(look, w, h)
    val spine = if (small) 5 * u else 13 * u
    drawRect(look.cloth, Offset.Zero, Size(spine, h))
    drawRect(Brush.horizontalGradient(listOf(Color(0x47000000), Color(0x14FFFFFF), Color(0x1F000000)), 0f, spine), Offset.Zero, Size(spine, h))
    drawRect(Brush.horizontalGradient(listOf(Color(0x59000000), Color(0x00000000)), spine, spine + 3 * u), Offset(spine, 0f), Size(3 * u, h))
    drawLine(Color(0x40FFFFFF), Offset(spine + 3.6f * u, 0f), Offset(spine + 3.6f * u, h), 0.8f * u)
    if (look.style == CoverStyle.Band) {
        val bw = 7 * u
        val x = w - (if (small) 5 * u else 13 * u) - bw
        drawContent()
        drawRect(Color(0x33000000), Offset(x - u, 0f), Size(bw + 3 * u, h))
        drawRect(Brush.horizontalGradient(listOf(Color(0xFF15171D), Color(0xFF454A57), Color(0xFF1D2028)), x, x + bw), Offset(x, 0f), Size(bw, h))
    }
}

/** Cream foil on dark cloth, dark ink on light. */
private fun foilOn(cloth: Color) = if (prefersDarkOn(cloth.toArgb())) Color(0xFF23283A) else Color(0xFFF8EFD8)

/**
 * A closed notebook with its first page on the front, so what is inside can be seen; the artwork stands in front of the page's foot.
 * Label and Plain show the title instead. [names] puts the title over the page too. [small] is for list rows: no words.
 */
@Composable
internal fun NotebookCover(nb: NotebookSummary, look: CoverLook, names: Boolean, modifier: Modifier = Modifier, small: Boolean = false, locked: Boolean = false, onTop: @Composable BoxScope.() -> Unit = {}) {
    val c = Ds.colors
    val paper = LocalPaperColors.current.onDesk(c.dark).paper
    val foil = foilOn(look.cloth)
    val page = look.style != CoverStyle.Label && look.style != CoverStyle.Plain
    val art = look.style in ART
    val edge = edgeOf(small)
    Box(modifier.bookBody(look, small)) {
        Box(Modifier.fillMaxSize().padding(end = edge, bottom = edge).clip(if (small) RoundedCornerShape(2.dp) else boardShape).board(look, small)) {
            when {
                page -> {
                    // Before art the page is larger and runs down behind it.
                    val inset = if (small) PaddingValues(start = 8.dp, end = 3.dp, top = 4.dp, bottom = if (art) 0.dp else 6.dp)
                        else if (art) PaddingValues(start = 23.dp, end = 11.dp, top = 12.dp)
                        else PaddingValues(start = 24.dp, end = 20.dp - edge, top = 18.dp, bottom = 34.dp - edge)
                    if (locked) Box(Modifier.fillMaxSize().padding(start = if (small) 6.dp else 20.dp), contentAlignment = Alignment.Center) {
                        DsIconImage(DsIcon.Lock, foil, Modifier.size(if (small) 16.dp else 44.dp), description = "Locked")
                    } else Box((if (art) Modifier.fillMaxWidth().fillMaxHeight(PAGE_FOOT) else Modifier.fillMaxSize()).padding(inset).pageShadow(small).clip(RoundedCornerShape(2.dp)).background(paper)) {
                        LocalCoverLoader.current?.invoke(nb.id, nb.modifiedAt, Modifier.fillMaxSize())
                        if (names && !small) Verbatim(nb.title, Modifier.align(Alignment.Center).fillMaxWidth().background(c.surfaceRaised)
                            .padding(DsSpace.sm), style = DsType.bodyStrong, color = c.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                look.style == CoverStyle.Label -> if (small) Box(Modifier.align(Alignment.TopCenter).padding(start = 9.dp, end = 5.dp, top = 8.dp).fillMaxWidth().height(10.dp).background(Color(0xFFFBF7EC), RoundedCornerShape(1.dp)))
                    else Box(Modifier.fillMaxWidth().padding(start = 26.dp, end = 14.dp, top = 24.dp).background(Color(0xFFFBF7EC), RoundedCornerShape(2.dp)).padding(3.dp)
                        .border(1.dp, lerp(look.cloth, Color.White, 0.25f), RoundedCornerShape(1.dp)).padding(horizontal = DsSpace.sm, vertical = 14.dp)) {
                        CoverTitle(nb.title, Color(0xFF23283A), TextAlign.Center, 4, Modifier.fillMaxWidth())
                    }
                !small -> Box(Modifier.fillMaxSize().padding(start = 38.dp, end = 26.dp), contentAlignment = Alignment.Center) { CoverTitle(nb.title, foil, TextAlign.Center, 5) }
            }
        }
        if (locked && !page) Box(Modifier.align(if (small) Alignment.Center else Alignment.BottomCenter).padding(start = if (small) 4.dp else 20.dp, bottom = if (small) 0.dp else 26.dp)) {
            DsIconImage(DsIcon.Lock, if (small) c.onSurface else foil, Modifier.size(if (small) 14.dp else 30.dp), description = "Locked")
        }
        onTop()
    }
}

/** The page lies on the cloth: a soft shadow round it. */
private fun Modifier.pageShadow(small: Boolean): Modifier = drawBehind {
    val u = if (small) 0.5.dp.toPx() else 1.dp.toPx()
    for (n in 1..4) drawRoundRect(Color(0xFF0B1020).copy(alpha = 0.07f), Offset(-n * u, (1.5f - n) * u), Size(size.width + 2 * n * u, size.height + 2 * n * u), CornerRadius((2 + n) * u))
}

@Composable
private fun CoverTitle(title: String, color: Color, align: TextAlign, lines: Int, modifier: Modifier = Modifier) = app.anotelly.core.ui.shell.CappedFontScale(1.1f) {
    // The user's own words, on a book whose size is fixed.
    Verbatim(title, modifier, style = DsType.section.copy(fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = (-0.1).sp), color = color, textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

private val SAMPLE_BOOK = NotebookSummary("", "", null, 0, 0, 1)

/** Cover styles as small books and cloth colours as swatches. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoverPicker(shown: CoverLook, onPick: (CoverLook) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
    // Every style as a small book in the chosen cloth.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
        for (s in CoverStyle.entries) DsTarget(
            name = s.label, onClick = { onPick(shown.copy(style = s)) }, selected = shown.style == s, select = DsSelect.Radio, shape = DsShape.small, visualHeight = 72.dp, visualMinWidth = 56.dp, touchHeight = 72.dp, touchWidth = 56.dp,
            look = { i -> DsLook(stateColor(Color.Transparent, Ds.colors.onSurface, i), if (i.selected) Ds.colors.accent else Color.Transparent, 2.dp) },
        ) { NotebookCover(SAMPLE_BOOK, shown.copy(style = s), names = false, small = true, modifier = Modifier.height(60.dp).aspectRatio(COVER_RATIO)) }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.xs)) {
        for ((name, rgb) in COVER_COLOURS) DsColorSwatch(0xFF000000.toInt() or rgb, shown.rgb == rgb, { onPick(shown.copy(rgb = rgb)) }, name = name)
    }
}

/** Chooses a cover, with the book itself as the preview. Nothing changes until Save. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoverDialog(nb: NotebookSummary, onDismiss: () -> Unit, onSave: (CoverLook?) -> Unit) {
    var look by remember(nb.id) { mutableStateOf(CoverLook.decode(nb.cover)) }
    val shown = look ?: defaultLook(nb.id)
    LayerAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cover") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(DsSpace.md), horizontalAlignment = Alignment.CenterHorizontally) {
                NotebookCover(nb, shown, names = false, modifier = Modifier.width(156.dp).aspectRatio(COVER_RATIO))
                CoverPicker(shown) { look = it }
                DsButton("Use the default cover", { look = null }, kind = DsButtonKind.Quiet, enabled = look != null)
            }
        },
        confirmButton = { ConfirmButton(onClick = { onSave(look) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Width to height of a book on the shelf. */
internal const val COVER_RATIO = 0.74f

/** A tick or an empty ring on a book while several are being selected. */
@Composable
internal fun SelectMark(on: Boolean, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val c = Ds.colors
    Box(
        modifier.size(size).background(if (on) c.accent else c.surfaceRaised, DsShape.full)
            .drawBehind { if (!on) drawCircle(c.outlineStrong, radius = this.size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), cap = StrokeCap.Round)) },
        contentAlignment = Alignment.Center,
    ) { if (on) DsIconImage(DsIcon.Check, c.onAccent, Modifier.size(size * 0.6f)) }
}
