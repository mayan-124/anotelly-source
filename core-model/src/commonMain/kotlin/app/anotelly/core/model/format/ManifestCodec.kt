package app.anotelly.core.model.format

import app.anotelly.core.model.NotebookMeta
import app.anotelly.core.model.Asset
import app.anotelly.core.model.Flashcard
import app.anotelly.core.model.PageElement
import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.PageSize
import app.anotelly.core.model.PdfRef
import app.anotelly.core.model.Template
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The note file format version. Bump only for breaking changes, and add a [ManifestMigration]. */
object NoteFormat {
    /**
     * 1: first format. 2 (batch B): page elements (tape, hidden areas, text, images, stickers),
     * flashcards, notebook assets, tags and favourite, custom page backgrounds. Version 1 files
     * are read through [FormatMigrations]; version 1 readers refuse version 2 files instead of
     * dropping the new data on a re-save. 3 (brush engine): stamp-brush strokes (stroke extension
     * 2). Only a notebook that contains one is written as 3 ([versionFor]), so notebooks without
     * stamp strokes still open in apps that read version 2. 4 (handwriting to text): inktext
     * elements; only a notebook that contains one is written as 4.
     */
    const val CURRENT_VERSION = 4

    /** The version a notebook with stamp strokes (and no inktext) is written as. */
    const val STAMP_VERSION = 3

    /** The version a notebook without stamp strokes is written as. */
    const val BASE_VERSION = 2

    /** The version to write: 4 with inktext, else 3 with a stamp-brush stroke, else 2. */
    fun versionFor(hasStampStrokes: Boolean, hasInkText: Boolean = false): Int = when {
        hasInkText -> CURRENT_VERSION
        hasStampStrokes -> STAMP_VERSION
        else -> BASE_VERSION
    }

    /**
     * Like [versionFor] with the state, for a notebook whose pages may not all be in memory: whether a
     * stamp-brush stroke exists is passed in ([hasStampStrokes], kept up to date by whoever opens pages),
     * inktext is read from the page elements, which are always in memory.
     */
    fun versionFor(state: app.anotelly.core.model.NotebookState, hasStampStrokes: Boolean): Int =
        versionFor(hasStampStrokes, state.pages.any { p -> state.elements(p.id).any { it.type == app.anotelly.core.model.ElementKind.InkText } })

    fun versionFor(state: app.anotelly.core.model.NotebookState): Int =
        versionFor(
            state.pages.any { p -> state.strokes(p.id).any { it.brush.stamp != null || app.anotelly.core.model.BrushIds.isStamp(it.brush.brushId) } },
            state.pages.any { p -> state.elements(p.id).any { it.type == app.anotelly.core.model.ElementKind.InkText } },
        )
}

@Serializable
data class ManifestDto(
    val formatVersion: Int,
    val id: String,
    val title: String,
    val createdAt: Long,
    val modifiedAt: Long,
    val pageWidth: Float,
    val pageHeight: Float,
    val defaultTemplate: String,
    val folderId: String? = null,
    val pdf: PdfDto? = null,
    val pages: List<PageDto> = emptyList(),
    /** v2: flashcards with their review state. */
    val cards: List<Flashcard> = emptyList(),
    /** v2: files stored in the notebook (`assets/<id>` entries / the asset table). */
    val assets: List<AssetDto> = emptyList(),
    val defaultBackground: String? = null,
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val cover: String? = null,
    val defaultPaper: Int? = null,
    /** Sound recordings by id. */
    val audio: Map<String, String>? = null,
    val minorVersion: Int? = null,
)

@Serializable
data class AssetDto(val id: String, val mime: String)

@Serializable
data class PdfDto(val file: String, val pageCount: Int)

@Serializable
data class PageDto(
    val id: String,
    val template: String,
    val width: Float,
    val height: Float,
    val pdfPageIndex: Int? = null,
    /** v2: page elements in drawing order. */
    val elements: List<PageElement> = emptyList(),
    /** v2: background asset of a custom-template page. */
    val background: String? = null,
    /** Paper colour, 0xRRGGBB. */
    val paper: Int? = null,
)

/** Upgrades a manifest JSON object from [from] to [from] + 1. */
class ManifestMigration(val from: Int, val migrate: (JsonObject) -> JsonObject)

/** Registered migrations, one per version step, each tested in VersioningTest. */
object FormatMigrations {
    val manifest: List<ManifestMigration> = listOf(
        // 1 → 2: every new field has a default (no elements, cards, assets or tags), so only the
        // version number changes.
        ManifestMigration(1) { o -> JsonObject(o + ("formatVersion" to JsonPrimitive(2))) },
        // 2 → 3: the new data (stamp presets) is in the stroke blobs and the log; nothing in the
        // manifest changes.
        ManifestMigration(2) { o -> JsonObject(o + ("formatVersion" to JsonPrimitive(3))) },
        // 3 → 4: inktext elements are new; older manifests have none.
        ManifestMigration(3) { o -> JsonObject(o + ("formatVersion" to JsonPrimitive(4))) },
    )

    fun upgrade(
        obj: JsonObject,
        fromVersion: Int,
        targetVersion: Int = NoteFormat.CURRENT_VERSION,
        migrations: List<ManifestMigration> = manifest,
    ): JsonObject {
        var current = obj
        var v = fromVersion
        while (v < targetVersion) {
            val m = migrations.firstOrNull { it.from == v }
                ?: throw FormatException("No migration from format version $v")
            current = m.migrate(current)
            v++
        }
        return current
    }
}

