package app.anotelly.core.ui.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.anotelly.core.ui.design.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/** Panel chrome shared by popovers, menus and the context bar: raised surface, floating shadow. */
@Composable
internal fun Modifier.floatingPanel(shape: androidx.compose.ui.graphics.Shape = DsShape.medium): Modifier {
    val c = Ds.colors
    return this.appear().dsShadow(DsElevation.Floating, shape).background(c.surfaceRaised, shape).border(1.dp, c.outline, shape)
}

/** The header every popover, sheet and dialog shares: the title and, optionally, a close button. */
@Composable
internal fun PanelHeader(title: String, onClose: (() -> Unit)?, modifier: Modifier = Modifier, small: Boolean = false) {
    Row(
        modifier.fillMaxWidth().padding(start = if (small) 12.dp else DsSpace.md, top = if (small) DsSpace.sm else DsSpace.xs, bottom = DsSpace.xs, end = if (small) 12.dp else DsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = if (small) DsType.bodyStrong else DsType.section, color = Ds.colors.onSurface, modifier = Modifier.weight(1f).semantics { paneTitle = Words.say(title) })
        if (onClose != null) DsIconButton(DsIcon.Close, onClose, name = "Close $title", shortcut = "Esc")
    }
}

/** A popover panel: title, content, and room for a "More options" group (see [DsMoreOptions]). */
@Composable
fun DsPopover(
    title: String,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    width: Dp = DsSize.popoverWidth,
    /** Scroll the content when the popover is given a maximum height (the header stays). Off by default: it needs bounded height. */
    scroll: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 218 dp wide by default, 12 dp radius, hairline border; items on the 8 dp grid (8 dp between groups, 12 dp side padding).
    Column(modifier.width(width).floatingPanel(DsShape.medium)) {
        PanelHeader(title, onClose, small = true)
        Column(
            Modifier.weight(1f, fill = false).let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
                .padding(start = 12.dp, end = 12.dp, bottom = DsSpace.sm + 4.dp),
            verticalArrangement = Arrangement.spacedBy(DsSpace.sm), content = content,
        )
    }
}

/**
 * Shows [content] in a popup next to the anchor it is placed in. Esc, Back and a tap outside call
 * [onDismiss]. Use [DsPopover] as the content.
 */
@Composable
fun DsPopoverHost(
    visible: Boolean,
    onDismiss: () -> Unit,
    alignment: Alignment = Alignment.BottomStart,
    offset: DpOffset = DpOffset(0.dp, 4.dp),
    content: @Composable () -> Unit,
) {
    if (!visible) return
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { IntOffset(offset.x.roundToPx(), offset.y.roundToPx()) }
    Popup(alignment = alignment, offset = px, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) { content() }
}

/** A menu panel (rows of [DsMenuItem]). */
@Composable
fun DsMenuPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.widthIn(min = 200.dp, max = 320.dp).floatingPanel(DsShape.medium).padding(vertical = DsSpace.xs), content = content)
}

/** A menu that opens under the anchor it is placed in. */
@Composable
fun DsMenu(expanded: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    DsPopoverHost(expanded, onDismiss) { DsMenuPanel(modifier, content) }
}

/**
 * A menu row, 40 dp tall (48 dp target). A disabled item with a [hint] replaces an empty-state
 * dialog ("Insert pages from... - no other notebook yet").
 */
