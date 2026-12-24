package app.anotelly.core.ui.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anotelly.core.model.audio.Recording
import app.anotelly.core.ui.*
import app.anotelly.core.ui.design.*

/** The strip under the top bar while something is recorded or played (docs/features/audio-notes.md). */
@Composable
internal fun SoundBar(ctx: ShellContext, /** Under the floating toolbar, as a rounded bar of its own. */ floating: Boolean = false, modifier: Modifier = Modifier) {
    val s = ctx.app.sound
    if (!s.active(ctx.editor)) return
    val c = Ds.colors
    val shape = DsShape.full
    val look = if (floating) modifier.blocksPen(ctx.editor, "soundBar").widthIn(max = 720.dp).fillMaxWidth().dsShadow(DsElevation.Floating, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape).padding(horizontal = DsSpace.md)
        else modifier.fillMaxWidth().background(c.surfaceRaised).border(0.5.dp, c.outline).padding(horizontal = DsSpace.sm)
    Row(
        look.heightIn(min = DsSize.touch),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.xs),
    ) {
        if (s.recording) {
            val on = s.mode == SoundState.Mode.Recording
            Box(Modifier.padding(horizontal = DsSpace.sm).size(12.dp).background(if (on && !s.waiting) c.danger else c.outlineStrong, DsShape.full))
            Text(SoundState.clock(s.positionMs), style = DsType.section, color = c.onSurface, modifier = Modifier.width(76.dp).semantics { contentDescription = Words.say(if (on && s.waiting) "Waiting for the microphone" else if (on) "Recording" else "Recording paused") })
            // The microphone's level: bars light up from the left.
            if (on && s.waiting) Text("Microphone in use or unplugged. Recording goes on when it is back.", style = DsType.caption, color = c.onSurface, maxLines = 2, modifier = Modifier.weight(1f))
            else Canvas(Modifier.weight(1f).height(18.dp)) {
                val n = (size.width / 7.dp.toPx()).toInt().coerceAtMost(48); val lit = (kotlin.math.sqrt(s.level) * n).toInt()
                for (k in 0 until n) drawRoundRect(if (k < lit) (if (k > n * 0.85f) c.danger else c.accent) else c.outline, Offset(k * 7.dp.toPx(), 0f), Size(4.dp.toPx(), size.height), CornerRadius(2.dp.toPx()))
            }
            DsIconButton(DsIcon.Flag, { s.mark("") }, name = "Mark this moment", iconSize = DsSize.iconChrome)
            if (on) DsIconButton(DsIcon.Pause, { s.pauseRecording() }, name = "Pause recording", iconSize = DsSize.iconChrome) else DsIconButton(DsIcon.Mic, { s.resumeRecording() }, name = "Go on recording", iconSize = DsSize.iconChrome)
            DsButton("Stop", { s.stop() }, kind = DsButtonKind.Danger, icon = DsIcon.Stop)
        } else {
            val r = s.current ?: return@Row
            DsIconButton(DsIcon.SkipBack, { s.skip(-10_000) }, name = "Back 10 seconds", iconSize = DsSize.iconChrome)
            if (s.mode == SoundState.Mode.Playing) DsIconButton(DsIcon.Pause, { s.pause() }, name = "Pause", iconSize = DsSize.iconChrome) else DsIconButton(DsIcon.Play, { s.resume() }, name = "Play", iconSize = DsSize.iconChrome)
            DsIconButton(DsIcon.SkipForward, { s.skip(10_000) }, name = "Forward 10 seconds", iconSize = DsSize.iconChrome)
            Waveform(r, s.positionMs, Modifier.weight(1f).height(36.dp)) { s.seek(it) }
            Text("${SoundState.clock(s.positionMs)} / ${SoundState.clock(r.lengthMs)}", style = DsType.caption, color = c.onSurfaceMuted, maxLines = 1)
            var menu by remember { mutableStateOf(false) }
            Box {
                DsPill("Speed ${speedText(s.speed)}", { menu = true }, text = speedText(s.speed), hasMenu = true)
                LayerMenu(menu, { menu = false }) {
                    for (v in SoundState.SPEEDS) DropdownMenuItem({ Text(speedText(v), style = if (v == s.speed) DsType.bodyStrong else DsType.body) }, { s.changeSpeed(v); menu = false })
                    DropdownMenuItem({ Text(if (s.skipSilence) "Keep silences" else "Skip silences") }, { s.skipSilence = !s.skipSilence; menu = false })
                    DropdownMenuItem({ Text(if (s.louder) "Normal loudness" else "Louder") }, { s.louder = !s.louder; menu = false })
                    DropdownMenuItem({ Text(if (s.replay) "Do not fade later ink" else "Fade later ink") }, { s.replay = !s.replay; menu = false })
                    DropdownMenuItem({ Text("Mark this moment") }, { s.mark(""); menu = false })
                    DropdownMenuItem({ Text("All recordings") }, { s.listOpen = true; menu = false })
                }
            }
            DsIconButton(DsIcon.Close, { s.stop() }, name = "Close player", iconSize = DsSize.iconChrome)
        }
    }
    if (s.playing) FollowSound(ctx)
}

