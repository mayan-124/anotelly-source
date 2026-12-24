package app.anotelly.core.ui

import app.anotelly.core.model.newId
import app.anotelly.core.ink.Palettes
import app.anotelly.core.ink.Palette
import app.anotelly.core.ui.ai.AiState.Companion.KEY as AI_KEY
import app.anotelly.core.ui.design.FilterChip
import app.anotelly.core.ui.design.Notices
import app.anotelly.core.ink.Beautifier
import app.anotelly.core.ui.design.DesignTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import app.anotelly.core.ui.design.Text
import app.anotelly.core.ui.design.Words
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.anotelly.core.ink.BRUSH_QUALITY_HELP
import app.anotelly.core.ink.LiveDrawing
import app.anotelly.core.ink.BrushQuality
import app.anotelly.core.ink.FavoritePen
import app.anotelly.core.ink.PenConfig
import app.anotelly.core.ink.PenPresets
import app.anotelly.core.ink.PressureStrength
import app.anotelly.core.ink.SavedColors
import app.anotelly.core.ink.WidthRange
import app.anotelly.core.ink.pressureCurve
import app.anotelly.core.ink.RecentColors
import app.anotelly.core.model.BrushIds
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PageSizes
import app.anotelly.core.model.PaintOrder
import app.anotelly.core.model.Template

/** User settings, stored in the database's setting table. Change on the UI thread. */
@Stable
private const val LANGUAGE = "ui.language"

class AppSettings(private val app: AppState) {
    var theme by mutableStateOf(ThemeMode.System)
        private set
    var darkPaper by mutableStateOf(false)
        private set
    /** Debug setting: which design colour theme the app uses (Neutral, the only one for now). */
    var designTheme by mutableStateOf(DesignTheme.Default)
        private set
    var pictures by mutableStateOf(PictureSettings())
        private set
    fun updatePictures(v: PictureSettings) { pictures = v; saveLatest(PICTURES, v.encode()) }
    /** Mirrors the Desk controls for left-handed use. */
    var leftHanded by mutableStateOf(false)
        private set
    /** Where the user docked the Desk's tool shelf; null uses the device's default. */
    var shelfEdge by mutableStateOf<ShelfEdge?>(null)
        private set
    var fingerDraws by mutableStateOf(app.pointerDrawsDefault)
        private set
    /** Highlighter is painted under the writing (docs/features/highlighter-behind-ink.md). */
    var highlighterBehind by mutableStateOf(true)
        private set
    var defaultTemplate by mutableStateOf(Template.Lined)
        private set
    var defaultPageSize by mutableStateOf(PageSize.A4)
        private set
    var favoritePens by mutableStateOf(emptyList<FavoritePen>())
        private set
    var recentColors by mutableStateOf(emptyList<Int>())
        private set
    /** Pens the user starred in the All pens sheet (shown first in the popover's quick row), in the order they were starred. */
    var pinnedPens by mutableStateOf(emptyList<String>())
        private set
    /** Pens used lately, most recent first (fills the quick row after the pinned ones). */
    var recentPens by mutableStateOf(emptyList<String>())
        private set
    var beautify by mutableStateOf(false)
        private set
    var snapShapes by mutableStateOf(true)
        private set
    var penGestures by mutableStateOf(PenGestures())
        private set
    var quickPen by mutableStateOf(QuickInk.Pen)
        private set
    var quickHighlighter by mutableStateOf(QuickInk.Highlighter)
        private set
    /** Quick colours and widths stand in the shelf when there is room. */
    var quickInkShown by mutableStateOf(true)
        private set
    /** The tools in the shelf, in the user's order. */
    var shelfTools by mutableStateOf(ShelfTools.default)
        private set
    var deskTheme by mutableStateOf(DeskTheme.Desk)
        private set
    /** The eraser removes tape it touches (recall tape). */
    var eraseTape by mutableStateOf(true)
        private set
    /** Flashcards are reviewed in the whole window. */
    var reviewFull by mutableStateOf(true)
        private set
    /** The first-tape hint was shown. */
    var tapeHintSeen by mutableStateOf(false)
        private set
    /** The Desk's three first-run tips were closed (More > Help > Quick tour shows them again). */
    var deskTipsSeen by mutableStateOf(false)
        private set
    /** The Desk's docked side panel (Windows, wide window): open, and its tab. */
    var sidePanelOpen by mutableStateOf(false)
        private set
    var sidePanelTab by mutableStateOf("pages")
        private set
    var holdMs by mutableStateOf(Beautifier.HOLD_MS)
        private set
    var eraser by mutableStateOf(EraserConfig())
        private set
    var palettes by mutableStateOf(emptyList<Palette>())
        private set
    private var paletteId by mutableStateOf("basic")
    /** The set of colours every tool offers. */
    val palette: Palette get() = (Palettes.ready + palettes).firstOrNull { it.id == paletteId } ?: Palettes.basic
    var savedColors by mutableStateOf(emptyList<Int>())
        private set
    /** Per pen: what the width slider spans (min, max), where the user changed it. */
    var widthRanges by mutableStateOf(emptyMap<String, Pair<Float, Float>>())
        private set
    /** Device pressure curve and strength (Android; Windows keeps its own in WindowsSettings). */
    var pressurePosition by mutableStateOf(0.5f)
        private set
    var pressureStrength by mutableStateOf(PressureStrength.DEFAULT)
        private set
    /** Every pen type's own settings (batch C). */
    var penConfigs by mutableStateOf(PenConfig.defaults())
        private set
    var shape by mutableStateOf(ShapeConfig())
    var bucket by mutableStateOf(BucketConfig())
    var pdfMarkup by mutableStateOf(PdfMarkupConfig())
        private set
    var textStyle by mutableStateOf(TextStyleConfig())
        private set
    /** Next text box's size and colour, and the chosen sticker. */
    var insert by mutableStateOf(InsertConfig())
        private set
    var lassoMode by mutableStateOf(LassoMode.Replace)
        private set
    var selectPrefs by mutableStateOf(SelectPrefs())
        private set
    var laserColor by mutableStateOf(LASER_COLORS[0])
        private set
    var laserSizeDp by mutableStateOf(LASER_SIZES[1].first)
        private set
    var laserFadeMs by mutableStateOf(DEFAULT_LASER_FADE_MS)
        private set
    var laserMode by mutableStateOf(LaserMode.Trail)
        private set
    /** How finely brushes and pens are rendered (shown where [AppState.brushQualitySetting]). */
    var brushQuality by mutableStateOf(BrushQuality.Default)
        private set
    /** Android: how the stroke under the pen is drawn (Settings, Brush quality). */
    var liveDrawing by mutableStateOf(LiveDrawing.Default)
        private set
    /** Show the frame-time panel in Settings under Diagnostics. */
    var diagnosticsOverlay by mutableStateOf(false)
        private set
    /** The pen type picked last. */
    var currentPen by mutableStateOf(BrushIds.INK_PEN)
        private set
    /** Two-finger tap undoes, three-finger tap redoes, and how quick a tap must be. */
    var fingerTaps by mutableStateOf(FingerTapSettings())
        private set
    /** Most undo (and redo) steps kept per notebook ([UndoHistory.CHOICES]). */
    var historyDepth by mutableStateOf(UndoHistory.DEFAULT_LIMIT)
        private set
    /** Undo and redo are saved with the notebook and come back when it is opened again. */
    var keepHistory by mutableStateOf(true)
        private set

