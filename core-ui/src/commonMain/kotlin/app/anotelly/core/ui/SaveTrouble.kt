package app.anotelly.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.anotelly.core.storage.isDiskFull
import app.anotelly.core.storage.isStorageTrouble
import app.anotelly.core.ui.design.*

/** Why the latest changes are not on the disk, in words, and what helps. */
internal fun Throwable.asSaveTrouble(diskFull: Boolean): String = when {
    diskFull || isDiskFull() -> "The disk is full. Free some space; Anotelly keeps trying."
    isStorageTrouble() -> "The disk does not answer. Anotelly keeps trying."
    else -> "Something went wrong while saving. Anotelly writes the whole notebook again."
}

/** Stands over the page for as long as something is not saved, and leaves by itself (docs/features/safe-notes.md). */
@Composable
internal fun SaveTroubleBar(app: AppState, editor: EditorState, modifier: Modifier = Modifier) {
    val trouble by editor.session.trouble.collectAsState(); val c = Ds.colors; val t = trouble ?: return
    Row(modifier.padding(DsSpace.sm).widthIn(max = 560.dp).appear((-12).dp).dsShadow(DsElevation.Floating, DsShape.small).background(c.danger, DsShape.small).padding(horizontal = DsSpace.md, vertical = DsSpace.sm).semantics { liveRegion = LiveRegionMode.Assertive },
        Arrangement.spacedBy(DsSpace.sm), Alignment.CenterVertically) {
        DsIconImage(DsIcon.Info, c.onDanger, Modifier.size(20.dp))
        Column { Text("Your last changes are not saved yet", style = DsType.bodyStrong, color = c.onDanger); Text(t.asSaveTrouble(app.diskFull), style = DsType.body, color = c.onDanger) }
    }
}
