package app.anotelly.core.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import app.anotelly.core.model.Rect
import app.anotelly.core.model.Template
import app.anotelly.core.ui.*
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** UI-D3b: the Desk's library, settings, Study sheet and Beautify, and the fixes from D3a (docs/features/desk-shell.md 14). */
class DeskScreensTest {
    @Test fun shelfSortIsStableAndDoesNotMutateInput() {
        fun book(id: String, title: String, modified: Long, opened: Long) =
            app.anotelly.core.storage.NotebookSummary(id, title, null, 0, modified, 1, openedAt = opened)
        val books = listOf(book("b", "Z", 2, 4), book("a", "z", 3, 0), book("c", "A", 1, 5))
        assertEquals(listOf("c","a","b"), ShelfSort.Title.order(books).map { it.id })
        assertEquals(listOf("a","b","c"), ShelfSort.Edited.order(books).map { it.id })
        assertEquals(listOf("c","b","a"), ShelfSort.Opened.order(books).map { it.id })
        assertEquals(listOf("b","a","c"), books.map { it.id })
    }

    private suspend fun TestScope.desk(pointer: String = "Mouse"): PanelRig {
        val r = panelRig(pointer)
        r.app.settings.markDeskTipsSeen()
        advanceUntilIdle()
        return r
    }

    private fun overlaps(a: Rect, x: Float, y: Float, w: Float, h: Float) = x < a.right && x + w > a.left && y < a.bottom && y + h > a.top

    @Test
    fun theSelectionPanelIsPlacedWholeWhereverThereIsRoom() {
        val gap = 8f
        // A selection in the middle of a short area: neither above nor below the bar has room for 260 px, the sides do.
        val box = Rect(300f, 150f, 500f, 350f)
        val bar = SelectionBarPlacement.place(box, 300f, 50f, 1000f, 420f, gap)
        val at = SelectionBarPlacement.panel(box, bar, 300f, 50f, 248f, 260f, 1000f, 420f, gap)
        assertTrue(at.x >= 0f && at.x + 248f <= 1000f && at.y >= 0f && at.y + 260f <= 420f, "$at")
        assertFalse(overlaps(box, at.x, at.y, 248f, 260f), "clear of the selection: $at")
        assertFalse(overlaps(Rect(bar.x, bar.y, bar.x + 300f, bar.y + 50f), at.x, at.y, 248f, 260f), "clear of the bar: $at")
        // With room over the bar it goes there.
        val low = Rect(300f, 500f, 500f, 600f)
        val lowBar = SelectionBarPlacement.place(low, 300f, 50f, 1000f, 700f, gap)
        assertEquals(lowBar.y - gap - 260f, SelectionBarPlacement.panel(low, lowBar, 300f, 50f, 248f, 260f, 1000f, 700f, gap).y)
    }