    /** Ask once a day whether a new version is out (docs/features/updates.md). */
    var updateCheck by mutableStateOf(true)
        private set
    var updateCheckedAt = 0L
        private set

    /** Zoom, fling, double tap and remembered view (Pages and zoom). */
    var zoom by mutableStateOf(ZoomSettings())
        private set

    /** A language's tag, or empty to follow the device. */
    var language by mutableStateOf("")
        private set
    /** How large the app's words are: 1 is as designed. */
    var textSize by mutableStateOf(1f)
        private set
    fun updateTextSize(v: Float) { textSize = v.coerceIn(TEXT_SIZES.first(), TEXT_SIZES.last()); save(TEXT_SIZE, textSize.toString()) }
    /** Colours further apart: true, false, or null for what the system asks for. */
    var contrast by mutableStateOf<Boolean?>(null)
        private set
    fun updateContrast(v: Boolean?) { contrast = v; save(CONTRAST, v?.toString() ?: "system") }
    /** Set by the platform: the system asks for more contrast. */
    var systemContrast by mutableStateOf(false)
    val strongContrast: Boolean get() = contrast ?: systemContrast
    fun updateLanguage(tag: String) { language = tag; save(LANGUAGE, tag); speak() }
    private fun speak() { val t = language.ifEmpty { deviceLanguage() }; Words.use(t) { resourceBytes("lang/words.txt").decodeToString() }; datesIn(if (language.isEmpty() && Words.tag == "en") deviceLanguage() else Words.tag) }

