package app.anotelly.core.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Lays the gallery out and checks target sizes and accessible names on the real semantics tree. */
class DesignComponentsTest {
    private fun nodes(root: SemanticsNode): List<SemanticsNode> = listOf(root) + root.children.flatMap { nodes(it) }

    private fun semanticsOf(theme: DesignTheme, dark: Boolean, width: GalleryWidth): List<SemanticsNode> {
        val scene = ImageComposeScene(width.dp!! + 80, 12000, Density(1f)) {
            DsTheme(theme, dark) { Box(Modifier.width((width.dp!! + 80).dp)) { GalleryPanel(theme, dark, width) } }
        }
        try {
            scene.render()
            return nodes(scene.semanticsOwners.first().rootSemanticsNode)
        } finally { scene.close() }
    }

    private fun name(n: SemanticsNode): String =
        (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty() +
            n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()).trim()

    @Test
    fun everyControlHasA48TouchTargetAndA40VisualSize() {
        for (w in listOf(GalleryWidth.Compact, GalleryWidth.Expanded)) {
            val controls = semanticsOf(DesignTheme.Neutral, false, w).filter { it.config.getOrNull(DsControlKey) != null }
            assertTrue(controls.size > 100, "the gallery shows many controls, found ${controls.size}")
            for (n in controls) {
                val label = n.config[DsControlKey]
                // Dense controls (strip tools 34 dp, pills 36 dp, popover chips 28 dp, popover dots 20 dp in a 28 dp ring) are smaller on purpose (UI-2c).
                val dense = n.config.getOrNull(DsDenseKey) == true
                val touch = if (dense) 34 else 48; val visual = if (dense) 28 else 40
                assertTrue(n.size.width >= touch && n.size.height >= touch, "$label touch target ${n.size.width}x${n.size.height} < $touch dp")
                val v = n.config.getOrNull(DsVisualSizeKey)
                assertTrue(v != null && v.width >= visual && v.height >= visual, "$label visual size $v < $visual dp")
            }
        }
    }

    @Test
    fun everyClickableAndSliderHasAnAccessibleName() {
        for ((t, d) in listOf(DesignTheme.Neutral to false, DesignTheme.Neutral to true)) {
            val actionable = semanticsOf(t, d, GalleryWidth.Medium).filter {
                it.config.contains(SemanticsActions.OnClick) || it.config.contains(SemanticsActions.SetProgress)
            }
            assertTrue(actionable.size > 100, "found ${actionable.size}")
            for (n in actionable) assertTrue(name(n).isNotBlank(), "an unnamed control at ${n.boundsInRoot} (${t.label})")
        }
    }

    @Test
    fun theGalleryShowsEveryStateOfTheIconButton() {
        val names = semanticsOf(DesignTheme.Neutral, false, GalleryWidth.Compact).filter { it.config.getOrNull(DsControlKey) == "Undo" }
        assertTrue(names.size >= DsState.entries.size, "one Undo button per state, found ${names.size}")
    }
}