@Composable
fun DsMenuItem(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DsIcon? = null,
    shortcut: String? = null,
    enabled: Boolean = true,
    hint: String? = null,
    checked: Boolean = false,
    danger: Boolean = false,
) {
    val c = Ds.colors
    DsTarget(
        name = label, onClick = onClick, modifier = modifier, enabled = enabled, selected = checked, select = if (checked) DsSelect.Toggle else DsSelect.None,
        role = androidx.compose.ui.semantics.Role.Button, tooltip = false, fillWidth = true, shape = DsShape.small,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onSurface, i)) },
    ) { i ->
        val fg = when { !i.enabled -> c.disabled(c.onSurface); danger -> c.danger; else -> c.onSurface }
        Row(Modifier.fillMaxWidth().padding(horizontal = DsSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm + 4.dp)) {
            Box(Modifier.size(DsSize.iconChrome)) { if (i.selected) DsIconImage(DsIcon.Check, fg, Modifier.size(DsSize.iconChrome)) else if (icon != null) DsIconImage(icon, fg, Modifier.size(DsSize.iconChrome)) }
            Column(Modifier.weight(1f)) {
                Text(label, style = DsType.body, color = fg, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (hint != null) Text(hint, style = DsType.caption, color = if (i.enabled) c.onSurfaceMuted else c.disabled(c.onSurface), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (shortcut != null && LocalShowShortcuts.current) Text(shortcut, style = DsType.caption, color = if (i.enabled) c.onSurfaceMuted else c.disabled(c.onSurface))
        }
    }
}

/** One action of a [DsContextBar]. */
class DsBarAction(val icon: DsIcon, val name: String = icon.label, val shortcut: String? = null, val enabled: Boolean = true, val onClick: () -> Unit)

/**
 * The bar that appears near a selection: 4 to 6 icon buttons and, when there are more actions,
 * a "More actions" overflow menu. It never covers the selection handles (the caller places it).
 */
@Composable
fun DsContextBar(actions: List<DsBarAction>, modifier: Modifier = Modifier, maxVisible: Int = 6) {
    val shown = if (actions.size > maxVisible) actions.take(maxVisible - 1) else actions
    val overflow = if (actions.size > maxVisible) actions.drop(maxVisible - 1) else emptyList()
    var open by remember { mutableStateOf(false) }
    Row(modifier.floatingPanel(DsShape.medium).padding(horizontal = DsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        for (a in shown) DsIconButton(a.icon, a.onClick, name = a.name, enabled = a.enabled, shortcut = a.shortcut)
        if (overflow.isNotEmpty()) Box {
            DsIconButton(DsIcon.MoreHorizontal, { open = true }, name = "More actions")
            DsMenu(open, { open = false }) {
                for (a in overflow) DsMenuItem(a.name, { open = false; a.onClick() }, icon = a.icon, shortcut = a.shortcut, enabled = a.enabled)
            }
        }
    }
}

/**
 * A sheet. In a compact window it rises from the bottom (full width, top corners round); in a
 * medium or expanded window it is a side sheet on the end edge. Same header, padding and
 * scrolling either way. Fill the parent: the scrim covers it and a tap on the scrim calls [onClose].
 */
@Composable
fun DsSheet(
    title: String,
    widthClass: WidthClass,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Ds.colors
    val bottom = widthClass == WidthClass.Compact
    // imePadding: the sheet ends above an on-screen keyboard, so its text fields stay visible.
    Box(modifier.fillMaxSize().imePadding()) {
        AnimatedVisibility(visible, enter = fadeIn(DsMotion.spec(DsMotion.SLOW_MS)), exit = fadeOut(DsMotion.spec(DsMotion.SLOW_MS))) {
            Box(Modifier.fillMaxSize().background(c.scrim).clickable(onClickLabel = "Close $title", interactionSource = null, indication = null, onClick = onClose).semantics { contentDescription = Words.say("Close $title") })
        }
        AnimatedVisibility(
            visible,
            modifier = Modifier.align(if (bottom) Alignment.BottomCenter else Alignment.CenterEnd),
            enter = if (bottom) slideInVertically(DsMotion.spec(DsMotion.SLOW_MS)) { it } else slideInHorizontally(DsMotion.spec(DsMotion.SLOW_MS)) { it },
            exit = if (bottom) slideOutVertically(DsMotion.spec(DsMotion.SLOW_MS)) { it } else slideOutHorizontally(DsMotion.spec(DsMotion.SLOW_MS)) { it },
        ) {
            val shape = if (bottom) RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp) else RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
            Column(
                (if (bottom) Modifier.fillMaxWidth().heightIn(max = 560.dp) else Modifier.widthIn(max = if (widthClass == WidthClass.Medium) 360.dp else 400.dp).fillMaxHeight())
                    .dsShadow(DsElevation.Sheet, shape).background(c.surfaceRaised, shape)
                    .semantics { paneTitle = Words.say(title) },
            ) {
                PanelHeader(title, onClose)
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = DsSpace.md, vertical = DsSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(DsSpace.md), content = content,
                )
            }
        }
    }
}

/** A dialog's panel: title, message, and up to two actions. For confirming, typing one value, or an error. */
@Composable
fun DsDialogPanel(
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    actions: @Composable RowScope.() -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = Ds.colors
    Column(
        modifier.widthIn(min = 280.dp, max = 400.dp).dsShadow(DsElevation.Sheet, DsShape.large).background(c.surfaceRaised, DsShape.large)
            .padding(DsSpace.lg).semantics { paneTitle = Words.say(title) },
        verticalArrangement = Arrangement.spacedBy(DsSpace.md),
    ) {
        Text(title, style = DsType.title, color = c.onSurface)
        if (message != null) Text(message, style = DsType.body, color = c.onSurfaceMuted)
        content?.invoke(this)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpace.sm, Alignment.End), content = actions)
    }
}

