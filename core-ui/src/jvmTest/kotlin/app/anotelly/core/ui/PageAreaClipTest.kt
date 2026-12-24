package app.anotelly.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** A page zoomed or panned past the page area must not draw over the header and toolbar above it. */
class PageAreaClipTest {
    @Test
    fun pageCanvasCannotDrawOverTheToolbar() {
        val scene = ImageComposeScene(200, 300, Density(1f)) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().height(60.dp).background(Color.Blue)) // header and toolbar
                PageArea(Modifier.weight(1f).fillMaxWidth()) { m ->
                    Canvas(m) {
                        // A page panned up and zoomed in: far larger than the area and starting above it.
                        drawRect(Color.Red, Offset(-500f, -400f), Size(2000f, 2000f))
                    }
                }
            }
        }
        val img = scene.render()
        val px = img.peekPixels()!!
        fun argb(x: Int, y: Int) = px.getColor(x, y)
        // Header pixels stay blue; the page area is red.
        for (y in listOf(0, 30, 59)) for (x in listOf(0, 100, 199)) assertEquals(0xFF0000FF.toInt(), argb(x, y), "header at $x,$y")
        assertEquals(0xFFFF0000.toInt(), argb(100, 61))
        assertEquals(0xFFFF0000.toInt(), argb(100, 299))
        scene.close()
    }
}
