package app.anotelly.core.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the gallery off screen at compact, medium and expanded widths, for both themes in light
 * and dark. With ANOTELLY_GALLERY_OUT set (a folder) it writes the PNGs there; without it only one
 * render runs, so the normal test run stays fast and does not touch docs/.
 */
class GalleryScreenshots {
    private fun render(theme: DesignTheme, dark: Boolean, width: GalleryWidth, density: Float = 1f): BufferedImage {
        val w = ((width.dp!! + 32) * density).toInt()
        var content = IntSize.Zero
        val scene = ImageComposeScene(w, (9000 * density).toInt(), Density(density)) {
            DsTheme(theme, dark) {
                Box(Modifier.fillMaxSize().background(Ds.colors.surface).padding(16.dp)) {
                    GalleryPanel(theme, dark, width, onContentSize = { content = it })
                }
            }
        }
        try {
            scene.render()
            val img = scene.render()
            val bytes = img.encodeToData(EncodedImageFormat.PNG)!!.bytes
            val full = ImageIO.read(ByteArrayInputStream(bytes))
            val h = minOf(full.height, content.height + (32 + 24) * density.toInt())
            return full.getSubimage(0, 0, full.width, h)
        } finally { scene.close() }
    }

    @Test
    fun rendersTheGalleryAtEveryWidth() {
        val out = System.getenv("ANOTELLY_GALLERY_OUT")?.takeIf { it.isNotBlank() }?.let { File(it).also { f -> f.mkdirs() } }
        if (out == null) {
            val img = render(DesignTheme.Neutral, false, GalleryWidth.Compact)
            assertTrue(img.height > 1000, "the gallery is taller than a screen: ${img.height}")
            return
        }
        for (t in DesignTheme.entries) for (dark in listOf(false, true)) for (w in listOf(GalleryWidth.Compact, GalleryWidth.Medium, GalleryWidth.Expanded)) {
            val img = render(t, dark, w)
            ImageIO.write(img, "png", File(out, "${t.id}-${if (dark) "dark" else "light"}-${w.name.lowercase()}.png"))
        }
    }
}
