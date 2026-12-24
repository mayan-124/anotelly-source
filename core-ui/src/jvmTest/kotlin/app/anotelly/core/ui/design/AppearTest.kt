package app.anotelly.core.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.*

class AppearTest {
    private val shown = mutableStateOf<Any>(1)
    private fun scene(still: Boolean) = ImageComposeScene(60, 60, Density(1f)) {
        CompositionLocalProvider(LocalReducedMotion provides still) { Box(Modifier.fillMaxSize().background(Color.White)) { Box(Modifier.size(40.dp).appear(10.dp, shown.value).background(Color.Black)) } }
    }
    private var t = 0L
    private fun ImageComposeScene.grey(ms: Long): Float { t += ms * 1_000_000; return render(t).toComposeImageBitmap().toPixelMap()[20, 30].red }

    @Test fun itFadesInAndThenStandsStill() {
        val s = scene(false)
        try {
            assertEquals(1f, s.grey(0), "nothing at first"); s.grey(16); val half = s.grey(40); assertTrue(half in 0.02f..0.98f, "on its way: $half"); repeat(20) { s.grey(16) }; assertEquals(0f, s.grey(16))
            var n = 0; while (s.hasInvalidations() && n++ < 20) s.grey(16); assertTrue(n < 20, "and asks for no more frames")
            shown.value = 2; assertTrue(s.grey(16) > .9f, "something else comes in again")
        } finally { s.close() }
    }

    @Test fun withoutMotionItIsThereAtOnce() { val s = scene(true); try { assertEquals(0f, s.grey(0)) } finally { s.close() } }
}