    suspend fun load() {
        language = app.onStore { getSetting(LANGUAGE) }.orEmpty()
        speak()
        val values = app.onStore {
            migrateDeskLayoutPreferences()
            // The toolbar choice is read back on Android; on Windows it starts as Floating each time, as it did.
            val bars = if (app.pointerName.equals("Mouse", ignoreCase = true)) emptyList() else listOf(FLOATING, FULL_BAR)
            (KEYS + bars + (PenConfig.brushIds + OLD_PENS).map { penKey(it) } + PenConfig.brushIds.map { rangeKey(it) })
                .associateWith { getSetting(it) }
        }
        // Pen types: the ink pens replaced ballpoint, fountain and pen in the toolbar. Their first
        // start takes over the old pen's saved settings (and saves them under the new pen).
        val migrated = ArrayList<PenConfig>()
        penConfigs = PenConfig.brushIds.associateWith { id ->
            PenConfig.decode(id, values[penKey(id)])
                ?: OLD_PENS.firstOrNull { BrushIds.current(it) == id }?.let { old -> PenConfig.migrate(old, values[penKey(old)]) }?.also { migrated += it }
                ?: PenConfig.default(id)
        }
        for (c in migrated) save(penKey(c.brushId), PenConfig.encode(c))
        laserColor = values[LASER_COLOR]?.toLongOrNull(16)?.toInt() ?: LASER_COLORS[0]
        laserSizeDp = values[LASER_SIZE]?.toFloatOrNull()?.takeIf { it.isFinite() }?.takeIf { v -> LASER_SIZES.any { it.first == v } } ?: LASER_SIZES[1].first
        laserFadeMs = values[LASER_FADE]?.toIntOrNull()?.coerceIn(200, 10_000) ?: DEFAULT_LASER_FADE_MS
        laserMode = LaserMode.entries.firstOrNull { it.name == values[LASER_MODE] } ?: LaserMode.Trail
        currentPen = values[CURRENT_PEN]?.let { BrushIds.current(it) }?.takeIf { id -> PenPresets.pens.any { it.brushId == id } || (app.stampBrushes && PenPresets.stamps.any { it.brushId == id }) } ?: BrushIds.INK_PEN
        fingerTaps = FingerTapSettings(values[TAP_UNDO] != "false", values[TAP_REDO] != "false", TapSpeed.fromName(values[TAP_SPEED]))
        historyDepth = values[HISTORY_DEPTH]?.toIntOrNull()?.coerceIn(UndoHistory.MIN_LIMIT, UndoHistory.MAX_LIMIT) ?: UndoHistory.DEFAULT_LIMIT
        keepHistory = values[KEEP_HISTORY] != "false"
        updateCheck = values[UPDATE_CHECK] != "false"
        updateCheckedAt = values[UPDATE_AT]?.toLongOrNull() ?: 0L
        brushQuality = BrushQuality.fromName(values[BRUSH_QUALITY])
        diagnosticsOverlay = values[DIAGNOSTICS] == "true"
        liveDrawing = LiveDrawing.fromName(values[LIVE_DRAWING])
        theme = ThemeMode.fromId(values[THEME])
        textSize = values[TEXT_SIZE]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(TEXT_SIZES.first(), TEXT_SIZES.last()) ?: 1f
        contrast = values[CONTRAST]?.toBooleanStrictOrNull()
        darkPaper = values[DARK_PAPER] == "true"
        designTheme = DesignTheme.fromId(values[DESIGN_THEME])
        leftHanded = values[LEFT_HANDED] == "true"
        shelfEdge = ShelfEdge.fromId(values[SHELF_EDGE])
        floatingBar = values[FLOATING] != "false"
        simpleBar = values[SIMPLE_BAR] != "false"
        fullBar = values[FULL_BAR] == "true"
        fingerDraws = values[FINGER_DRAWS]?.let { it == "true" } ?: app.pointerDrawsDefault
        defaultTemplate = values[TEMPLATE]?.let { Template.fromId(it) } ?: Template.Lined
        defaultPageSize = PageSizes.decode(values[PAGE_SIZE])
        zoom = ZoomSettings.decode(values[ZOOM])
        favoritePens = FavoritePen.decode(values[FAVORITE_PENS]).map { it.copy(brushId = BrushIds.current(it.brushId)) }
        recentColors = RecentColors.decode(values[RECENT_COLORS])
        pinnedPens = decodeIds(values[PINNED_PENS])
        recentPens = decodeIds(values[RECENT_PENS])
        beautify = values[BEAUTIFY] == "true"
        snapShapes = values[SNAP] != "false"
        penGestures = PenGestures.decode(values[PEN_GESTURES])
        quickPen = QuickInk.decode(values[QUICK_PEN], QuickInk.Pen)
        quickHighlighter = QuickInk.decode(values[QUICK_HIGHLIGHTER], QuickInk.Highlighter)
        quickInkShown = values[QUICK_SHOWN] != "false"
        shelfTools = ShelfTools.decode(values[SHELF_TOOLS])
        deskTheme = DeskTheme.fromId(values[DESK_THEME])
        DeskTheme.current = deskTheme
        eraseTape = values[ERASE_TAPE] != "false"
        reviewFull = values[REVIEW_FULL] != "false"
        tapeHintSeen = values[TAPE_HINT] == "true"
        deskTipsSeen = values[DESK_TIPS] == "true"
        sidePanelOpen = values[SIDE_PANEL] == "true"
        sidePanelTab = values[SIDE_PANEL_TAB] ?: "pages"
        holdMs = values[HOLD]?.toIntOrNull()?.coerceIn(150, 3000) ?: Beautifier.HOLD_MS
        eraser = EraserConfig.decode(values[ERASER])
        shape = ShapeConfig.decode(values[SHAPE])
        bucket = BucketConfig.decode(values[BUCKET])
        pdfMarkup = PdfMarkupConfig.decode(values[PDF_MARKUP])
        textStyle = TextStyleConfig.decode(values[TEXT_STYLE])
        pictures = PictureSettings.read(values[PICTURES])
        insert = InsertConfig.decode(values[INSERT])
        lassoMode = LassoMode.entries.firstOrNull { it.name == values[LASSO_MODE] } ?: LassoMode.Replace
        selectPrefs = SelectPrefs.decode(values[SELECT_PREFS])
        savedColors = SavedColors.decode(values[SAVED_COLORS])
        palettes = Palettes.decode(values[PALETTES])
        paletteId = values[PALETTE] ?: "basic"
        widthRanges = PenConfig.brushIds.mapNotNull { id -> WidthRange.decode(values[rangeKey(id)])?.let { id to it } }.toMap()
        pressurePosition = values[PRESSURE_CURVE]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0.5f
        pressureStrength = values[PRESSURE_STRENGTH]?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, PressureStrength.MAX) ?: PressureStrength.DEFAULT
        app.handwriting.loadFrom(values[HandwritingSettings.KEY])
        app.hand.loadFrom(values[HandState.KEY])
        app.web.loadFrom(values[WebState.FAV], values[WebState.PAST])
        app.ai.loadFrom(values[AI_KEY])
        app.atlas.loadFrom(values[AtlasState.KEY])
        app.focus.loadFrom(values[FocusState.KEY_CONFIG], values[FocusState.KEY_LOG])
        app.activity.loadFrom(values[ActivityState.KEY])
        updateHighlighterBehind(values[HIGHLIGHTER_BEHIND] != "false", store = false)
    }

    private fun save(key: String, value: String) = app.launch { app.onStore { putSetting(key, value) } }

    private val latest = HashMap<String, String>()
    private val writing = HashSet<String>()

    /**
     * Saves [value] under [key], collapsing quick repeats (a slider being dragged): at most one
     * write per key is in flight, and the last value always gets written. UI thread.
     */
    private fun saveLatest(key: String, value: String) {
        latest[key] = value
        if (!writing.add(key)) return
        app.launch {
            try {
                while (true) {
                    val v = latest.remove(key) ?: break
                    app.onStore { putSetting(key, v) }
                }
            } finally {
                writing.remove(key)
            }
        }
    }

    fun updatePenConfig(c: PenConfig) {
        penConfigs = penConfigs + (c.brushId to c)
        saveLatest(penKey(c.brushId), PenConfig.encode(c))
    }

    fun updateCurrentPen(id: String) { currentPen = id; save(CURRENT_PEN, id) }

    /** Saves the laser's settings and gives them to [laser]. */
    fun updateLaser(laser: LaserState, color: Int = laserColor, sizeDp: Float = laserSizeDp, fadeMs: Int = laserFadeMs, mode: LaserMode = laserMode) {
        if (color != laserColor) { laserColor = color; save(LASER_COLOR, (color.toLong() and 0xFFFFFFFFL).toString(16)) }
        if (sizeDp != laserSizeDp) { laserSizeDp = sizeDp; save(LASER_SIZE, sizeDp.toString()) }
        if (fadeMs != laserFadeMs) { laserFadeMs = fadeMs; save(LASER_FADE, fadeMs.toString()) }
        if (mode != laserMode) { laserMode = mode; save(LASER_MODE, mode.name) }
        applyLaser(laser)
    }

    /** Copies the saved laser settings into [laser]. */
    fun applyLaser(laser: LaserState) {
        laser.color = laserColor
        laser.sizeDp = laserSizeDp
        laser.fadeMs = laserFadeMs
        laser.mode = laserMode
    }

    /** The activity log changes with every answered card: at most one write at a time, and the last one always lands. */
    internal fun saveActivity(value: String) = saveLatest(ActivityState.KEY, value)

    /** Highlighter is painted under other ink ([app.anotelly.core.model.PaintOrder], which every canvas and export reads). */
    fun updateHighlighterBehind(v: Boolean, store: Boolean = true) {
        highlighterBehind = v
        PaintOrder.highlighterBehind = v
        if (store) save(HIGHLIGHTER_BEHIND, v.toString())
    }

    /** Saves a value owned by another part of the app (focus timer). */
    internal fun saveRaw(key: String, value: String) { save(key, value) }

    fun updateBrushQuality(v: BrushQuality) { brushQuality = v; save(BRUSH_QUALITY, v.name) }
    fun updateDiagnosticsOverlay(v: Boolean) { diagnosticsOverlay = v; save(DIAGNOSTICS, v.toString()) }
    fun updateLiveDrawing(v: LiveDrawing) { liveDrawing = v; save(LIVE_DRAWING, v.name) }
    fun updateTheme(v: ThemeMode) { theme = v; save(THEME, v.id) }
    fun updateDesignTheme(v: DesignTheme) { designTheme = v; save(DESIGN_THEME, v.id) }
    fun updateLeftHanded(v: Boolean) {
        // A saved Left or Right shelf follows the hand.
        if (v != leftHanded) shelfEdge?.let { updateShelfEdge(it.mirrored()) }
        leftHanded = v; save(LEFT_HANDED, v.toString())
    }
    /** Two floating bars over the page instead of the shelf and the top bar (docs/features/floating-toolbar.md); the default once settings are loaded. */
    var floatingBar by mutableStateOf(false)
        private set
    /** Every button in the floating bar, not only the ones used all the time. */
    var fullBar by mutableStateOf(false)
        private set
    fun updateFullBar(v: Boolean) { fullBar = v; save(FULL_BAR, v.toString()) }
    fun updateFloatingBar(v: Boolean) { floatingBar = v; save(FLOATING, v.toString()) }
    /** Android's two slim bars, in place of the floating bars or the shelf (docs/features/android-clean-ui.md). */
    var simpleBar by mutableStateOf(true)
        private set
    fun updateSimpleBar(v: Boolean) { simpleBar = v; save(SIMPLE_BAR, v.toString()) }
    fun updateShelfEdge(v: ShelfEdge) { shelfEdge = v; save(SHELF_EDGE, v.id) }
    /** The Desk layout is on. */
    fun updateDarkPaper(v: Boolean) { darkPaper = v; save(DARK_PAPER, v.toString()) }
    fun updateFingerDraws(v: Boolean) { fingerDraws = v; save(FINGER_DRAWS, v.toString()) }
    fun updateDefaultTemplate(v: Template) { defaultTemplate = v; save(TEMPLATE, v.id) }
    fun updateDefaultPageSize(v: PageSize) {
        defaultPageSize = PageSizes.clamp(v)
        save(PAGE_SIZE, PageSizes.encode(defaultPageSize))
    }

    fun updateZoom(v: ZoomSettings) {
        zoom = v.clamped()
        save(ZOOM, zoom.encode())
    }

    /** Remembers where [notebookId] was left. At most one write in flight per notebook. */
    fun saveView(notebookId: String, m: ViewMemory) = saveLatest(ViewMemory.key(notebookId), m.encode())

    fun addFavoritePen(f: FavoritePen) {
        favoritePens = (favoritePens.filter { it != f } + f).takeLast(FavoritePen.MAX)
        save(FAVORITE_PENS, FavoritePen.encode(favoritePens))
    }

    fun removeFavoritePen(f: FavoritePen) {
        favoritePens = favoritePens.filter { it != f }
        save(FAVORITE_PENS, FavoritePen.encode(favoritePens))
    }

    /** Stars or un-stars [brushId] for the popover's quick row (new stars go last and a full row refuses another, so nothing shifts). */
    fun togglePinnedPen(brushId: String): Boolean {
        if (brushId !in pinnedPens && pinnedPens.size >= MAX_PINNED_PENS) return false
        pinnedPens = if (brushId in pinnedPens) pinnedPens - brushId else pinnedPens + brushId
        save(PINNED_PENS, pinnedPens.joinToString(","))
        return true
    }

    /** How many pens can be starred. */
    val pinLimit: Int get() = MAX_PINNED_PENS

    /** Notes that [brushId] was used, so the quick row can show recent pens. */
    fun usePen(brushId: String) {
        if (recentPens.firstOrNull() == brushId) return
        recentPens = (listOf(brushId) + recentPens.filter { it != brushId }).take(MAX_RECENT_PENS)
        save(RECENT_PENS, recentPens.joinToString(","))
    }

    private fun decodeIds(text: String?): List<String> = text.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** Remembers a colour picked from the colour dialog (most recent first). */
    fun useColor(argb: Int) {
        val next = RecentColors.push(recentColors, argb)
        if (next == recentColors) return
        recentColors = next
        save(RECENT_COLORS, RecentColors.encode(next))
    }

    fun updateEraser(c: EraserConfig) { eraser = c; saveLatest(ERASER, c.encode()) }
    fun updateShape(c: ShapeConfig) { shape = c; saveLatest(SHAPE, c.encode()) }
    fun updateBucket(c: BucketConfig) { bucket = c; saveLatest(BUCKET, c.encode()) }
    fun updatePdfMarkup(c: PdfMarkupConfig) { pdfMarkup = c; saveLatest(PDF_MARKUP, c.encode()) }
    fun quickInk(highlighter: Boolean) = if (highlighter) quickHighlighter else quickPen
    fun updateQuickInk(highlighter: Boolean, q: QuickInk) {
        if (highlighter) quickHighlighter = q else quickPen = q
        save(if (highlighter) QUICK_HIGHLIGHTER else QUICK_PEN, q.encode())
    }
    fun updateQuickInkShown(v: Boolean) { quickInkShown = v; save(QUICK_SHOWN, v.toString()) }
    fun updateShelfTools(ids: List<String>) { shelfTools = ShelfTools.clean(ids); save(SHELF_TOOLS, shelfTools.joinToString(",")) }
    fun updateDeskTheme(t: DeskTheme) { deskTheme = t; DeskTheme.current = t; save(DESK_THEME, t.id) }
    fun updatePenGestures(g: PenGestures) { penGestures = g; save(PEN_GESTURES, g.encode()) }
    fun updateInsert(c: InsertConfig) { insert = c; saveLatest(INSERT, c.encode()) }
    fun updateTextStyle(c: TextStyleConfig) { textStyle = c; saveLatest(TEXT_STYLE, c.encode()) }
    fun updateLassoMode(m: LassoMode) { lassoMode = m; saveLatest(LASSO_MODE, m.name) }
    fun updateSelectPrefs(p: SelectPrefs) { selectPrefs = p; saveLatest(SELECT_PREFS, p.encode()) }

    /** For fields that hold back the shortcuts while something is typed. */
    internal val shell get() = app.shell
    /** Says [text] with an Undo. */
    internal fun offer(text: String, back: () -> Unit) = app.offer(text, "Undo", back)
    fun choosePalette(id: String) { paletteId = id; save(PALETTE, id) }
    private fun storePalettes(next: List<Palette>) { palettes = next.take(Palettes.MAX); saveLatest(PALETTES, Palettes.encode(palettes)) }
    /** A new palette of one's own, chosen at once; false when there are too many already. */
    fun addPalette(name: String, colors: List<Int>): Boolean {
        if (palettes.size >= Palettes.MAX) return false
        val all = Palettes.ready + palettes; val base = Palettes.cleanName(name).ifEmpty { "My colours" }
        val free = if (all.none { it.name == base }) base else (2..99).map { "${base.take(Palettes.NAME - 3)} $it" }.first { n -> all.none { it.name == n } }
        val p = Palette(newId(), free, Palettes.cleanColors(colors), own = true)
        storePalettes(palettes + p); choosePalette(p.id); return true
    }
    /** Changes one's own palette [id]: its name, its colours or both. */
    fun changePalette(id: String, name: String? = null, colors: List<Int>? = null) = storePalettes(palettes.map { p ->
        if (p.id != id) p else p.copy(name = name?.let { Palettes.cleanName(it) }?.ifEmpty { null } ?: p.name, colors = colors?.let { Palettes.cleanColors(it) } ?: p.colors)
    })
    /** Removes one's own palette and returns what brings it back. */
    fun removePalette(id: String): () -> Unit {
        val before = palettes; val at = before.indexOfFirst { it.id == id }; if (at < 0) return {}
        val gone = before[at]; val used = paletteId == id; storePalettes(before - gone); if (used) choosePalette("basic")
        return { if (palettes.none { it.id == id }) storePalettes(palettes.toMutableList().also { it.add(at.coerceAtMost(it.size), gone) }); if (used) choosePalette(id) }
    }

    fun saveColor(argb: Int) = storeSavedColors(SavedColors.add(savedColors, argb))
    fun removeSavedColor(argb: Int) = storeSavedColors(savedColors - argb)
    private fun storeSavedColors(next: List<Int>) {
        if (next == savedColors) return
        savedColors = next
        saveLatest(SAVED_COLORS, SavedColors.encode(next))
    }

    fun widthRange(brushId: String): Pair<Float, Float> = widthRanges[brushId] ?: (PenConfig.MIN_WIDTH to PenConfig.MAX_WIDTH)

    /** Sets what [brushId]'s width slider spans; null puts the full range back. */
    fun updateWidthRange(brushId: String, range: Pair<Float, Float>?) {
        val v = range?.let { WidthRange.clamp(it.first, it.second) }
        widthRanges = if (v == null) widthRanges - brushId else widthRanges + (brushId to v)
        saveLatest(rangeKey(brushId), v?.let { WidthRange.encode(it) } ?: "")
    }

    fun updatePressurePosition(v: Float) { pressurePosition = v.coerceIn(0f, 1f); saveLatest(PRESSURE_CURVE, pressurePosition.toString()) }
    fun updatePressureStrength(v: Float) { pressureStrength = v.coerceIn(0f, PressureStrength.MAX); saveLatest(PRESSURE_STRENGTH, pressureStrength.toString()) }

    fun updateFingerTaps(v: FingerTapSettings) {
        if (v == fingerTaps) return
        val old = fingerTaps
        fingerTaps = v
        if (v.twoFingerUndo != old.twoFingerUndo) save(TAP_UNDO, v.twoFingerUndo.toString())
        if (v.threeFingerRedo != old.threeFingerRedo) save(TAP_REDO, v.threeFingerRedo.toString())
        if (v.speed != old.speed) save(TAP_SPEED, v.speed.name)
        app.editor?.fingerTaps = v
    }

    /** Sets how many steps undo keeps; the open notebook trims at once. */
    fun updateHistoryDepth(v: Int) {
        historyDepth = v.coerceIn(UndoHistory.MIN_LIMIT, UndoHistory.MAX_LIMIT)
        save(HISTORY_DEPTH, historyDepth.toString())
        app.editor?.historyLimit = historyDepth
    }

    fun updateKeepHistory(v: Boolean) { keepHistory = v; save(KEEP_HISTORY, v.toString()) }
    fun updateUpdateCheck(v: Boolean) { updateCheck = v; save(UPDATE_CHECK, v.toString()) }
    fun updateChecked(at: Long) { updateCheckedAt = at; save(UPDATE_AT, at.toString()) }

    fun updateBeautify(v: Boolean) { beautify = v; save(BEAUTIFY, v.toString()) }
    fun updateSnapShapes(v: Boolean) { snapShapes = v; save(SNAP, v.toString()) }
    fun updateReviewFull(v: Boolean) { reviewFull = v; save(REVIEW_FULL, v.toString()) }
    fun updateEraseTape(v: Boolean) { eraseTape = v; save(ERASE_TAPE, v.toString()) }
    fun markTapeHintSeen() { if (!tapeHintSeen) { tapeHintSeen = true; save(TAPE_HINT, "true") } }
    fun markDeskTipsSeen() { if (!deskTipsSeen) { deskTipsSeen = true; save(DESK_TIPS, "true") } }
    fun showDeskTipsAgain() { deskTipsSeen = false; save(DESK_TIPS, "false") }
    fun updateSidePanelOpen(v: Boolean) { sidePanelOpen = v; save(SIDE_PANEL, v.toString()) }
    fun updateSidePanelTab(v: String) { if (v != sidePanelTab) { sidePanelTab = v; save(SIDE_PANEL_TAB, v) } }
    fun updateHoldMs(v: Int) { holdMs = v; save(HOLD, v.toString()) }

    internal companion object {
        const val BRUSH_QUALITY = "brush.quality"
        const val DIAGNOSTICS = "diag.frameTimePanel"
        const val LIVE_DRAWING = "brush.liveDrawing"
        const val THEME = "ui.theme"
        const val DARK_PAPER = "ui.darkPaper"
        const val TEXT_SIZE = "ui.textSize"
        const val CONTRAST = "ui.contrast"
        val TEXT_SIZES = listOf(0.9f, 1f, 1.15f, 1.3f, 1.5f)
        const val DESIGN_THEME = "ui.designTheme"
        const val LEFT_HANDED = "ui.leftHanded"
        const val SHELF_EDGE = "ui.shelfEdge"
        const val FLOATING = "ui.floatingBar"
        const val SIMPLE_BAR = "ui.simpleBar"
        const val FULL_BAR = "ui.fullBar"
        const val FINGER_DRAWS = "input.fingerDraws"
        const val TEMPLATE = "new.template"
        const val PAGE_SIZE = "new.pageSize"
        const val ZOOM = "view.zoom"
        const val FAVORITE_PENS = "pens.favorites"
        const val RECENT_COLORS = "pens.recentColors"
        const val PINNED_PENS = "pens.pinned"
        const val RECENT_PENS = "pens.recent"
        const val MAX_PINNED_PENS = 5
        const val MAX_RECENT_PENS = 8
        const val BEAUTIFY = "pens.beautify"
        const val SNAP = "pens.snapShapes"
        const val ERASE_TAPE = "eraser.tape"
        const val REVIEW_FULL = "review.full"
        const val TAPE_HINT = "hints.tape"
        const val DESK_TIPS = "hints.desk"
        const val SIDE_PANEL = "ui.sidePanel"
        const val SIDE_PANEL_TAB = "ui.sidePanelTab"
        const val HOLD = "pens.holdMs"
        const val CURRENT_PEN = "pens.current"
        const val HIGHLIGHTER_BEHIND = "ink.highlighterBehind"
        const val PEN_GESTURES = "ink.gestures"
        const val QUICK_PEN = "ink.quick.pen"
        const val QUICK_HIGHLIGHTER = "ink.quick.highlighter"
        const val QUICK_SHOWN = "ink.quick.shown"
        const val SHELF_TOOLS = "ui.shelfTools"
        const val DESK_THEME = "ui.deskTheme"
        const val LASER_COLOR = "laser.color"
        const val LASER_SIZE = "laser.sizeDp"
        const val LASER_FADE = "laser.fadeMs"
        const val LASER_MODE = "laser.mode"
        fun penKey(brushId: String) = "pens.config.$brushId"
        fun rangeKey(brushId: String) = "pens.widthRange.$brushId"
        const val TAP_UNDO = "history.tapUndo"
        const val TAP_REDO = "history.tapRedo"
        const val TAP_SPEED = "history.tapSpeed"
        const val HISTORY_DEPTH = "history.depth"
        const val KEEP_HISTORY = "history.keep"
        const val UPDATE_CHECK = "update.check"
        const val UPDATE_AT = "update.at"
        const val ERASER = "eraser.config"
        const val SHAPE = "shape.config"
        const val BUCKET = "bucket.config"
        const val PDF_MARKUP = "pdf.markup"
        const val TEXT_STYLE = "text.style"
        const val PICTURES = "pictures.import"
        const val INSERT = "insert.defaults"
        const val LASSO_MODE = "lasso.mode"
        const val SELECT_PREFS = "select.prefs"
        const val SAVED_COLORS = "pens.savedColors"
        const val PALETTES = "colours.palettes"
        const val PALETTE = "colours.palette"
        const val PRESSURE_CURVE = "input.pressureCurve"
        const val PRESSURE_STRENGTH = "input.pressureStrength"

        /** Pens the ink pens replaced (their saved settings are migrated once). */
        val OLD_PENS = listOf(BrushIds.BALLPOINT, BrushIds.FOUNTAIN, BrushIds.PEN)
        val KEYS = listOf(
            BRUSH_QUALITY, DIAGNOSTICS, LIVE_DRAWING, THEME, TEXT_SIZE, CONTRAST, DARK_PAPER, DESIGN_THEME, LEFT_HANDED, SHELF_EDGE, FINGER_DRAWS, TEMPLATE, PAGE_SIZE, FAVORITE_PENS, RECENT_COLORS, PINNED_PENS, RECENT_PENS, BEAUTIFY, SNAP, ERASE_TAPE, REVIEW_FULL, PALETTES, PALETTE, TAPE_HINT, DESK_TIPS, SIDE_PANEL, SIDE_PANEL_TAB, HOLD, CURRENT_PEN, LASER_COLOR, LASER_SIZE, LASER_FADE, LASER_MODE,
            FocusState.KEY_CONFIG, FocusState.KEY_LOG, ActivityState.KEY, HIGHLIGHTER_BEHIND, PEN_GESTURES, QUICK_PEN, QUICK_HIGHLIGHTER, QUICK_SHOWN, SHELF_TOOLS, DESK_THEME, HandwritingSettings.KEY, HandState.KEY, WebState.FAV, WebState.PAST, AI_KEY, AtlasState.KEY, ERASER, SAVED_COLORS, PRESSURE_CURVE, PRESSURE_STRENGTH,
            SIMPLE_BAR, TAP_UNDO, TAP_REDO, TAP_SPEED, HISTORY_DEPTH, KEEP_HISTORY, ZOOM, SHAPE, BUCKET, PDF_MARKUP, TEXT_STYLE, PICTURES, INSERT, LASSO_MODE, SELECT_PREFS,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    app: AppState,
    actions: PlatformActions,
    versionName: String,
    onPenTest: (() -> Unit)?,
    /** Replaces the Input section with platform settings (Windows: pen input and pressure). */
    inputSection: (@Composable () -> Unit)? = null,
) {
    DeskSkin(app) {
        app.restorePreview?.let { RestoreDialog(app, it) }
        DeskSettings(app, actions, versionName, onPenTest, inputSection)
        VaultDialogs(app)
    }
}

// ---- Settings blocks ----

@Composable
internal fun ThemeSetting(s: AppSettings) {
    Label("Theme")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in ThemeMode.entries) FilterChip(s.theme == m, { s.updateTheme(m) }, label = { Text(m.name) })
    }
    Label("Colours")
    ThemeTiles(s)
}

