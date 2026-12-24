package app.anotelly.core.ui

import app.anotelly.core.model.*
import app.anotelly.core.model.oplog.Operation
import app.anotelly.core.storage.NoteStore
import kotlin.math.sin

/**
 * The sample notebook offered on an empty shelf (docs/features/sample-notebook.md): an ordinary notebook, made with the same
 * operations as any other, whose pages can be tried out, changed and deleted.
 */
object SampleNotebook {
    const val TITLE = "Welcome to Anotelly"

    private const val INK = 0xFF1F2328.toInt()
    private const val TEAL = 0xFF17605B.toInt()
    private const val W = 595f
    private const val H = 842f

    /** Creates it in [store] and returns its id. */
    fun create(store: NoteStore, folderId: String? = null): String {
        val id = store.createNotebook(TITLE, folderId, PageSize(W, H), Template.Dotted, pageCount = 3)
        val pages = store.load(id).state.pages.map { it.id }
        store.append(id, first(pages[0]) + study(pages[1]) + papers(pages[2]))
        store.setCoverLook(id, CoverLook(CoverStyle.Label, 0x1E6F6A))
        return id
    }

    private fun text(id: String, x: Float, y: Float, w: Float, h: Float, text: String, size: Float = 15f, bold: Boolean = false, color: Int = INK, list: String? = null, fill: Int? = null) =
        PageElement("sample-$id", ElementKind.Text.id, x, y, w, h, color = color, text = text, fontSize = size, bold = bold.takeIf { it }, list = list, fill = fill)

    private fun title(page: String, id: String, words: String) = Operation.PutElement(page, text(id, 48f, 40f, 500f, 40f, words, size = 28f, bold = true, color = TEAL))

    /** A pen line through ([x], [y]) points, evenly pressed. */
    private fun ink(id: String, brush: String, color: Int, width: Float, points: List<Pair<Float, Float>>): Stroke {
        val b = StrokePoints.Builder(points.size)
        points.forEachIndexed { i, (x, y) -> b.add(x, y, 0.55f, timeMs = i * 8) }
        return Stroke("sample-$id", BrushSpec(brush, color, width), b.build())
    }

    private fun first(page: String): List<Operation> = listOf(
        title(page, "t1", TITLE),
        Operation.PutElement(page, text("intro", 48f, 92f, 500f, 44f, "This is an ordinary notebook. Write on it, change it, and delete it when you are done.")),
        Operation.PutElement(page, text("h1", 48f, 156f, 300f, 26f, "Try these", size = 18f, bold = true)),
        Operation.PutElement(page, text(
            "todo", 48f, 190f, 470f, 170f, list = Checklist.LIST,
            text = Checklist.MARK + "Open the sample notebook\nWrite your name in the box below\nTap the pen again for its colours and width\n" +
                "Draw a loop with the Lasso to move something\nPick the Text tool and tap a box to tick it",
        )),
        Operation.PutElement(page, PageElement("sample-box", ElementKind.Shape.id, 48f, 390f, 500f, 120f, color = TEAL, shape = ShapeType.RoundRect.id, strokeW = 2f, corner = 0.12f)),
        Operation.PutElement(page, text("name", 62f, 398f, 200f, 22f, "Your name", size = 12f, color = TEAL)),
        Operation.PutElement(page, text("h2", 48f, 540f, 300f, 26f, "Highlight and erase", size = 18f, bold = true)),
        Operation.AddStroke(page, ink("wave", BrushIds.INK_PEN, INK, 2.2f, (0..90).map { 60f + it * 5f to 610f + 14f * sin(it / 5f) })),
        Operation.AddStroke(page, ink("mark", BrushIds.HIGHLIGHTER, 0xFFFFD633.toInt(), 26f, (0..40).map { 150f + it * 6f to 610f })),
        Operation.PutElement(page, text("hint", 48f, 650f, 500f, 44f, "The highlighter goes under the ink, so writing stays crisp. The eraser can remove whole strokes or just what it touches.")),
    )

    private fun study(page: String): List<Operation> {
        val q = PageElement("sample-q", ElementKind.Text.id, 60f, 420f, 220f, 60f, color = INK, text = "What are the three states of matter?", fontSize = 15f, fill = 0xFFBBDEFB.toInt())
        val a = PageElement("sample-a", ElementKind.Text.id, 315f, 420f, 220f, 60f, color = INK, text = "Solid, liquid and gas", fontSize = 15f, fill = 0xFFC8E6C9.toInt())
        return listOf(
            title(page, "t2", "Study from your notes"),
            Operation.PutElement(page, text("tapeText", 48f, 100f, 500f, 60f, "Recall tape hides an answer until you tap it. Turn on Recall in Study, then tap the strip:")),
            Operation.PutElement(page, text("fact", 48f, 180f, 500f, 24f, "Light takes about 8 minutes to reach us from the Sun.")),
            Operation.PutElement(page, PageElement("sample-tape", ElementKind.Tape.id, 134f, 178f, 78f, 24f, color = TAPE_COLORS.first())),
            Operation.PutElement(page, text("h3", 48f, 330f, 300f, 26f, "Flashcards", size = 18f, bold = true)),
            Operation.PutElement(page, text("cardText", 48f, 362f, 500f, 44f, "Any two parts of a page make a card. This pair is one, and it is due now: open Study, then Cards.")),
            Operation.PutElement(page, q),
            Operation.PutElement(page, a),
            Operation.PutCard(Flashcard("sample-card", CardSide(page, q.x - 6f, q.y - 6f, q.w + 12f, q.h + 12f), CardSide(page, a.x - 6f, a.y - 6f, a.w + 12f, a.h + 12f), createdAt = 1)),
        )
    }

    private fun papers(page: String): List<Operation> = listOf(
        Operation.SetPageTemplate(page, Template.Daily),
        Operation.PutElement(page, text("t3", 30f, 26f, 540f, 30f, "Any page can have its own paper: Pages, then Paper", size = 17f, bold = true, color = TEAL)),
    )
}
