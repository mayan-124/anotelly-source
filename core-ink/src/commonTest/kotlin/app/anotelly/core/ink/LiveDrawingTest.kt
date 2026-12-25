package app.anotelly.core.ink

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveDrawingTest {
    @Test
    fun onlyATabletGetsTheEngineLayer() {
        assertFalse(LiveDrawing.Auto.usesEngineLayer(360))
        assertFalse(LiveDrawing.Auto.usesEngineLayer(599))
        assertTrue(LiveDrawing.Auto.usesEngineLayer(600))
        assertTrue(LiveDrawing.Auto.usesEngineLayer(800))
        assertFalse(LiveDrawing.Compatibility.usesEngineLayer(800))
    }
}