private fun speedText(v: Float) = (if (v == v.toInt().toFloat()) "${v.toInt()}" else "$v") + "×"

/** The loudness of the whole recording; what was played is filled. Tap or drag to go somewhere. */
@Composable
private fun Waveform(r: Recording, at: Long, modifier: Modifier, onSeek: (Long) -> Unit) {
    val c = Ds.colors
    val length = r.lengthMs.coerceAtLeast(1)
    Canvas(
        modifier.semantics { contentDescription = Words.say("Place in the recording"); stateDescription = SoundState.clock(at) }
            .pointerInput(r.id, length) { detectTapGestures { onSeek((it.x / size.width * length).toLong()) } }
            .pointerInput(r.id, length) { detectHorizontalDragGestures { ch, _ -> ch.consume(); onSeek((ch.position.x / size.width * length).toLong()) } },
    ) {
        val step = 5.dp.toPx(); val n = (size.width / step).toInt().coerceAtLeast(1)
        val bars = r.bars(n); val done = at * n / length
        for (k in 0 until n) { val h = (0.12f + 0.88f * bars[k]) * size.height; drawRoundRect(if (k < done) c.accent else c.outlineStrong.copy(alpha = 0.55f), Offset(k * step, (size.height - h) / 2), Size(step * 0.6f, h), CornerRadius(step * 0.3f)) }
        for (m in r.marks) { val x = m.ms * size.width / length; drawLine(c.danger, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx()) }
    }
}

/** Turns to the page that was written on at the moment being played. */
@Composable
private fun FollowSound(ctx: ShellContext) {
    val s = ctx.app.sound
    val editor = ctx.editor
    val r = s.current ?: return
    // When each page was written on, from the ink that is in memory.
    val times = remember(editor, r.id, editor.version) { editor.pages.mapIndexedNotNull { i, p -> if (!editor.state.isLoaded(p.id)) null else editor.strokes(p.id).filter { it.startMs > 0 }.map { it.startMs to i } }.flatten().sortedBy { it.first } }
    val wall = r.wallTimeAt(s.positionMs)
    val page = remember(times, wall / 500) { val k = times.binarySearchBy(wall) { it.first }.let { if (it >= 0) it else -it - 2 }; times.getOrNull(k)?.takeIf { wall - it.first < 20_000 }?.second }
    LaunchedEffect(page) { if (page != null && s.mode == SoundState.Mode.Playing && page !in editor.viewport.visiblePages()) editor.viewport.animateToPage(page) }
}

