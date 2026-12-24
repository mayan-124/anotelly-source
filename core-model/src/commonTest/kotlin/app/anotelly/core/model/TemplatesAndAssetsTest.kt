package app.anotelly.core.model

import app.anotelly.core.model.format.ByteWriter
import app.anotelly.core.model.format.ManifestCodec
import app.anotelly.core.model.oplog.Inverses
import app.anotelly.core.model.oplog.MetaKeys
import app.anotelly.core.model.oplog.OpLogCodec
import app.anotelly.core.model.oplog.OpLogEntry
import app.anotelly.core.model.oplog.Operation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TemplatesAndAssetsTest {
    private fun roundTrip(op: Operation): Operation {
        val e = OpLogEntry("d", 1, 2, op)
        return OpLogCodec.decodeFrame(OpLogCodec.encodeFrame(e))!!.op
    }

    @Test
    fun newTemplatesHaveLinesInsideThePage() {
        for (t in Template.builtIn - listOf(Template.Blank, Template.Lined, Template.Grid, Template.Dotted)) {
            val s = TemplateGeometry.shapes(t, 595f, 842f)!!
            assertTrue(s.major.isNotEmpty(), "$t")
            for (v in listOf(s.major, s.minor)) {
                assertEquals(0, v.size % 4)
                for (i in v.indices) assertTrue(v[i] in -0.01f..842.01f && (i % 2 == 1 || v[i] <= 595.01f), "$t coordinate ${v[i]}")
            }
            assertEquals(t, Template.fromId(t.id))
        }
        assertNull(TemplateGeometry.shapes(Template.Lined, 595f, 842f))
        assertFalse(Template.Custom in Template.builtIn)
        // Music: five lines per staff.
        assertEquals(0, TemplateGeometry.shapes(Template.Music, 595f, 842f)!!.major.size / 4 % 5)
    }

    @Test
    fun customBackgroundTravelsAsATrailingField() {
        val set = Operation.SetPageTemplate("p", Template.Custom, "asset1")
        assertEquals(set, roundTrip(set))
        val add = Operation.AddPage(PageInfo("p", Template.Custom, 595f, 842f, background = "asset1"), 0)
        assertEquals(add, roundTrip(add))
        assertEquals(Operation.SetPageTemplate("p", Template.Grid), roundTrip(Operation.SetPageTemplate("p", Template.Grid)))

        // A version 1 frame (no trailing field) still reads, with no background.
        val w = ByteWriter()
        w.byte(6); w.string("dev"); w.varULong(1); w.varULong(2); w.string("p"); w.string("grid")
        assertEquals(Operation.SetPageTemplate("p", Template.Grid, null), OpLogCodec.decodeEntry(w.toByteArray()).op)
    }

    @Test
    fun assetsAreStoredOnceAndListedInTheManifest() {
        val s = NotebookState(TestData.meta())
        s.apply(Operation.AddPage(PageInfo("p", Template.Lined, 595f, 842f), 0))
        val a = Asset("a1", "image/png", byteArrayOf(1, 2, 3))
        assertEquals(Operation.PutAsset(a), roundTrip(Operation.PutAsset(a)))
        assertTrue(s.apply(Operation.PutAsset(a)))
        assertFalse(s.apply(Operation.PutAsset(a)))
        assertEquals(emptyList(), Inverses.of(s, Operation.PutAsset(a)))

        val undo = Inverses.of(s, Operation.SetPageTemplate("p", Template.Custom, "a1"))
        s.apply(Operation.SetPageTemplate("p", Template.Custom, "a1"))
        assertEquals("a1", s.page("p")!!.background)
        undo.forEach { s.apply(it) }
        assertEquals(Template.Lined, s.page("p")!!.template)
        assertNull(s.page("p")!!.background)

        s.apply(Operation.SetPageTemplate("p", Template.Custom, "a1"))
        s.apply(Operation.EditMeta(MetaKeys.DEFAULT_BACKGROUND, "a1"))
        s.apply(Operation.EditMeta(MetaKeys.TAGS, "physics\n exam \nphysics\n"))
        s.apply(Operation.EditMeta(MetaKeys.FAVORITE, "1"))
        assertEquals(listOf("physics", "exam"), s.meta.tags)
        val m = ManifestCodec.decode(ManifestCodec.encode(s.meta, s.pages, s::elements, s.cards, s.assets.values))
        assertEquals(s.meta, m.meta)
        assertEquals(s.pages, m.pages)
        assertEquals(listOf("a1"), m.assets.map { it.id })
        assertTrue(m.meta.favorite)
    }
}