data class Manifest(
    val meta: NotebookMeta,
    val pages: List<PageInfo>,
    /** Page elements by page id (pages without elements are absent). */
    val elements: Map<String, List<PageElement>> = emptyMap(),
    val cards: List<Flashcard> = emptyList(),
    /** Assets the snapshot lists (their bytes are stored separately). */
    val assets: List<AssetDto> = emptyList(),
    /** The format version the manifest was written with (before it was brought up to date). */
    val storedVersion: Int = NoteFormat.BASE_VERSION,
)

object ManifestCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
    }

    fun encode(
        meta: NotebookMeta,
        pages: List<PageInfo>,
        elements: (pageId: String) -> List<PageElement> = { emptyList() },
        cards: Collection<Flashcard> = emptyList(),
        assets: Collection<Asset> = emptyList(),
        /** [NoteFormat.versionFor] the notebook. */
        formatVersion: Int = NoteFormat.BASE_VERSION,
        /** True when any stroke carries a group (the manifest cannot see strokes): raises the minor marker to 2. */
        strokeGroups: Boolean = false,
    ): String = json.encodeToString(
        ManifestDto.serializer(),
        ManifestDto(
            formatVersion = formatVersion,
            id = meta.id,
            title = meta.title,
            createdAt = meta.createdAt,
            modifiedAt = meta.modifiedAt,
            pageWidth = meta.pageSize.width,
            pageHeight = meta.pageSize.height,
            defaultTemplate = meta.defaultTemplate.id,
            folderId = meta.folderId,
            pdf = meta.pdf?.let { PdfDto(it.file, it.pageCount) },
            pages = pages.map { PageDto(it.id, it.template.id, it.width, it.height, it.pdfPageIndex, elements(it.id), it.background, it.paper) },
            cards = cards.toList(),
            assets = assets.map { AssetDto(it.id, it.mime) },
            defaultBackground = meta.defaultBackground,
            tags = meta.tags,
            favorite = meta.favorite,
            cover = meta.cover,
            defaultPaper = meta.defaultPaper,
            audio = meta.audio.takeIf { it.isNotEmpty() },
            minorVersion = minorFor(pages, elements, strokeGroups).let { if (meta.audio.isNotEmpty()) maxOf(4, it ?: 0) else it },
        ),
    )

    /** Marker for notebooks that use newer optional data: 5 = words with a look of their own; 4 = tables, graphs and sound; 3 = paper colours, headings and links; 2 = groups, "in front of ink"; 1 = picture fields. Older apps ignore it. */
    fun minorFor(pages: List<PageInfo>, elements: (String) -> List<PageElement>, strokeGroups: Boolean = false): Int? {
        if (pages.any { p -> elements(p.id).any { it.spans != null } }) return 5
        if (pages.any { p -> elements(p.id).any { app.anotelly.core.model.DrawnElement.isDrawn(it.type) } }) return 4
        if (pages.any { p -> p.paper != null || elements(p.id).any { it.heading != null || it.link != null } }) return 3
        if (strokeGroups || pages.any { p -> elements(p.id).any { it.group != null || it.over != null } }) return 2
        return 1.takeIf { pages.any { p -> elements(p.id).any {
            it.sourceAssetId != null || it.edit != null || it.locked != null || it.alt != null
        } } }
    }

    /**
     * Reads a manifest. Unknown fields are ignored; older versions are migrated; newer
     * versions throw [UnsupportedFormatVersionException]; malformed JSON throws [FormatException].
     */
    fun decode(
        text: String,
        currentVersion: Int = NoteFormat.CURRENT_VERSION,
        migrations: List<ManifestMigration> = FormatMigrations.manifest,
    ): Manifest {
        val obj = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw FormatException("Manifest is not valid JSON: ${e.message}")
        }
        val version = try {
            obj["formatVersion"]!!.jsonPrimitive.int
        } catch (e: Exception) {
            throw FormatException("Manifest has no formatVersion")
        }
        if (version > currentVersion) throw UnsupportedFormatVersionException(version, currentVersion)
        val upgraded = FormatMigrations.upgrade(obj, version, currentVersion, migrations)
        val dto = try {
            json.decodeFromJsonElement(ManifestDto.serializer(), upgraded)
        } catch (e: Exception) {
            throw FormatException("Manifest fields invalid: ${e.message}")
        }
        val meta = NotebookMeta(
            id = dto.id,
            title = dto.title,
            createdAt = dto.createdAt,
            modifiedAt = dto.modifiedAt,
            pageSize = PageSize(dto.pageWidth, dto.pageHeight),
            defaultTemplate = Template.fromId(dto.defaultTemplate),
            folderId = dto.folderId,
            pdf = dto.pdf?.let { PdfRef(it.file, it.pageCount) },
            defaultBackground = dto.defaultBackground,
            tags = dto.tags,
            favorite = dto.favorite,
            cover = dto.cover,
            defaultPaper = dto.defaultPaper,
            audio = dto.audio.orEmpty(),
        )
        val pages = dto.pages.map {
            PageInfo(it.id, Template.fromId(it.template), it.width, it.height, it.pdfPageIndex, it.background, it.paper)
        }
        val elements = dto.pages.filter { it.elements.isNotEmpty() }.associate { it.id to it.elements }
        return Manifest(meta, pages, elements, dto.cards, dto.assets, version)
    }
}