/** Over the page while sound plays: what was being written now is marked, ink that came later is faded. */
@Composable
internal fun SoundInk(ctx: ShellContext) {
    val s = ctx.app.sound
    if (!s.playing || !s.active(ctx.editor)) return
    val r = s.current ?: return
    val editor = ctx.editor
    val c = Ds.colors
    val paper = LocalPaperColors.current
    Canvas(Modifier.fillMaxSize()) {
        @Suppress("UNUSED_EXPRESSION") editor.version
        val now = r.wallTimeAt(s.positionMs)
        val end = r.wallTimeAt(r.lengthMs)
        val vp = editor.viewport
        for (i in vp.visiblePages()) {
            val p = editor.pages.getOrNull(i) ?: continue
            if (!editor.state.isLoaded(p.id)) continue
            val sheet = paper.forPage(p).paper
            for (st in editor.strokes(p.id)) {
                val t = st.startMs
                if (t < r.startedAt || t > end) continue
                val b = st.bounds()
                val at = Offset(vp.pageToScreenX(i, b.left), vp.pageToScreenY(i, b.top)); val size = Size(b.width * vp.scale, b.height * vp.scale)
                if (t > now + 400) { if (s.replay) drawRect(sheet.copy(alpha = 0.72f), at, size) }
                else if (now - t < 2500) drawRoundRect(c.marker.copy(alpha = 0.38f * (1 - (now - t).coerceAtLeast(0) / 2500f)), at - Offset(4f, 4f), Size(size.width + 8f, size.height + 8f), CornerRadius(8f))
            }
        }
    }
}

/** Every recording of the notebook. */
@Composable
internal fun RecordingsBench(ctx: ShellContext) {
    val s = ctx.app.sound
    if (!s.listOpen) return
    val e = ctx.editor
    val c = Ds.colors
    var naming by remember { mutableStateOf<Recording?>(null) }
    TrackOverlay(e) { s.listOpen = false }
    e.observeContent()
    val all = s.recordings(e)
    BenchFrame("Recordings", { s.listOpen = false }, wide = 620.dp, action = if (s.recording) null else "Record", onAction = { s.listOpen = false; s.record() }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = DsSpace.md), verticalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
            if (all.isEmpty()) Text("Record while you write. Later, tap Play from here on any writing to hear what was said.", style = DsType.body, color = c.onSurfaceMuted)
            for (r in all) Column(Modifier.fillMaxWidth().background(c.surfaceSunken, DsShape.medium).padding(DsSpace.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm)) {
                    DsIconButton(DsIcon.Play, { s.play(r.id); s.listOpen = false }, name = "Play ${r.title}")
                    Column(Modifier.weight(1f)) {
                        app.anotelly.core.ui.design.Verbatim(r.title, style = DsType.bodyStrong, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(SoundState.clock(r.lengthMs) + "  " + formatDateTime(r.startedAt), style = DsType.caption, color = c.onSurfaceMuted)
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        DsIconButton(DsIcon.More, { menu = true }, name = "More for ${r.title}", iconSize = DsSize.iconChrome)
                        LayerMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Rename") }, { menu = false; naming = r })
                            ctx.app.capture.saveSound?.let { save -> DropdownMenuItem({ Text("Save as WAV") }, { menu = false; save(e, r) }) }
                            DropdownMenuItem({ Text("Delete", color = c.danger) }, { menu = false; s.delete(e, r) })
                        }
                    }
                }
                for (m in r.marks) Row(verticalAlignment = Alignment.CenterVertically) {
                    DsButton("${SoundState.clock(m.ms)}  ${m.label}", { s.play(r.id, m.ms); s.listOpen = false }, kind = DsButtonKind.Quiet, icon = DsIcon.Flag)
                    Spacer(Modifier.weight(1f))
                    DsIconButton(DsIcon.Remove, { s.unmark(e, r, m) }, name = "Remove mark ${m.label}", iconSize = DsSize.iconChrome)
                }
            }
        }
    }
    naming?.let { r -> TextInputDialog("Rename recording", "Name", r.title, "Rename", onDismiss = { naming = null }) { s.rename(e, r, it); naming = null } }
}
