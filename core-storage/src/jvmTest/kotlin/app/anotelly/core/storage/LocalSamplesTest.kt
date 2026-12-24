package app.anotelly.core.storage

import app.anotelly.core.model.*
import kotlin.test.*

class LocalSamplesTest {
    @Test fun privateRoundTripAndSplitIsolation() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val store = LocalSamples(root, "Test")
            val points = StrokePoints.Builder()
            points.add(1f, 1f, 0.5f, timeMs = 0)
            points.add(3f, 2f, 0.5f, timeMs = 37)
            val stroke = Stroke("one", BrushSpec("pen", -1, 1f), points.build(), 12345L)
            val sample = RecognitionSample("a", false, "en", "Hello", false, listOf(stroke))
            store.save(sample)
            val (id, stored) = store.load().entries.single()
            assertEquals("Hello", stored.label)
            assertContentEquals(app.anotelly.core.model.format.StrokeCodec.encode(sample.strokes),
                app.anotelly.core.model.format.StrokeCodec.encode(stored.strokes))
            assertFails { store.save(sample.copy(heldOut = true, label = "other")) }
            assertFails { store.save(sample.copy(heldOut = true, session = "b", label = " hello ")) }
            assertFails { store.delete("../other") }
            assertFails { store.cohort("en") }
            store.save(sample.copy(heldOut = true, session = "b", label = "Other"))
            val frozen = store.cohort("en")
            assertEquals(2, frozen.second.size)
            assertEquals(frozen.first, LocalSamples(root, "Test").cohort("en").first)
            store.save(sample.copy(label = "Draw circle", negative = true))
            assertNotEquals(frozen.first, store.cohort("en").first)
            store.load().keys.filterNot { it == id }.forEach(store::delete)
            root.resolve(id).writeBytes(byteArrayOf(1))
            assertFails { store.load() }
            store.delete(id)
            assertTrue(store.load().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
