package app.anotelly.core.model

import app.anotelly.core.model.audio.*
import kotlin.math.*
import kotlin.test.*

class SoundTest {
    private fun tone(hz: Double, seconds: Double, loud: Double = 9000.0) = ShortArray((Sound.RATE * seconds).toInt()) { (loud * sin(2 * PI * hz * it / Sound.RATE)).toInt().toShort() }
    private fun pitch(pcm: ShortArray): Double { var n = 0; for (i in 1 until pcm.size) if (pcm[i - 1] < 0 && pcm[i] >= 0) n++; return n * Sound.RATE.toDouble() / pcm.size }

    @Test fun soundSurvivesPackingAtAQuarterOfTheSize() {
        val pcm = ShortArray(16000) { (6000 * sin(it * 0.07) + 2500 * sin(it * 0.31)).toInt().toShort() }
        val packed = Adpcm.encode(pcm); val back = Adpcm.decode(packed)
        assertEquals(pcm.size, back.size); assertTrue(packed.size < pcm.size * 2 / 3.9)
        val noise = pcm.indices.sumOf { (pcm[it] - back[it]).toDouble().pow(2) }; val signal = pcm.sumOf { it.toDouble().pow(2) }
        assertTrue(10 * log10(signal / noise) > 20, "clear enough: ${10 * log10(signal / noise)} dB")
        assertEquals(0, Adpcm.decode(byteArrayOf(9, 9)).size); assertEquals(0, Adpcm.decode(Adpcm.encode(ShortArray(0))).size)
        assertEquals(3, Adpcm.decode(Adpcm.encode(shortArrayOf(1, 2, 3))).size)
    }

    @Test fun speedChangesTheLengthButNotThePitch() {
        val pcm = tone(220.0, 3.0)
        for (speed in listOf(0.5f, 0.75f, 1.5f, 2f, 3f)) {
            val c = SpeedChanger(speed); var n = 0; val parts = ArrayList<ShortArray>()
            // Fed in uneven bits, as the player does.
            while (n < pcm.size) { val k = minOf(1111, pcm.size - n); parts += c.push(pcm.copyOfRange(n, n + k)); n += k }
            val out = parts.fold(ShortArray(0)) { a, b -> a + b }
            assertTrue(abs(out.size * speed / pcm.size - 1) < 0.05, "$speed: ${out.size}")
            assertTrue(abs(pitch(out) - 220) < 12, "$speed: ${pitch(out)} Hz")
        }
    }

    @Test fun longSilencesAreCutAndCounted() {
        val s = SilenceSkipper(); val pcm = tone(300.0, 0.5) + ShortArray(Sound.RATE * 4) + tone(300.0, 0.5)
        val out = s.push(pcm)
        assertEquals(pcm.size.toLong(), out.size + s.skipped); assertTrue(out.size < Sound.RATE * 1.6)
    }

    @Test fun playTimeAndWallTimeAgreeAcrossAPause() {
        val r = Recording("r", "Class", 1000, listOf(SoundPiece("a", 1_000, Sound.PIECE), SoundPiece("b", 100_000, Sound.RATE * 10)))
        assertEquals(40_000, r.lengthMs)
        assertEquals(5_000, r.playTimeAt(6_000)); assertEquals(32_000, r.playTimeAt(102_000)); assertNull(r.playTimeAt(60_000), "paused then")
        assertEquals(102_000, r.wallTimeAt(32_000)); assertEquals(1 to Sound.PIECE.toLong(), r.pieceAt(Sound.PIECE + 5L)); assertNull(r.pieceAt(r.samples))
        assertEquals(r, Recording.decode(r.encode())); assertNull(Recording.decode("x"))
    }

    @Test fun barsFollowTheLoudness() {
        val loud = Recording.loudness(tone(200.0, 2.0) + ShortArray(Sound.RATE * 2))
        val r = Recording("r", "", 0, listOf(SoundPiece("a", 0, Sound.RATE * 4, loud)))
        val b = r.bars(4); assertTrue(b[0] > 0.5f && b[3] == 0f, b.toList().toString())
        assertEquals(44, Wav.header(10).size); assertEquals(20, Wav.bytes(ShortArray(10)).size)
    }

    @Test fun recordingsAreNotebookInformationThatCanBeUndone() {
        val s = NotebookState(NotebookMeta("n", "N", 0, 0))
        val r = Recording("r1", "Class", 5).encode()
        val op = app.anotelly.core.model.oplog.Operation.EditMeta(Recording.META + "r1", r)
        val inverse = app.anotelly.core.model.oplog.Inverses.of(s, op)
        assertTrue(s.apply(op)); assertEquals(mapOf("r1" to r), s.meta.audio)
        val m = app.anotelly.core.model.format.ManifestCodec.decode(app.anotelly.core.model.format.ManifestCodec.encode(s.meta, emptyList()))
        assertEquals(s.meta.audio, m.meta.audio)
        inverse.forEach(s::apply); assertTrue(s.meta.audio.isEmpty())
    }

    @Test fun mindMapLinesFollowTheirBoxesAndGoWithThem() {
        val a = newId(); val b = newId()
        fun box(id: String, x: Float) = PageElement(id, ElementKind.Text.id, x, 100f, 80f, 30f, text = "t")
        val s = NotebookState(NotebookMeta("n", "N", 0, 0)); s.restorePage(PageInfo("p", Template.Blank, 7200f, 5400f), emptyList(), listOf(box(a, 0f), box(b, 200f), MindMap.line(box(a, 0f), box(b, 200f))))
        val put = MindMap.follow(s, listOf(app.anotelly.core.model.oplog.Operation.PutElement("p", box(b, 400f)))).single() as app.anotelly.core.model.oplog.Operation.PutElement
        assertEquals(320f, put.element.w, 0.01f)
        assertTrue(MindMap.follow(s, listOf(app.anotelly.core.model.oplog.Operation.RemoveElement("p", a))).single() is app.anotelly.core.model.oplog.Operation.RemoveElement)
        assertEquals(listOf(b), MindMap.children(s.elements("p"), a).map { it.id })
    }

    @Test fun boardsGrowAndCropToWhatWasDrawn() {
        val p = PageInfo("p", Template.Dotted, Board.WIDTH, Board.HEIGHT)
        assertNull(Board.grow(p, Rect(3000f, 2000f, 3100f, 2100f)))
        val g = Board.grow(p, Rect(6900f, 2000f, 7000f, 2100f)) as app.anotelly.core.model.oplog.Operation.SetPageSize
        assertTrue(g.width > Board.WIDTH && g.height == Board.HEIGHT); assertNull(Board.grow(p.copy(width = 595f, height = 842f), Rect(0f, 0f, 590f, 840f)))
        val e = PageElement("e", ElementKind.Text.id, 3000f, 2000f, 100f, 40f, text = "hi")
        val c = Board.crop(p, emptyList(), listOf(e))
        assertTrue(c.page.width < 700f && c.elements[0].x in 36f..200f && c.elements[0].x + 100f <= c.page.width)
        val s = NotebookState(NotebookMeta("n", "N", 0, 0)); s.restorePage(PageInfo("q", Template.Lined, 595f, 842f), emptyList()); assertSame(s, Board.cropped(s))
    }
}
