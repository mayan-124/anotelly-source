package app.anotelly.core.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*
import kotlinx.coroutines.delay

/** The 3D atlas over the page (docs/features/atlas-3d.md). */
@Composable
internal fun BoxScope.AtlasPanel(ctx: ShellContext) {
    if (!ctx.shell.atlasOpen) return
    val atlas = ctx.app.atlas; val c = Ds.colors; val close = { ctx.shell.atlasOpen = false }
    TrackLayer(close)
    LaunchedEffect(c.dark) { atlas.look(!c.dark) }
    var about by remember { mutableStateOf(false) }
    FloatingPanel(ctx, "atlas", "3D atlas", ctx.shell.atlasPlace, free = if (ctx.shell.aiOpen) 400.dp else 0.dp, close = close, bar = { small ->
        DsIconImage(DsIcon.Cube, c.accent, Modifier.padding(horizontal = DsSpace.sm).size(20.dp))
        Text("3D atlas", style = DsType.bodyStrong, color = c.onSurface, modifier = Modifier.weight(1f))
        DsIconButton(DsIcon.Info, { about = !about }, name = "About the 3D atlas", selected = about)
    }) {
        val view = atlas.view
        if (about) About(Modifier.weight(1f)) else if (view == null || atlas.failed) Column(Modifier.weight(1f).fillMaxWidth().padding(DsSpace.lg), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(if (atlas.stopped) "The 3D atlas stopped." else "The 3D atlas cannot be shown on this device.", style = DsType.title, color = c.onSurface, textAlign = TextAlign.Center)
            Text(if (atlas.stopped) "The device ran short of memory. Close other apps, then open the atlas again." else MISSING, style = DsType.body, color = c.onSurfaceMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = DsSpace.sm))
        } else {
            view(atlas, Modifier.weight(1f).fillMaxWidth())
            // An engine too old for the page never answers.
            LaunchedEffect(atlas) { delay(20_000); if (!atlas.ready) atlas.failed = true }
        }
    }
    DisposableEffect(atlas) { onDispose { atlas.failed = false; atlas.stopped = false } }
}

private const val MISSING = "It needs the web view of the system. On Windows, install Microsoft Edge WebView2; on Android, update \"Android System WebView\" in the Play Store."

@Composable
private fun About(modifier: Modifier) = Column(modifier.fillMaxWidth().background(Ds.colors.surface).verticalScroll(rememberScrollState()).padding(DsSpace.md), Arrangement.spacedBy(DsSpace.sm)) {
    val c = Ds.colors
    @Composable fun Part(h: String, t: String) { Text(h, style = DsType.section, color = c.onSurface); Text(t, style = DsType.body, color = c.onSurface) }
    Part("What you can do", "Drag to turn, pinch or use the wheel to come closer, tap a part to learn its name. Hold a part to take it away. The buttons at the left pull the model apart, cut it open and make it see-through; Undo brings everything back.")
    Part("With your notes", "The camera puts the view on your page as a picture. Its badge opens the same view again. Parts can become text or flashcards. Select a word in your notes and choose Show in 3D to find it here.")
    Part("Keys", "Space turns, + and − zoom, C cuts, L shows names, F finds. With a part chosen: H hides it, I shows it alone, X makes it see-through. Ctrl+Z undoes, F10 closes.")
    Part("For learning, not for medicine", "The models show typical bodies and are simplified. Do not use them for diagnosis or treatment.")
    Part("Where the models come from", "Body: BodyParts3D, © The Database Center for Life Science licensed under CC Attribution 4.0 International. Organs: Human Reference Atlas 3D Reference Object Library, HuBMAP Consortium, CC BY 4.0, from the Visible Human data of the US National Library of Medicine; brain by the Allen Institute. They were simplified, named and coloured for Anotelly. Cells, molecules, crystals, planets and solids were made for Anotelly. Drawn with three.js (MIT). Everything works without internet.")
}