/** A dialog shown over the screen. Esc and a tap outside call [onDismiss]. */
@Composable
fun DsDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    message: String? = null,
    dismissLabel: String? = "Cancel",
    danger: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismiss) {
        DsDialogPanel(title, message = message, content = content, actions = {
            if (dismissLabel != null) DsButton(dismissLabel, onDismiss, kind = DsButtonKind.Quiet)
            DsButton(confirmLabel, onConfirm, kind = if (danger) DsButtonKind.Danger else DsButtonKind.Primary)
        })
    }
}

/** A toast: one line, an optional action. Announced to screen readers. */
@Composable
fun DsToast(message: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val c = Ds.colors
    Row(
        modifier.widthIn(min = 200.dp, max = 480.dp).appear(12.dp, message).dsShadow(DsElevation.Floating, DsShape.small).background(c.inverseSurface, DsShape.small)
            .padding(start = DsSpace.md, top = DsSpace.xs, bottom = DsSpace.xs, end = if (actionLabel != null) DsSpace.xs else DsSpace.md)
            .semantics { liveRegion = LiveRegionMode.Polite; contentDescription = message },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DsSpace.sm),
    ) {
        Text(message, style = DsType.body, color = c.onInverseSurface, modifier = Modifier.weight(1f, fill = false))
        if (actionLabel != null && onAction != null) {
            // The action reads on the inverse surface, so it takes the inverse colours.
            DsInverseAction(actionLabel, onAction)
        }
    }
}

@Composable
private fun DsInverseAction(label: String, onClick: () -> Unit) {
    val c = Ds.colors
    DsTarget(
        name = label, onClick = onClick, tooltip = false,
        look = { i -> DsLook(stateColor(Color.Transparent, c.onInverseSurface, i)) },
    ) { Text(label, style = DsType.bodyStrong, color = c.onInverseSurface, modifier = Modifier.padding(horizontal = DsSpace.sm + 4.dp)) }
}

/** Shows one toast at a time. A toast with an action stays until dismissed; others hide after 4 s. */
@Stable
class DsToastState {
    var message by mutableStateOf<String?>(null)
        private set
    var actionLabel by mutableStateOf<String?>(null)
        private set
    private var onAction: (() -> Unit)? = null
    var serial by mutableStateOf(0)
        private set

    fun show(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        this.message = message; this.actionLabel = actionLabel; this.onAction = onAction; serial++
    }

    fun dismiss() { message = null; actionLabel = null; onAction = null }
    internal fun act() { onAction?.invoke(); dismiss() }
    val autoHides get() = actionLabel == null

    companion object { const val HIDE_MS = 4000L }
}

@Composable
fun DsToastHost(state: DsToastState, modifier: Modifier = Modifier) {
    val msg = state.message
    LaunchedEffect(state.serial) {
        if (state.message != null && state.autoHides) { kotlinx.coroutines.delay(DsToastState.HIDE_MS); state.dismiss() }
    }
    Box(modifier.fillMaxWidth().padding(DsSpace.md), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(msg != null, enter = fadeIn(DsMotion.spec(DsMotion.STANDARD_MS)), exit = fadeOut(DsMotion.spec(DsMotion.STANDARD_MS))) {
            DsToast(msg ?: "", actionLabel = state.actionLabel, onAction = { state.act() })
        }
    }
}
