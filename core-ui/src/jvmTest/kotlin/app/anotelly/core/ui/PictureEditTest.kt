package app.anotelly.core.ui

import app.anotelly.core.model.PictureEdit
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PictureEditTest {
    @Test fun projectiveCropMaskAndTone() = runTest {
        val p = Pixels(4,3,IntArray(12) { 0xff000000.toInt() or it })
        val base = PictureEdit()
        assertContentEquals(p.data,p.render(base,2400).data)
        val turned = p.render(base.copy(turns=1),2400)
        assertEquals(3,turned.width)
        assertEquals(p.data.first(),turned.data[2])
        val cropped = base.dragHandle(7,.5f,0f,false,0f)
        assertEquals(2,p.render(cropped,2400).width)
        val quad = base.dragHandle(0,.3f,.2f,true,0f)
        assertTrue(quad.validQuad())
        assertEquals(4,p.render(quad,2400).width)
        val masked = p.render(base.copy(outline=listOf(0f,0f,1f,0f,0f,1f),opacity=.5f),2400)
        assertEquals(0,masked.data.last())
        assertEquals(128,masked.data.first() ushr 24)
        val gray=p.render(base.copy(grayscale=true,brightness=.2f),2400).data.last()
        assertEquals(gray and 255,gray ushr 8 and 255)
        assertEquals(0,p.render(base,16,1f,false).data.first())
        assertNotEquals(0,p.render(base,16,1f,true).data.first())
    }

    @Test fun settingsRoundTripAndLimits() {
        val settings = PictureSettings(4096,85,false,2)
        assertEquals(settings,PictureSettings.read(settings.encode()))
        assertEquals(2400,PictureSettings.read("50000").side)
        assertTrue(sampleFactor(9500,9500,2400)>1)
    }
}
