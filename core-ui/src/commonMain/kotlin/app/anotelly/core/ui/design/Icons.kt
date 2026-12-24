package app.anotelly.core.ui.design

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import app.anotelly.core.ui.LocalAndroidUi
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * The one icon set: the Tabler Icons outline set (MIT licence, (c) 2020-2026 Pawel Kuna, v3.57.0), converted to path
 * data. 24 unit box, 1.75 stroke (Tabler draws at 2), round caps and joins. Only the icons the app uses are copied
 * (third_party/tabler-icons/svg, licence text in third_party/tabler-icons/LICENSE and THIRD_PARTY_NOTICES.md).
 * [StarFilled] is the Star path filled. Each icon has a text [label] used for tooltips and screen readers.
 * Icons Tabler lacks would be drawn here in the same style; none are missing yet.
 */
enum class DsIcon(
    val label: String,
    internal val path: String,
    internal val dots: List<Pair<Float, Float>> = emptyList(),
    internal val filled: Boolean = false,
) {
    Back("Back", "M5 12l14 0 M5 12l6 6 M5 12l6 -6"),
    Forward("Forward", "M9 6l6 6l-6 6"),
    ChevronLeft("Back one", "M15 6l-6 6l6 6"),
    ChevronDown("Expand", "M6 9l6 6l6 -6"),
    ChevronUp("Collapse", "M6 15l6 -6l6 6"),
    ArrowUp("Previous match", "M12 5l0 14 M18 11l-6 -6 M6 11l6 -6"),
    ArrowDown("Next match", "M12 5l0 14 M18 13l-6 6 M6 13l6 6"),
    Close("Close", "M18 6l-12 12 M6 6l12 12"),
    Check("Selected", "M5 12l5 5l10 -10"),
    Add("Add", "M12 5l0 14 M5 12l14 0"),
    Remove("Remove", "M5 12l14 0"),
    Lock("Lock", "M5 13a2 2 0 0 1 2 -2h10a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-6 M11 16a1 1 0 1 0 2 0a1 1 0 0 0 -2 0 M8 11v-4a4 4 0 1 1 8 0v4"),
    Layers("Arrange", "M12 4l-8 4l8 4l8 -4l-8 -4 M4 12l8 4l8 -4 M4 16l8 4l8 -4"),
    Group("Group", "M4 4h6v6h-6l0 -6 M14 4h6v6h-6l0 -6 M4 14h6v6h-6l0 -6 M14 17a3 3 0 1 0 6 0a3 3 0 1 0 -6 0"),
    Link("Link", "M9 15l6 -6 M11 6l.463 -.536a5 5 0 0 1 7.071 7.072l-.534 .464 M13 18l-.397 .534a5.068 5.068 0 0 1 -7.127 0a4.972 4.972 0 0 1 0 -7.071l.524 -.463"),
    Table("Table", "M4 5a1 1 0 0 1 1 -1h14a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-14a1 1 0 0 1 -1 -1v-14 M4 10h16 M10 4v16"),
    Maths("Maths", "M18 8v-3h-12l7 7l-7 7h12v-3"),
    Graph("Graph", "M4 4v16h16 M7 16c3 0 3 -9 6 -9s2 5 6 5"),
    // Drawn here: a spark for the AI helper.
    Home("Home", "M4 11l8 -7l8 7 M6 10v9h12v-9 M10 19v-5h4v5"),
    Expand("Full size", "M14 4h6v6 M20 4l-7 7 M10 20h-6v-6 M4 20l7 -7"),
    Resize("Resize", "M20 8l-12 12 M20 14l-6 6"),
    Spark("AI study helper", "M11 4l1.8 5.2l5.2 1.8l-5.2 1.8l-1.8 5.2l-1.8 -5.2l-5.2 -1.8l5.2 -1.8l1.8 -5.2 M18.5 3v4 M16.5 5h4 M19 17v3 M17.5 18.5h3"),
    Cube("3D atlas", "M12 3l8 4.5v9l-8 4.5l-8 -4.5v-9l8 -4.5 M12 12l8 -4.5 M12 12v9 M12 12l-8 -4.5"),
    Mic("Record sound", "M9 5a3 3 0 0 1 6 0v6a3 3 0 0 1 -6 0v-6 M5 11a7 7 0 0 0 14 0 M12 18v3 M9 21h6"),
    Play("Play", "M7 4v16l13 -8l-13 -8"),
    Pause("Pause", "M8 5v14 M16 5v14"),
    Stop("Stop", "M6 6h12v12h-12v-12"),
    SkipBack("Skip back", "M11 18l-6 -6l6 -6 M19 18l-6 -6l6 -6"),
    SkipForward("Skip forward", "M13 18l6 -6l-6 -6 M5 18l6 -6l-6 -6"),
    Flag("Mark", "M6 21v-17h12l-3 4l3 4h-12"),
    Board("Whiteboard", "M3 5h18v11h-18v-11 M12 16v4 M8 20h8 M7 12l3 -3l3 2l4 -3"),
    Branch("Mind map", "M3 10h5v4h-5v-4 M16 4h5v4h-5v-4 M16 16h5v4h-5v-4 M8 12h4 M16 6h-4v12h4"),
    Split("Side by side", "M4 5h16v14h-16v-14 M12 5v14"),
    Scan("Scan", "M4 8v-3a1 1 0 0 1 1 -1h3 M16 4h3a1 1 0 0 1 1 1v3 M20 16v3a1 1 0 0 1 -1 1h-3 M8 20h-3a1 1 0 0 1 -1 -1v-3 M4 12h16"),
    Calendar("Study plan", "M5 6a1 1 0 0 1 1 -1h12a1 1 0 0 1 1 1v13a1 1 0 0 1 -1 1h-12a1 1 0 0 1 -1 -1v-13 M5 10h14 M9 3v4 M15 3v4 M9 14.5l2 2l4 -4"),
    Unlock("Unlock", "M5 13a2 2 0 0 1 2 -2h10a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-6 M8 11v-4a4 4 0 0 1 7.6 -1.7"),
    Sync("Sync", "M20 11a8.1 8.1 0 0 0 -15.5 -2 M4 5v4h4 M4 13a8.1 8.1 0 0 0 15.5 2 M20 19v-4h-4"),
    Language("Language", "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0 M3.6 9h16.8 M3.6 15h16.8 M12 3c-4.6 6 -4.6 12 0 18 M12 3c4.6 6 4.6 12 0 18"),
    Share("Share", "M3 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M15 6a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M15 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M8.7 10.7l6.6 -3.4 M8.7 13.3l6.6 3.4"),
    More("More", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M11 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M11 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0"),
    MoreHorizontal("More actions", "M4 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M18 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0"),
    Menu("Menu", "M4 6l16 0 M4 12l16 0 M4 18l16 0"),
    // Drawn here in the same style: Tabler's set has none copied for it.
    SidePanel("Side panel", "M4 6a2 2 0 0 1 2 -2h12a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-12 M15 4v16"),
    Undo("Undo", "M9 14l-4 -4l4 -4 M5 10h11a4 4 0 1 1 0 8h-1"),
    Redo("Redo", "M15 14l4 -4l-4 -4 M19 10h-11a4 4 0 1 0 0 8h1"),
    Settings("Settings", "M10.325 4.317c.426 -1.756 2.924 -1.756 3.35 0a1.724 1.724 0 0 0 2.573 1.066c1.543 -.94 3.31 .826 2.37 2.37a1.724 1.724 0 0 0 1.065 2.572c1.756 .426 1.756 2.924 0 3.35a1.724 1.724 0 0 0 -1.066 2.573c.94 1.543 -.826 3.31 -2.37 2.37a1.724 1.724 0 0 0 -2.572 1.065c-.426 1.756 -2.924 1.756 -3.35 0a1.724 1.724 0 0 0 -2.573 -1.066c-1.543 .94 -3.31 -.826 -2.37 -2.37a1.724 1.724 0 0 0 -1.065 -2.572c-1.756 -.426 -1.756 -2.924 0 -3.35a1.724 1.724 0 0 0 1.066 -2.573c-.94 -1.543 .826 -3.31 2.37 -2.37c1 .608 2.296 .07 2.572 -1.065 M9 12a3 3 0 1 0 6 0a3 3 0 0 0 -6 0"),
    Star("Favourite", "M12 17.75l-6.172 3.245l1.179 -6.873l-5 -4.867l6.9 -1l3.086 -6.253l3.086 6.253l6.9 1l-5 4.867l1.179 6.873l-6.158 -3.245"),
    StarFilled("Favourite (on)", "M12 17.75l-6.172 3.245l1.179 -6.873l-5 -4.867l6.9 -1l3.086 -6.253l3.086 6.253l6.9 1l-5 4.867l1.179 6.873l-6.158 -3.245", filled = true),
    Pen("Pen", "M4 20h4l10.5 -10.5a2.828 2.828 0 1 0 -4 -4l-10.5 10.5v4 M13.5 6.5l4 4"),
    Highlighter("Highlighter", "M3 19h4l10.5 -10.5a2.828 2.828 0 1 0 -4 -4l-10.5 10.5v4 M12.5 5.5l4 4 M4.5 13.5l4 4 M21 15v4h-8l4 -4l4 0"),
    Eraser("Eraser", "M19 20h-10.5l-4.21 -4.3a1 1 0 0 1 0 -1.41l10 -10a1 1 0 0 1 1.41 0l5 5a1 1 0 0 1 0 1.41l-9.2 9.3 M18 13.3l-6.3 -6.3"),
    Lasso("Lasso", "M4.028 13.252c-.657 -.972 -1.028 -2.078 -1.028 -3.252c0 -3.866 4.03 -7 9 -7s9 3.134 9 7s-4.03 7 -9 7c-1.913 0 -3.686 -.464 -5.144 -1.255 M3 15a2 2 0 1 0 4 0a2 2 0 1 0 -4 0 M5 17c0 1.42 .316 2.805 1 4"),
    Shapes("Shapes", "M12 3l-4 7h8l-4 -7 M14 17a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M4 15a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4"),
    Text("Text", "M4 20l3 0 M14 20l7 0 M6.9 15l6.9 0 M10.2 6.3l5.8 13.7 M5 20l6 -16l2 0l7 16"),
    Image("Image", "M15 8h.01 M3 6a3 3 0 0 1 3 -3h12a3 3 0 0 1 3 3v12a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3v-12 M3 16l5 -5c.928 -.893 2.072 -.893 3 0l5 5 M14 14l1 -1c.928 -.893 2.072 -.893 3 0l3 3"),
    Sticker("Stickers", "M20 12l-2 .5a6 6 0 0 1 -6.5 -6.5l.5 -2l8 8 M20 12a8 8 0 1 1 -8 -8"),
    Bucket("Fill", "M5 16l1.465 1.638a2 2 0 1 1 -3.015 .099l1.55 -1.737 M13.737 9.737c2.299 -2.3 3.23 -5.095 2.081 -6.245c-1.15 -1.15 -3.945 -.217 -6.244 2.082c-2.3 2.299 -3.231 5.095 -2.082 6.244c1.15 1.15 3.946 .218 6.245 -2.081 M7.492 11.818c.362 .362 .768 .676 1.208 .934l6.895 4.047c1.078 .557 2.255 -.075 3.692 -1.512c1.437 -1.437 2.07 -2.614 1.512 -3.692c-.372 -.718 -1.72 -3.017 -4.047 -6.895a6.015 6.015 0 0 0 -.934 -1.208"),
    Laser("Laser pointer", "M11.5 12a.5 .5 0 1 0 1 0a.5 .5 0 1 0 -1 0 M5 12a7 7 0 1 0 14 0a7 7 0 1 0 -14 0 M12 3l0 2 M3 12l2 0 M12 19l0 2 M19 12l2 0"),
    Eyedropper("Pick colour", "M11 7l6 6 M4 16l11.7 -11.7a1 1 0 0 1 1.4 0l2.6 2.6a1 1 0 0 1 0 1.4l-11.7 11.7h-4v-4"),
    Search("Search", "M3 10a7 7 0 1 0 14 0a7 7 0 1 0 -14 0 M21 21l-6 -6"),
    ZoomIn("Zoom in", "M3 10a7 7 0 1 0 14 0a7 7 0 1 0 -14 0 M7 10l6 0 M10 7l0 6 M21 21l-6 -6"),
    ZoomOut("Zoom out", "M3 10a7 7 0 1 0 14 0a7 7 0 1 0 -14 0 M7 10l6 0 M21 21l-6 -6"),
    Pan("Pan", "M18 9l3 3l-3 3 M15 12h6 M6 9l-3 3l3 3 M3 12h6 M9 18l3 3l3 -3 M12 15v6 M15 6l-3 -3l-3 3 M12 3v6"),
    TextSelect("Select text", "M10 12h4 M9 4a3 3 0 0 1 3 3v10a3 3 0 0 1 -3 3 M15 4a3 3 0 0 0 -3 3v10a3 3 0 0 0 3 3"),
    Mouse("Mouse", "M6 7a4 4 0 0 1 4 -4h4a4 4 0 0 1 4 4v10a4 4 0 0 1 -4 4h-4a4 4 0 0 1 -4 -4l0 -10 M12 7l0 4"),
    Finger("Finger", "M8 13v-8.5a1.5 1.5 0 0 1 3 0v7.5 M11 11.5v-2a1.5 1.5 0 1 1 3 0v2.5 M14 10.5a1.5 1.5 0 0 1 3 0v1.5 M17 11.5a1.5 1.5 0 0 1 3 0v4.5a6 6 0 0 1 -6 6h-2h.208a6 6 0 0 1 -5.012 -2.7a69.74 69.74 0 0 1 -.196 -.3c-.312 -.479 -1.407 -2.388 -3.286 -5.728a1.5 1.5 0 0 1 .536 -2.022a1.867 1.867 0 0 1 2.28 .28l1.47 1.47"),
    // Drawn here in the same style: the choices of the tool menus.
    AlignLeft("Left", "M4 6h16 M4 12h10 M4 18h13"),
    AlignCentre("Centre", "M4 6h16 M7 12h10 M5.500 18h13"),
    AlignRight("Right", "M4 6h16 M10 12h10 M7 18h13"),
    LineSolid("Solid", "M3 12h18"),
    LineDashed("Dashed", "M3 12h4 M10 12h4 M17 12h4"),
    LineDotted("Dotted", "M4 12h.01 M8 12h.01 M12 12h.01 M16 12h.01 M20 12h.01"),
    NoList("No list", "M4 6h16 M4 12h16 M4 18h10"),
    Bullets("Bullets", "M9 6h11 M9 12h11 M9 18h11", dots = listOf(5f to 6f, 5f to 12f, 5f to 18f)),
    Dashes("Dashes", "M10 6h10 M10 12h10 M10 18h10 M4 6h3 M4 12h3 M4 18h3"),
    Numbers("Numbers", "M11 6h9 M11 12h9 M11 18h9 M4 5l1.500 -1v5 M4 15.500a1.500 1.500 0 0 1 3 0c0 1 -3 2 -3 3.500h3"),
    Todo("To-do", "M11 7h9 M11 17h9 M4 5h4v4h-4v-4 M4 17l1.500 1.500l3 -3"),
    BoxSelect("Rectangle", "M4 8v-4h4 M16 4h4v4 M20 16v4h-4 M8 20h-4v-4 M11 4h2 M11 20h2 M4 11v2 M20 11v2"),
    Images("Pictures", "M7 4h13v12h-13v-12 M4 8v12h13 M8 14l4 -4l3 3l2 -2l3 3"),
    Camera("Camera", "M4 8h3l2 -3h6l2 3h3v11h-16v-11 M9 13a3 3 0 1 0 6 0a3 3 0 1 0 -6 0"),
    Sort("Sort", "M7 5v14 M4 16l3 3l3 -3 M13 6h8 M13 12h6 M13 18h4"),
    Tick("Select", "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0 M8.5 12l2.5 2.5l4.5 -5"),
    Page("Page", "M14 3v4a1 1 0 0 0 1 1h4 M17 21h-10a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v11a2 2 0 0 1 -2 2"),
    Pages("Pages", "M15 3v4a1 1 0 0 0 1 1h4 M18 17h-7a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2h4l5 5v7a2 2 0 0 1 -2 2 M16 17v2a2 2 0 0 1 -2 2h-7a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2h2"),
    AddPage("Add page", "M14 3v4a1 1 0 0 0 1 1h4 M17 21h-10a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v11a2 2 0 0 1 -2 2 M12 11l0 6 M9 14l6 0"),
    Folder("Folder", "M5 4h4l3 3h7a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-11a2 2 0 0 1 2 -2"),
    Library("Library", "M5 5a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1l0 -14 M9 5a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1l0 -14 M5 8h4 M9 16h4 M13.803 4.56l2.184 -.53c.562 -.135 1.133 .19 1.282 .732l3.695 13.418a1.02 1.02 0 0 1 -.634 1.219l-.133 .041l-2.184 .53c-.562 .135 -1.133 -.19 -1.282 -.732l-3.695 -13.418a1.02 1.02 0 0 1 .634 -1.219l.133 -.041 M14 9l4 -1 M16 16l3.923 -.98"),
    Delete("Delete", "M4 7l16 0 M10 11l0 6 M14 11l0 6 M5 7l1 12a2 2 0 0 0 2 2h8a2 2 0 0 0 2 -2l1 -12 M9 7v-3a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v3"),
    Export("Export", "M8 9h-1a2 2 0 0 0 -2 2v8a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-8a2 2 0 0 0 -2 -2h-1 M12 14v-11 M9 6l3 -3l3 3"),
    History("History", "M12 8l0 4l2 2 M3.05 11a9 9 0 1 1 .5 4m-.5 5v-5h5"),
    Palette("Colour", "M12 21a9 9 0 0 1 0 -18c4.97 0 9 3.582 9 8c0 1.06 -.474 2.078 -1.318 2.828c-.844 .75 -1.989 1.172 -3.182 1.172h-2.5a2 2 0 0 0 -1 3.75a1.3 1.3 0 0 1 -1 2.25 M7.5 10.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M11.5 7.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M15.5 10.5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0"),
    Info("Information", "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0 M12 9h.01 M11 12h1v4h1"),
    Shield("Safe", "M12 3l7 3v5c0 5 -3 8.5 -7 10c-4 -1.5 -7 -5 -7 -10v-5l7 -3 M9 12l2 2l4 -4"),
    Warning("Warning", "M12 9v4 M10.363 3.591l-8.106 13.534a1.914 1.914 0 0 0 1.636 2.871h16.214a1.914 1.914 0 0 0 1.636 -2.87l-8.106 -13.536a1.914 1.914 0 0 0 -3.274 0 M12 16h.01"),
    Help("Help", "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0 M12 16v.01 M12 13a2 2 0 0 0 .914 -3.782a1.98 1.98 0 0 0 -2.414 .483"),
    Bookmark("Bookmark", "M18 7v14l-6 -4l-6 4v-14a4 4 0 0 1 4 -4h4a4 4 0 0 1 4 4"),
    Copy("Copy", "M7 9.667a2.667 2.667 0 0 1 2.667 -2.667h8.666a2.667 2.667 0 0 1 2.667 2.667v8.666a2.667 2.667 0 0 1 -2.667 2.667h-8.666a2.667 2.667 0 0 1 -2.667 -2.667l0 -8.666 M4.012 16.737a2.005 2.005 0 0 1 -1.012 -1.737v-10c0 -1.1 .9 -2 2 -2h10c.75 0 1.158 .385 1.5 1"),
    Paste("Paste", "M9 5h-2a2 2 0 0 0 -2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-12a2 2 0 0 0 -2 -2h-2 M9 5a2 2 0 0 1 2 -2h2a2 2 0 0 1 2 2a2 2 0 0 1 -2 2h-2a2 2 0 0 1 -2 -2"),
    Cut("Cut", "M4 7a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M4 17a3 3 0 1 0 6 0a3 3 0 1 0 -6 0 M8.6 8.6l10.4 10.4 M8.6 15.4l10.4 -10.4"),
    Duplicate("Duplicate", "M8 10a2 2 0 0 1 2 -2h8a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2v-8 M16 8v-2a2 2 0 0 0 -2 -2h-8a2 2 0 0 0 -2 2v8a2 2 0 0 0 2 2h2 M14 11v6 M11 14h6"),
    CopyTo("Copy to page", "M11 8v-5h6l4 4v10h-10v-1 M17 21h-10v-5 M3 12h11 M11 9l3 3l-3 3"),
    MoveTo("Move to page", "M10 8v-5h6l4 4v14h-10v-5 M3 12h12 M12 9l3 3l-3 3"),
    LineStyle("Line and fill", "M4 6h16 M4 12h4 M10 12h4 M16 12h4 M4 18h1 M9 18h1 M14 18h1 M19 18h1"),
    Visible("Show", "M10 12a2 2 0 1 0 4 0a2 2 0 0 0 -4 0 M21 12c-2.4 4 -5.4 6 -9 6c-3.6 0 -6.6 -2 -9 -6c2.4 -4 5.4 -6 9 -6c3.6 0 6.6 2 9 6"),
    FlipHorizontal("Flip left to right", "M12 3l0 18 M16 7l0 10l5 0l-5 -10 M8 7l0 10l-5 0l5 -10"),
    FlipVertical("Flip top to bottom", "M3 12l18 0 M7 16l10 0l-10 5l0 -5 M7 8l10 0l-10 -5l0 5"),
    RotateLeft("Turn left", "M15 4.55a8 8 0 0 0 -6 14.9m0 -4.45v5h-5 M18.37 7.16l0 .01 M13 19.94l0 .01 M16.84 18.37l0 .01 M19.37 15.1l0 .01 M19.94 11l0 .01"),
    RotateRight("Turn right", "M9 4.55a8 8 0 0 1 6 14.9m0 -4.45v5h5 M5.63 7.16l0 .01 M4.06 11l0 .01 M4.63 15.1l0 .01 M7.16 18.37l0 .01 M11 19.94l0 .01"),
    Timer("Study timer", "M5 13a7 7 0 1 0 14 0a7 7 0 0 0 -14 0 M14.5 10.5l-2.5 2.5 M17 8l1 -1 M14 3h-4"),
    Cards("Flashcards", "M3.604 7.197l7.138 -3.109a.96 .96 0 0 1 1.27 .527l4.924 11.902a1 1 0 0 1 -.514 1.304l-7.137 3.109a.96 .96 0 0 1 -1.271 -.527l-4.924 -11.903a1 1 0 0 1 .514 -1.304l0 .001 M15 4h1a1 1 0 0 1 1 1v3.5 M20 6c.264 .112 .52 .217 .768 .315a1 1 0 0 1 .53 1.311l-2.298 5.374"),
    Grid("Paper", "M4 5a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4 M14 5a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4 M4 15a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4 M14 15a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -4"),
    LiveText("Beautify while writing", "M4 19c2 -9 4 -13 5.500 -13s1.500 5 .5 9s0 4 1.500 2 M14 19l3.500 -10l3.500 10 M15.200 16h4.600"),
    Convert("Convert handwriting", "M20 17v-12c0 -1.121 -.879 -2 -2 -2s-2 .879 -2 2v12l2 2l2 -2 M16 7h4 M18 19h-13a2 2 0 1 1 0 -4h4a2 2 0 1 0 0 -4h-3"),
    Tape("Recall tape", "M4 16l6 -7l5 5l5 -6 M14 14a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M9 9a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M3 16a1 1 0 1 0 2 0a1 1 0 1 0 -2 0 M19 8a1 1 0 1 0 2 0a1 1 0 1 0 -2 0"),
    /** Recall: an eye with a check (the eye icon with a tick; the Flashcards icon is the fanned cards). */
    Recall("Recall", "M10 12a2 2 0 1 0 4 0a2 2 0 0 0 -4 0 M11.102 17.957c-3.204 -.307 -5.904 -2.294 -8.102 -5.957c2.4 -4 5.4 -6 9 -6c3.6 0 6.6 2 9 6a19.5 19.5 0 0 1 -.663 1.032 M15 19l2 2l4 -4"),
    Sliders("Settings sliders", "M4 10a2 2 0 1 0 4 0a2 2 0 0 0 -4 0 M6 4v4 M6 12v8 M10 16a2 2 0 1 0 4 0a2 2 0 0 0 -4 0 M12 4v10 M12 18v2 M16 7a2 2 0 1 0 4 0a2 2 0 0 0 -4 0 M18 4v1 M18 9v11"),
    Empty("Nothing here", "M4 6a2 2 0 0 1 2 -2h12a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2l0 -12 M4 13h3l3 3h4l3 -3h3");

    /** The icon as a vector (cached). */
    val vector: ImageVector get() = cache.getOrPut(this) { build() }

    private fun build(): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        val ink = SolidColor(Color.Black)
        if (path.isNotEmpty()) {
            val nodes = PathParser().parsePathString(path).toNodes()
            if (filled) b.addPath(nodes, fill = ink, stroke = ink, strokeLineWidth = DsSize.ICON_STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            else b.addPath(nodes, stroke = ink, strokeLineWidth = DsSize.ICON_STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }
        for ((x, y) in dots) {
            val r = 1.45f
            val d = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"
            b.addPath(PathParser().parsePathString(d).toNodes(), fill = ink)
        }
        return b.build()
    }

    companion object {
        private val cache = HashMap<DsIcon, ImageVector>()
    }
}

/**
 * Draws an icon in a 24 dp box (or the size in [modifier]). It is decorative by default (the control
 * that holds it carries the name); pass [describe] = true, or a [description], for an icon that stands alone.
 */
@Composable
fun DsIconImage(icon: DsIcon, tint: Color, modifier: Modifier = Modifier, describe: Boolean = false, description: String? = null, /** Filled, for what is chosen (Android). */ solid: Boolean = false) {
    val android = LocalAndroidUi.current
    val v = remember(icon, android, solid) { (if (android) materialIcon(icon, solid) else null) ?: icon.vector }
    val named = describe || description != null
    Icon(
        imageVector = v,
        contentDescription = if (named) (description ?: icon.label) else null,
        tint = tint,
        modifier = modifier.let { if (named) it else it.clearAndSetSemantics { } },
    )
}