/** The colour themes, each as a small picture of the app: desk, shelf, a page and the accent. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ThemeTiles(s: AppSettings) {
    val c = app.anotelly.core.ui.design.Ds.colors
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in DeskTheme.entries) {
            val k = if (c.dark) t.night else t.light
            app.anotelly.core.ui.design.DsTarget(
                name = "${t.label} colours", onClick = { s.updateDeskTheme(t) }, selected = s.deskTheme == t, select = app.anotelly.core.ui.design.DsSelect.Radio, tooltip = false,
                shape = app.anotelly.core.ui.design.DsShape.medium, visualHeight = 96.dp, visualMinWidth = 112.dp,
                look = { i -> app.anotelly.core.ui.design.DsLook(if (i.selected) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent, if (i.selected) c.accent else c.outline, if (i.selected) 2.dp else 1.dp) },
            ) { i ->
                Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.Canvas(Modifier.size(100.dp, 62.dp)) {
                        val u = size.width / 100f
                        fun box(color: androidx.compose.ui.graphics.Color, x: Float, y: Float, w: Float, h: Float, r: Float) =
                            drawRoundRect(color, androidx.compose.ui.geometry.Offset(x * u, y * u), androidx.compose.ui.geometry.Size(w * u, h * u), androidx.compose.ui.geometry.CornerRadius(r * u))
                        box(k.desk, 0f, 0f, 100f, 62f, 6f)
                        box(k.shelf.shelf, 4f, 6f, 13f, 50f, 5f)
                        box(k.shelf.colors.accent, 7f, 10f, 7f, 7f, 3.5f)
                        for (n in 1..3) box(k.shelf.button, 7f, 10f + n * 10f, 7f, 7f, 3.5f)
                        box(t.light.paper, 26f, 8f, 50f, 54f, 2f)
                        for (n in 0..3) box(t.light.rule, 31f, 18f + n * 9f, if (n == 3) 24f else 40f, 1.6f, 0f)
                        box(k.colors.accent, 81f, 6f, 14f, 9f, 4.5f)
                        box(k.colors.surface, 81f, 18f, 14f, 9f, 4.5f)
                    }
                    Text(t.label, style = MaterialTheme.typography.labelMedium, color = if (i.selected) c.onAccentSoft else c.onSurface)
                }
            }
        }
    }
}

@Composable
internal fun DarkPaperSetting(s: AppSettings) {
    SwitchRow("Dark paper in dark mode", "Pages turn dark grey; ink colours stay as written.", s.darkPaper) { s.updateDarkPaper(it) }
}

@Composable
internal fun FingerDrawsSetting(s: AppSettings) {
    SwitchRow(
        "Finger draws",
        "Off (recommended with a stylus): fingers pan and zoom, the stylus writes. " +
            "On: one finger draws, two fingers pan and zoom. Fingers are ignored while the stylus is near.",
        s.fingerDraws,
    ) { s.updateFingerDraws(it) }
}

@Composable
internal fun PressureBlock(s: AppSettings) {
    PressureSettings(s.pressurePosition, s.pressureStrength, s::updatePressurePosition, s::updatePressureStrength)
    PressureTestArea(pressureCurve(s.pressurePosition), s.pressureStrength)
}

@Composable
internal fun PenGestureSettings(s: AppSettings) {
    val g = s.penGestures
    SwitchRow("Scribble to erase", "Rub back and forth over ink with an ink pen to remove it. Undo is offered each time.", g.scribbleErase) { s.updatePenGestures(g.copy(scribbleErase = it)) }
    SwitchRow("Keep snapped shapes editable", "A shape you hold to snap can be resized, filled and changed. Off keeps it as ink.", g.editableShapes) { s.updatePenGestures(g.copy(editableShapes = it)) }
    SwitchRow("Straight highlighter", "Nearly straight highlighter strokes become straight lines.", g.straightHighlighter) { s.updatePenGestures(g.copy(straightHighlighter = it)) }
}

@Composable
internal fun HighlighterOrderSetting(s: AppSettings) {
    SwitchRow(
        "Highlighter behind ink",
        "Your writing stays crisp under a highlight, on the page and in exports. Off shows strokes in the order you drew them.",
        s.highlighterBehind,
    ) { s.updateHighlighterBehind(it) }
}

@Composable
internal fun DiagnosticsSetting(s: AppSettings) {
    SwitchRow(
        "Frame-time panel",
        "Shows how long each drawing step takes, over the page. Off by default.",
        s.diagnosticsOverlay,
    ) { s.updateDiagnosticsOverlay(it) }
}

@Composable
internal fun PenTestButton(onPenTest: () -> Unit) {
    OutlinedButton(onClick = onPenTest) { Text("Pen test and debug overlay") }
}

@Composable
internal fun BrushQualityBlock(s: AppSettings) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (q in BrushQuality.entries) FilterChip(s.brushQuality == q, { s.updateBrushQuality(q) }, label = { Text(q.label) })
    }
    Text(s.brushQuality.detail, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    Text(BRUSH_QUALITY_HELP, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Label("Live drawing")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in LiveDrawing.entries) FilterChip(s.liveDrawing == m, { s.updateLiveDrawing(m) }, label = { Text(m.label) })
    }
    Text(s.liveDrawing.detail, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    Text("Takes effect the next time you open a notebook.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

}

@Composable
internal fun NewNotebookSettings(s: AppSettings) {
    Label("Paper")
    TemplatePicker(s.defaultTemplate) { s.updateDefaultTemplate(it) }
    Label("Page size")
    PageSizePicker(s.defaultPageSize) { s.updateDefaultPageSize(it) }
}

internal fun hasBackup(actions: PlatformActions) =
    actions.backupAll != null || actions.restoreBackup != null || actions.importNotebookFile != null

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun BackupSettings(app: AppState, actions: PlatformActions) {
    ScheduleControls(app, actions)
    Text(
        "A backup is one file with every notebook, its PDF and its full edit history. " +
            "Preview before restoring. Existing notebooks stay untouched unless you select them for replacement.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        actions.backupAll?.let { OutlinedButton(onClick = it) { Text("Back up all notebooks") } }
        actions.restoreBackup?.let { OutlinedButton(onClick = it) { Text("Restore backup") } }
        actions.importNotebookFile?.let { OutlinedButton(onClick = it) { Text("Import notebook file") } }
    }
}

@Composable
internal fun LayoutSettings(s: AppSettings) {
    val android = LocalAndroidUi.current
    val simple = android && s.simpleBar
    fun bar(floating: Boolean) { if (android) s.updateSimpleBar(false); s.updateFloatingBar(floating) }
    Label("Toolbar")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (android) FilterChip(simple, { s.updateSimpleBar(true) }, label = { Text("Simple") })
        FilterChip(!simple && s.floatingBar, { bar(true) }, label = { Text("Floating") })
        FilterChip(!simple && !s.floatingBar, { bar(false) }, label = { Text("Shelf") })
    }
    if (!simple && s.floatingBar) SwitchRow("All buttons in the toolbar", "Off keeps the bar short: the other buttons are under + and More.", s.fullBar) { s.updateFullBar(it) }
    if (!simple && !s.floatingBar) {
    Label("Tool shelf position")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (e in ShelfEdge.entries) FilterChip(s.shelfEdge == e, { s.updateShelfEdge(e) }, label = { Text(e.label) })
    }
    Text(
        "Also in More > View. Until you choose, the shelf is at the top on a tablet, at the bottom on a phone and on the left on Windows.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    }
    SwitchRow(
        "Left-handed layout",
        "Mirrors Desk controls for left-handed use, including the default shelf position on Windows.",
        s.leftHanded,
    ) { s.updateLeftHanded(it) }
    SwitchRow("Quick colours in the tool shelf", "Your colours and widths, one tap each, when the window has room.", s.quickInkShown) { s.updateQuickInkShown(it) }
    var arranging by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { arranging = true }) { Text("Arrange the tools…") }
    if (arranging) app.anotelly.core.ui.shell.ArrangeToolsDialog(s) { arranging = false }
}

@Composable
internal fun DeveloperSettings(app: AppState) {
    val s = app.settings
    Label("Design theme (debug)")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in DesignTheme.entries) FilterChip(s.designTheme == t, { s.updateDesignTheme(t) }, label = { Text(t.label) })
    }
    Text(
        "Neutral is the only theme for now; another can be added later. The theme colours the whole app.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(onClick = { app.openGallery() }) { Text("Component gallery") }
    app.recognitionSamples?.let { RecognitionLab(app, it) }
}

@Composable
internal fun SampleSetting(app: AppState) {
    Text("The sample notebook shows the pen, highlighter, to-do lists, recall tape and flashcards on pages you can change.", style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onClick = { app.back(); app.library.openSample() }) { Text("Open a new sample notebook") }
}

@Composable
internal fun AboutSettings(app: AppState, versionName: String) {
    Text("Anotelly $versionName", style = MaterialTheme.typography.bodyMedium)
    Text(
        "Note file format version ${app.formatVersion}. Open-source components are listed in LICENSES.md.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    app.updates?.let { u ->
        SwitchRow("Tell me about new versions", "Asks GitHub once a day. Nothing about you or your notes is sent.", app.settings.updateCheck) { app.settings.updateUpdateCheck(it) }
        val percent = u.percent; val newer = u.available
        when {
            percent != null -> Text("Downloading $percent%", style = MaterialTheme.typography.bodyMedium)
            newer != null -> OutlinedButton(onClick = { u.update() }) { Text("Update to $newer") }
            else -> OutlinedButton(onClick = { u.check() }) { Text("Check for updates") }
        }
        u.said?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (app.crash?.last != null) TextButton(onClick = { app.crash?.showing = true }) { Text("Report of the last crash") }
    Text(Notices.READER_DATA, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (LocalAndroidUi.current) Text(Notices.MATERIAL, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var showLicences by remember { mutableStateOf(false) }
    TextButton(onClick = { showLicences = !showLicences }) { Text(if (showLicences) "Hide icon licence" else "Icon licence (Tabler Icons, MIT)") }
    if (showLicences) {
        Text(Notices.TABLER_NAME, style = MaterialTheme.typography.bodySmall)
        Text(Notices.TABLER_LICENCE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
/** A small heading inside a settings section. */
fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
}

@Composable
/** A setting with a title, a one-line explanation and a switch. */
fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            var open by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f, fill = false))
                if (detail.isNotEmpty()) app.anotelly.core.ui.design.InfoMark(open) { open = !open }
            }
            if (open) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}