    @Test
    fun theSelectionBarWaitsWhileThePagesDrawerIsOpen() = runTest {
        val r = desk()
        showPanels(r, 1360, 900) {
            r.editor.perform(listOf(app.anotelly.core.model.oplog.Operation.PutElement(r.page, app.anotelly.core.model.PageElement("box", app.anotelly.core.model.ElementKind.Shape.id, 80f, 120f, 160f, 90f, color = -16777216, shape = app.anotelly.core.model.ShapeType.Rectangle.id, strokeW = 2f))))
            r.editor.tools.tool = Tool.Lasso
            r.editor.selectAll(r.page); settle()
            assertTrue(pane("Selection actions") != null)
            r.editor.pagesOpen = true; settle()
            assertTrue(pane("Selection actions") == null)
            r.editor.pagesOpen = false; settle()
            assertTrue(pane("Selection actions") != null, "the selection is kept")
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theStudySheetsTapeRowIsReachableInAShortWindow() = runTest {
        val r = desk()
        showPanels(r, 820, 560) {
            r.editor.recallOpen = true; settle()
            val sheet = paneBounds("Study")
            assertTrue(sheet.bottom <= 560f && sheet.height > 300f, "$sheet")
            for (n in listOf("Tape", "Hide area")) {
                val b = named(n).last().boundsInRoot
                assertTrue(b.height >= 40f && b.bottom <= sheet.bottom, "$n is in view: $b in $sheet")
            }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun theDeskLibraryKeepsEveryControl() = runTest {
        val r = desk()
        r.app.closeNotebook()
        advanceUntilIdle()
        for (width in listOf(1360, 820, 480)) showLibrary(r, width, 700) {
            for (n in listOf("Focus", "New notebook", "Quick note", "Trash", "Settings", "All", "Recent", "Favourites", "No folder", "+ Folder", "Open Maths", "More actions")) {
                assertTrue(has(n), "$width: $n")
            }
            assertTrue(text("All notebooks"))
            for (n in listOf("Sort · Default", "View", "Select", "Your week", "Add a notebook")) assertTrue(has(n), "$width: $n")
            assertTrue(has("Ready to review"))
        }
        showLibrary(r, 1360, 900) {
            click("Focus")
            assertTrue(text("Study timer"))
            assertTrue(has("Start"))
            assertFalse(has("Start Focus mode"), "there is no writing screen to quiet here")
            assertFalse(text("Quiet screen"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun compactLibraryKeepsTheReviewShortcutReachableWithARecentNotebook() = runTest {
        val r = desk(pointer = "Finger")
        r.app.closeNotebook()
        advanceUntilIdle()
        r.store.markOpened(r.editor.notebookId) // Only this in-memory fixture.
        for (width in listOf(320, 1360)) showLibrary(r, width, 680, dark = width == 320) {
            val names = listOf("Continue where you left off", "Ready to review")
            val tools = names.map { name ->
                val node = named(name).first { it.config.contains(SemanticsActions.OnClick) }
                val visible = node.boundsInRoot
                val target = whole(node)
                assertTrue(visible.left >= 0f && visible.top >= 0f && visible.right <= width && visible.bottom <= 680f,
                    "$width: $name outside the window: $visible")
                assertTrue(visible.width >= target.width - 1f && visible.height >= target.height - 1f,
                    "$width: $name is clipped: $visible / $target")
                visible
            }
            assertTrue(tools.last().height >= 48f, "review has its full tap target")
            if (width == 320) assertTrue(tools.last().top >= tools.first().bottom, "compact cards stack without horizontal scrolling")
            else assertEquals(1, tools.map { it.top }.distinct().size, "wide cards share one row")
            for (name in listOf("All", "Recent", "Favourites", "No folder")) {
                assertTrue(named(name).last().boundsInRoot.top >= tools.last().bottom)
            }
            val reviewTitle = "Ready to review \u00b7 0 due"
            click("Ready to review")
            settle()
            assertTrue(text(reviewTitle) && text("No cards due"), "the existing review dialog opens")
            // Material TextButton announces its visible label, not a Desk content description.
            val close = nodes().single { node ->
                node.config.contains(SemanticsActions.OnClick) && (listOf(node) + node.children).any { label ->
                    label.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Close" } == true
                }
            }
            assertTrue(close.config[SemanticsActions.OnClick].action!!.invoke())
            settle()
            assertFalse(text(reviewTitle) || text("No cards due"), "the review dialog closed")
            assertEquals(Screen.Library, r.app.screen, "closing review stays on the Library")
            assertTrue(has("Ready to review"))
            click("Favourites")
            settle()
            assertFalse(has("Ready to review"), "review and continue remain specific to All")
            click("All")
            settle()
            assertTrue(has("Ready to review"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun libraryEmptyShelfKeepsItsEntryActionAndDistinctFiltersInBothThemes() = runTest {
        val r = desk()
        r.app.closeNotebook()
        advanceUntilIdle()
        r.store.deleteNotebook(r.editor.notebookId) // Delete only this test's synthetic fixture.
        for (width in listOf(320, 480, 1360)) for (dark in listOf(false, true)) {
            val height = if (width == 320) 640 else 720
            showLibrary(r, width, height, dark = dark) {
                assertTrue(text("Your shelf is empty"), "$width dark=$dark")
                assertTrue(nodes().any { it.config.contains(SemanticsProperties.Heading) })
                val backup = nodes().first {
                    it.config.getOrNull(SemanticsProperties.Text)?.any { label -> label.text == "Last backup: no date recorded" } == true
                }
                val textLayouts = mutableListOf<TextLayoutResult>()
                assertTrue(backup.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(textLayouts))
                assertEquals(deskTokens(dark).band.onSurfaceMuted, textLayouts.single().layoutInput.style.color)
                val search = named("Search titles and notes").last().boundsInRoot
                val sidebar = width >= SIDEBAR_FROM
                assertTrue(kotlin.math.abs(search.width - if (sidebar) 320f else width - 32f) < 1f, "unexpected search width: " + search.width)
                val chips = listOf("All", "Recent", "Favourites", "No folder").map { named(it).last().boundsInRoot }
                assertTrue(chips.all { it.left >= 0f && it.right <= width && it.height >= 40f }, "$width dark=$dark chips=$chips")
                if (width == 320) assertTrue(chips.last().top >= chips.first().bottom, "the fourth filter wraps")
                else if (sidebar) {
                    assertEquals(1, chips.map { it.left }.distinct().size, "the places are one column")
                    assertTrue(chips.all { it.right <= 248f } && chips.zipWithNext().all { (a, b) -> b.top >= a.bottom }, "in the sidebar: $chips")
                } else assertEquals(1, chips.map { it.top }.distinct().size, "the filters are one row")
                val action = named("Create a notebook").last().boundsInRoot
                assertTrue(action.height >= 48f && action.left >= 0f && action.right <= width && action.bottom <= height,
                    "$width dark=$dark action=$action")
                click("Favourites")
                settle()
                assertTrue(text("No favourites yet"))
                assertFalse(text("Your shelf is empty"))
                click("Show all notebooks")
                settle()
                assertTrue(text("Your shelf is empty"))
            }
        }
        showLibrary(r, 320, 480, dark = true) {
            click("Favourites")
            settle()
            assertTrue(text("No favourites yet"))
            val scroller = nodes().first {
                it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke()?.let { max -> max > 0f } == true &&
                    it.config.contains(SemanticsActions.ScrollBy)
            }
            assertTrue(scroller.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 480f))
            settle()
            val action = named("Show all notebooks").last()
            val target = whole(action)
            val visible = action.boundsInRoot
            // Layout reports the full touch target; clipping bounds can round by one pixel at the viewport edge.
            assertTrue(target.height >= 48f && visible.height >= target.height - 1f &&
                visible.top >= scroller.boundsInRoot.top && visible.bottom <= 480f, "scrolled target=$target visible=$visible")
            click("Show all notebooks")
            settle()
            assertTrue(text("Your shelf is empty"))
        }
        val folder = r.store.createFolder("Research folder")
        val notebook = r.store.createNotebook("Tagged notebook", folderId = folder.id)
        r.store.setTags(notebook, listOf("fieldwork", "for later review", "reference notes", "study group"))
        showLibrary(r, 320, 640, dark = true) {
            val fixed = named("No folder").last().boundsInRoot
            val tag = named("#fieldwork").last().boundsInRoot
            val folderChip = named("Research folder").last().boundsInRoot
            assertTrue(tag.top >= fixed.bottom && folderChip.top >= tag.bottom, "fixed=$fixed tag=$tag folder=$folderChip")
            assertTrue(nodes().any {
                it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.maxValue?.invoke()?.let { max -> max > 0f } == true &&
                    it.config.contains(SemanticsActions.ScrollBy)
            }, "overflowing tags still scroll")
            click("#fieldwork")
            settle()
            assertTrue(has("Open Tagged notebook"))
            click("Research folder")
            settle()
            assertTrue(has("Folders"))
            assertTrue(has("Open Tagged notebook"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun librarySearchShowsProgressBeforeNoMatchesAndClearsBackToShelf() = runTest {
        val r = desk()
        r.app.closeNotebook()
        advanceUntilIdle()
        r.store.deleteNotebook(r.editor.notebookId)
        // An empty synthetic library lets the test exercise the actual scan timer without OCR or workers.
        showLibrary(r, 700, 720, virtualTime = true) {
            val field = named("Search titles and notes").first { it.config.contains(SemanticsActions.SetText) }
            assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("orbital")))
            pass(160)
            assertTrue(text("Searching notes"))
            assertFalse(text("No matches"))
            assertFalse(text("0 results"))
            pass(270)
            assertTrue(text("No matches"))
            assertTrue(has("Clear search"))
            r.store.createNotebook("Fresh notebook")
            click("Clear search")
            pass(180)
            assertTrue(has("Open Fresh notebook"))
            assertFalse(text("No matches"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun cropHandlesAcceptVisibleOutsideDragsAndIgnoreEmptyPadding() = runTest {
        val r = desk()
        val e = r.editor
        val pigment = 0xFFE76442.toInt()
        fun png(w: Int, h: Int): ByteArray = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h).use { s ->
            s.canvas.clear(pigment)
            s.makeImageSnapshot().use { image -> image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.use { it.bytes } }
        }
        val original = PickedImage(png(160, 100), "image/png", 160, 100)
        e.placePictures(Placement(r.page, 120f, 120f), listOf(original))
        val id = e.selection!!.elementIds.single()
        val sourceId = e.state.element(r.page, id)!!.assetId
        var output: Pixels? = null
        r.app.capture.encode = { pixels, _, _ ->
            output = pixels
            PickedImage(png(pixels.width, pixels.height), "image/png", pixels.width, pixels.height)
        }

        showScreen(1000, 640, body = {
            fun await(message: String, condition: () -> Boolean) {
                val deadline = System.nanoTime() + 3_000_000_000L
                while (!condition()) {
                    check(System.nanoTime() < deadline) { message }
                    Thread.sleep(5)
                    settle()
                }
            }
            fun startCrop() {
                e.openPicture("Crop")
                frames()
                await("synthetic crop dialog did not open") { text("Drag a corner or edge") }
            }
            fun action(label: String) = nodes().single { n ->
                n.config.contains(SemanticsActions.OnClick) &&
                    n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            }
            fun saveCrop() {
                assertTrue(action("Done").config[SemanticsActions.OnClick].action!!.invoke())
                settle()
            }
            fun imageBounds(): androidx.compose.ui.geometry.Rect {
                // The dialog's fitted image begins below the hint and ends above the ratio button row,
                // inside the same 18 dp art margins. Read the real dialog layer's semantic layout.
                val hint = nodes().single { n -> n.config.getOrNull(SemanticsProperties.Text)?.any {
                    it.text.startsWith("Drag a corner or edge.")
                } == true }.boundsInRoot
                val left = action("Cancel").boundsInRoot.left + 18f
                val right = action("Done").boundsInRoot.right - 18f
                val top = hint.bottom + 18f
                val bottom = action("Free").boundsInRoot.top - 18f
                val available = androidx.compose.ui.geometry.Rect(left, top, right, bottom)
                val scale = minOf(available.width / original.width, available.height / original.height)
                val w = original.width * scale
                val h = original.height * scale
                assertTrue(w > 220f && h > 120f, "synthetic image has a measured crop workspace: $available")
                return androidx.compose.ui.geometry.Rect(
                    available.center.x - w / 2f, available.center.y - h / 2f,
                    available.center.x + w / 2f, available.center.y + h / 2f,
                )
            }
            startCrop()
            var b = imageBounds()
            val padding = Offset(b.left + b.width * .25f, b.top - 7f)
            dragMouse(padding, padding + Offset(0f, b.height * .25f))
            saveCrop()
            assertEquals(null, output, "drag from blank padding preserves the original")
            assertEquals(sourceId, e.state.element(r.page, id)!!.assetId)
            assertEquals(null, e.state.element(r.page, id)!!.edit)

            startCrop()
            b = imageBounds()
            val edge = Offset(b.left - 6f, b.center.y)
            dragMouse(edge, edge + Offset(b.width * .18f, 0f))
            val corner = Offset(b.right + 5f, b.top - 5f)
            dragMouse(corner, corner + Offset(-b.width * .18f, b.height * .18f))
            saveCrop()
            await("cropped synthetic picture was not saved") { output != null && e.state.element(r.page, id)?.edit != null }
            val saved = e.state.element(r.page, id)!!
            val corners = saved.edit!!.corners
            assertTrue(corners[0] in .12f.. .23f, "outside edge drag moved the left edge: $corners")
            assertTrue(corners[2] in .77f.. .88f && corners[1] in .12f.. .23f, "outside corner drag moved the right and top edges: $corners")
            assertTrue(corners.all { it in 0f..1f }, "normalized crop remains within the picture")
            assertEquals(sourceId, saved.sourceAssetId)
            val pixels = output!!
            assertTrue(pixels.width < original.width && pixels.height < original.height, "actual save rendered smaller pixels")
            val bytes = e.state.asset(saved.assetId!!)!!.bytes
            val stored = decodeImage(bytes)!!
            assertEquals(pixels.width to pixels.height, stored.width to stored.height)
        }) { Box(Modifier.fillMaxSize()) { CaptureDialogs(r.app) } }
        coroutineContext.cancelChildren()
    }

    @Test
    fun landscapeLibraryCoverShowsBothEdgesAndPortraitKeepsItsTopCrop() = runTest {
        val first = 0xFFED3261.toInt()
        val last = 0xFF2418AD.toInt()
        fun cover(landscape: Boolean): ImageBitmap {
            val width = if (landscape) 160 else 60
            val height = if (landscape) 64 else 144
            return org.jetbrains.skia.Surface.makeRasterN32Premul(width, height).use { surface ->
                val w = width.toFloat(); val h = height.toFloat()
                val canvas = surface.canvas
                canvas.clear(0xFFF0DCAD.toInt())
                org.jetbrains.skia.Paint().use { paint ->
                    paint.color = first
                    canvas.drawRect(org.jetbrains.skia.Rect.makeLTRB(0f, 0f, if (landscape) 20f else w, if (landscape) h else 16f), paint)
                    paint.color = last
                    canvas.drawRect(org.jetbrains.skia.Rect.makeLTRB(if (landscape) w - 20f else 0f, if (landscape) 0f else h - 16f, w, h), paint)
                }
                surface.makeImageSnapshot().toComposeImageBitmap()
            }
        }
        val landscape = cover(landscape = true)
        val portrait = cover(landscape = false)
        val image = mutableStateOf<ImageBitmap?>(landscape)
        val r = desk()
        r.app.closeNotebook()
        advanceUntilIdle()
        // The style that shows the first page.
        r.store.setCoverLook(r.editor.notebookId, app.anotelly.core.model.CoverLook(app.anotelly.core.model.CoverStyle.Cloth, 0x2C4596))
        val fakeLoader: @Composable (String, Long, Modifier) -> Unit = { _, _, modifier ->
            image.value?.let { NotebookCoverThumbnail(it, modifier) }
        }
        showScreen(960, 740, body = {
            fun book() = named("Open Maths").single().boundsInRoot
            val original = book()
            val inset = androidx.compose.ui.geometry.Rect(original.left + 24f, original.top + 18f, original.right - 20f, original.bottom - 34f)
            assertTrue(inset.width > 48f && inset.height > 64f, "real Library thumbnail is visible")
            fun checkCover(check: (org.jetbrains.skia.Bitmap) -> Unit) {
                snapshot().use { render -> org.jetbrains.skia.Bitmap.makeFromImage(render).use(check) }
                assertEquals(original, book(), "cover presentation cannot move or resize the open target")
                assertTrue(has("View") && has("More actions") && text("Maths"))
            }
            checkCover { bmp ->
                val y = inset.center.y.toInt()
                assertEquals(first, bmp.getColor(inset.left.toInt() + 4, y), "left artwork survives fit")
                assertEquals(last, bmp.getColor(inset.right.toInt() - 5, y), "right artwork survives fit")
                assertEquals(deskLight.paper.toArgb(), bmp.getColor(inset.center.x.toInt(), inset.top.toInt() + 4), "centered landscape uses the existing mat")
            }
            image.value = portrait
            frames()
            checkCover { bmp ->
                val x = inset.center.x.toInt()
                assertEquals(first, bmp.getColor(x, inset.top.toInt() + 4), "portrait keeps its original top alignment")
                assertFalse((inset.top.toInt() + 1 until inset.bottom.toInt() - 1).any { bmp.getColor(x, it) == last },
                    "portrait keeps the original crop instead of fitting the whole image")
            }
            image.value = null
            frames()
            checkCover { bmp ->
                assertEquals(deskLight.paper.toArgb(), bmp.getColor(inset.center.x.toInt(), inset.center.y.toInt()),
                    "missing preview uses the existing paper fallback")
            }
        }) {
            CompositionLocalProvider(LocalCoverLoader provides fakeLoader) { LibraryScreen(r.app, r.platform) }
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun plannerSwatchesShowTheFullGridAndStillSelectTheTemplate() = runTest {
        fun verifyPlanner(bmp: org.jetbrains.skia.Bitmap, cx: Float, top: Float, h: Float, paper: Int) {
            fun distance(a: Int, b: Int) =
                listOf(0, 8, 16).maxOf { shift -> kotlin.math.abs(((a shr shift) and 255) - ((b shr shift) and 255)) }
            val scale = h / 842f
            val outerEdge = (595f / 2f - 24f) * scale
            for (row in 0..3) {
                // Probe the left, middle and right vertical dividers halfway through each full-size planner row.
                val y = (top + (64f + row * (179.5f + 12f) + 179.5f / 2f) * scale).toInt()
                for (divider in listOf(cx - outerEdge, cx, cx + outerEdge)) {
                    val x = divider.toInt()
                    assertTrue((x - 1..x + 1).any { sx ->
                        (y - 1..y + 1).any { sy -> distance(bmp.getColor(sx, sy), paper) >= 8 }
                    }, "planner row ${row + 1} is missing a vertical divider at $divider, $y (${h}dp swatch)")
                }
            }
        }

        var selected: Template? = null
        showScreen(880, 200, body = {
            click("Planning")
            val label = nodes().first { n ->
                n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == Template.Planner.label } == true
            }
            val tile = nodes().single { n ->
                n.config.contains(SemanticsActions.OnClick) && n.size.width == 52 && n.size.height == 68 &&
                    kotlin.math.abs(n.boundsInRoot.center.x - label.boundsInRoot.center.x) <= 1f
            }
            val b = tile.boundsInRoot
            snapshot().use { image ->
                org.jetbrains.skia.Bitmap.makeFromImage(image).use { bmp ->
                    verifyPlanner(bmp, b.center.x, b.top, 68f, 0xFFFFFFFF.toInt())
                }
            }
            assertTrue(tile.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(Template.Planner, selected)
        }) { TemplatePicker(Template.Blank) { selected = it } }

        val r = desk()
        showPanels(r, 1200) {
            r.editor.pagesOpen = true
            settle()
            click("Paper: Blank"); click("Planning"); settle()
            val tile = named(Template.Planner.label).last()
            val target = whole(tile)
            val visible = tile.boundsInRoot
            assertTrue(target.width >= 68f && target.height >= 84f, "Planner keeps its full Pages picker target: $target")
            assertTrue(visible.width >= target.width - 1f && visible.height >= target.height - 1f,
                "no clipped Planner tile: $visible versus $target")
            // PaperTiles centers an 82 dp column: 58 preview + 16 caption + 4 dp padding at each end.
            val top = target.top + (target.height - 82f) / 2f + 4f
            val cx = target.center.x
            snapshot().use { image ->
                org.jetbrains.skia.Bitmap.makeFromImage(image).use { bmp ->
                    val left = (cx - 23f).toInt()
                    val right = (cx + 23f).toInt()
                    val edge = deskLight.colors.outlineStrong.toArgb()
                    for (x in listOf(left, right)) {
                        val edgeRows = (top.toInt() + 3..top.toInt() + 54).count { y ->
                            (x - 1..x + 1).any { sx -> bmp.getColor(sx, y) == edge }
                        }
                        assertTrue(edgeRows >= 48, "the full 58 dp swatch edge is in view: $edgeRows border rows at $x")
                    }
                    // Find the backing color inside the outlined swatch, independent of the surrounding palette.
                    val fill = mutableMapOf<Int, Int>()
                    for (x in cx.toInt() - 15..cx.toInt() + 15) for (y in top.toInt() + 2..top.toInt() + 53) {
                        val p = bmp.getColor(x, y)
                        fill[p] = (fill[p] ?: 0) + 1
                    }
                    val paper = fill.maxBy { it.value }.key
                    verifyPlanner(bmp, cx, top, 58f, paper)
                }
            }
            click(Template.Planner.label)
            assertEquals(Template.Planner, r.editor.state.page(r.page)?.template)
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun deskSettingsAreGroupedBesideTheirRowsAndSearched() = runTest {
        val r = desk()
        showSettings(r, 1360, 800) {
            assertEquals(5, SettingsGroup.entries.size, "few groups")
            for (g in SettingsGroup.entries) assertTrue(has(g.label), g.label)
            assertTrue(text("Finger draws"))
            assertFalse(text("Sensitivity"), "pressure is under its heading")
            click("Pen pressure and lines")
            assertTrue(text("Sensitivity"))
            click(SettingsGroup.Appearance.label)
            assertTrue(text("Dark paper in dark mode"))
            assertTrue(named("Back").isNotEmpty())
            val list = named(SettingsGroup.Appearance.label).last().boundsInRoot
            assertTrue(named("Search settings").last().boundsInRoot.right <= 248f && list.right <= 248f, "search and groups are in the side list")
            val field = named("Search settings").first { it.config.contains(SemanticsActions.SetText) }
            assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("finger"))); settle()
            assertTrue(text("Finger draws") && !text("Dark paper in dark mode"), "search looks in every group")
            click(SettingsGroup.Appearance.label); settle()
            assertTrue(text("Dark paper in dark mode") && !text("Finger draws"), "choosing a group ends the search")
            // A slip still finds it, and the result's heading goes to where it lives.
            fun type(words: String) { named("Search settings").first { it.config.contains(SemanticsActions.SetText) }.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(words)); settle() }
            type("recylce bin")
            assertTrue(text("Trash"), "found through other words for it")
            click("Open Trash"); settle()
            assertTrue(text("Are my notes safe?") || has(SettingsFold.Trash.label), "the group is shown")
            assertTrue(text("A shorter time may delete old items for good."), "with its heading open")
            type("qqqq")
            assertTrue(text("Try one of these:"))
        }
        coroutineContext.cancelChildren()
    }

    @Test
    fun noSettingIsLostInTheFewGroups() = runTest {
        val r = desk()
        val actions = PlatformActions(backupAll = {}, restoreBackup = {}, importNotebookFile = {}, chooseBackupFolder = {}, testBackup = { _, _ -> null })
        // Height enough that nothing is scrolled out of the screen.
        showScreen(1360, 4000, {
            fun sees(vararg names: String) { for (n in names) assertTrue(text(n), n) }
            sees("Finger draws", "Scribble to erase", "Let me change drawn shapes", "Straight highlighter", "Highlighter behind ink")
            click(SettingsFold.Pen.label); sees("Pen pressure", "Sensitivity")
            click(SettingsFold.Undo.label); sees("Keep the history after closing", "Steps kept")
            click(SettingsGroup.Pages.label); sees("Paper", "Page size")
            click(SettingsFold.Zoom.label); sees("Double tap", "Fling", "Remember zoom for each notebook")
            click(SettingsFold.Pictures.label); sees("Hold to paste when fingers pan", "Shared files")
            click(SettingsGroup.Appearance.label); sees("Theme", "Colours", "Dark paper in dark mode", "Toolbar", "Left-handed layout", "Language")
            click(SettingsFold.Reading.label); sees("Text size", "Contrast")
            click(SettingsGroup.Notes.label); sees("Does the backup work?", "Health of the library", "Back up now")
            click(SettingsFold.Backup.label); sees("How often", "Copies kept", "Restore backup", "Import notebook file")
            click(SettingsFold.Trash.label); sees("Empty Trash on library refresh after")
            click(SettingsGroup.About.label); sees("Open a new sample notebook")
        }) { SettingsScreen(r.app, actions, "test", onPenTest = null) }
        coroutineContext.cancelChildren()
    }

    @Test
    fun settingsSearchMatchesEveryWord() {
        assertTrue(settingsMatch("dark PAPER", SettingsGroup.Appearance, "dark paper pages ink"))
        assertTrue(settingsMatch("appearance theme", SettingsGroup.Appearance, "theme light"))
        assertFalse(settingsMatch("dark pressure", SettingsGroup.Appearance, "dark paper"))
    }

    @Test
    fun wordsOnTheBandsAndTheTodayCardsCanBeReadInEveryTheme() {
        fun ok(fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color, min: Double, what: String) {
            val ratio = app.anotelly.core.ui.design.contrastRatio(fg, bg)
            assertTrue(ratio >= min, "$what is ${"%.2f".format(ratio)}")
        }
        for (t in DeskTheme.entries) for (night in listOf(false, true)) {
            val k = if (night) t.night else t.light
            val b = k.band
            val name = "${t.label} night=$night"
            for (ground in listOf(b.background, b.surfaceSunken)) { ok(b.onSurface, ground, 4.5, "$name band words"); ok(b.onSurfaceMuted, ground, 4.5, "$name band quiet words") }
            ok(b.onMarker, b.marker, 4.5, "$name place"); ok(b.onAccent, b.accent, 4.5, "$name button"); ok(b.accent, b.background, 3.0, "$name button on band")
            for (h in Hue.entries) { ok(k.colors.onSurface, h.ground(night), 4.5, "$name ${h.name} card"); ok(k.colors.onSurfaceMuted, h.ground(night), 4.5, "$name ${h.name} card, quiet") }
        }
    }

    @Test
    fun theDefaultAccentIsInkBlueAndEveryThemeHasItsOwn() {
        for (t in listOf(deskLight, deskNight)) for (colors in listOf(t.colors, t.shelf.colors)) {
            assertTrue(colors.accent.blue > colors.accent.green && colors.accent.green > colors.accent.red, "${colors.accent}")
        }
        for (side in listOf<(DeskTheme) -> DeskTokens>({ it.light }, { it.night })) {
            assertEquals(DeskTheme.entries.size, DeskTheme.entries.map { side(it).colors.accent }.toSet().size)
            assertEquals(DeskTheme.entries.size, DeskTheme.entries.map { side(it).colors.marker }.toSet().size)
        }
    }
}

/** A screen that is not the writing screen, in a window of [width] x [height]. */
private fun TestScope.showScreen(width: Int, height: Int, body: PanelWindow.() -> Unit, dark: Boolean = false, virtualTime: Boolean = false,
                                 content: @androidx.compose.runtime.Composable () -> Unit) {
    val size = androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize(width, height))
    val context = if (virtualTime) StandardTestDispatcher(testScheduler) else kotlinx.coroutines.Dispatchers.Unconfined
    val scene = androidx.compose.ui.ImageComposeScene(width, height, androidx.compose.ui.unit.Density(1f), context) {
        app.anotelly.core.ui.AnotellyTheme(dark = dark) { content() }
    }
    try { val w = PanelWindow(scene, width, height, this, size); w.settle(); w.body() } finally { scene.close() }
}

private fun TestScope.showLibrary(r: PanelRig, width: Int, height: Int, dark: Boolean = false, virtualTime: Boolean = false, body: PanelWindow.() -> Unit) =
    showScreen(width, height, body, dark, virtualTime) { LibraryScreen(r.app, r.platform) }

private fun TestScope.showSettings(r: PanelRig, width: Int, height: Int, body: PanelWindow.() -> Unit) =
    showScreen(width, height, body) { SettingsScreen(r.app, r.platform, "test", onPenTest = null) }
