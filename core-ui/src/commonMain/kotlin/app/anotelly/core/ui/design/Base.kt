@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package app.anotelly.core.ui.design

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import app.anotelly.core.ui.design.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** The states every control has. The gallery can force one to show it without a mouse or keyboard. */
enum class DsState(val label: String) {
    Default("Default"), Hover("Hover"), Pressed("Pressed"), Selected("Selected"), Disabled("Disabled"), Focus("Focus");
}

/** When set, controls draw this state (gallery and screenshots only). */
val LocalForcedState = compositionLocalOf<DsState?> { null }

/**
 * True when the main pointer is a finger (Android and any coarse pointer): the shell then uses finger-size controls (strip tools 48 dp targets drawn 44 dp,
 * popover chips 40 dp tall with a 48 dp target, colour dots 48 dp targets). Windows with a mouse or pen keeps the compact sizes.
 */
val LocalFingerSized = staticCompositionLocalOf { false }

/** Windows shows shortcuts in tooltips; Android turns this off and shows only the name on long-press. */
val LocalShowShortcuts = staticCompositionLocalOf { true }

/** What a control knows about itself while it draws. */
@Immutable
class DsInteraction(
    val hovered: Boolean,
    val pressed: Boolean,
    val focused: Boolean,
    val selected: Boolean,
    val enabled: Boolean,
)

/** How a control's colours change with its state. */
@Immutable
class DsLook(val container: Color, val border: Color? = null, val borderWidth: Dp = 1.dp)

/** Test hook: the drawn (visual) size of a control, as opposed to its touch target. */
val DsVisualSizeKey = SemanticsPropertyKey<IntSize>("DsVisualSize")
var SemanticsPropertyReceiver.dsVisualSize by DsVisualSizeKey

/** Marks a node as one of this design system's interactive controls (used by the tests). */
val DsControlKey = SemanticsPropertyKey<String>("DsControl")
var SemanticsPropertyReceiver.dsControl by DsControlKey

/** Set on the denser controls (strip tools, pills, popover chips and dots): smaller than the 40 dp visual / 48 dp target of the rest, on purpose. */
val DsDenseKey = SemanticsPropertyKey<Boolean>("DsDense")
var SemanticsPropertyReceiver.dsDense by DsDenseKey

enum class DsSelect { None, Toggle, Radio }

/** [base] with a hover or pressed overlay of [overlay] on top. */
fun stateColor(base: Color, overlay: Color, i: DsInteraction): Color = when {
    !i.enabled -> base
    i.pressed -> overlay.copy(alpha = 0.14f).compositeOver(base)
    i.hovered -> overlay.copy(alpha = 0.08f).compositeOver(base)
    else -> base
}

/** Draws the 2 dp focus outline with a 2 dp gap, outside the control. */
fun Modifier.dsFocusRing(visible: Boolean, color: Color, shape: Shape): Modifier = if (!visible) this else drawWithContent {
    drawContent()
    val gap = DsSize.focusGap.toPx(); val w = DsSize.focusStroke.toPx()
    val off = gap + w / 2
    val corner = when (shape) {
        androidx.compose.foundation.shape.CircleShape -> size.height / 2 + off
        else -> (shape as? androidx.compose.foundation.shape.RoundedCornerShape)?.topStart?.toPx(size, this)?.let { it + off } ?: (8.dp.toPx() + off)
    }
    drawRoundRect(
        color, topLeft = Offset(-off, -off), size = Size(size.width + 2 * off, size.height + 2 * off),
        cornerRadius = CornerRadius(corner), style = Stroke(w),
    )
}

/**
 * The shared base of every interactive control. An outer box is the touch target (at least
 * 48 dp square). Inside it is the visual control, [visualHeight] tall (40 dp by default), which
 * draws the container, border and focus outline. It reads hover, press and focus from an
 * interaction source, has one accessible [name], and shows a tooltip with the name and
 * [shortcut] (on hover on Windows, on long-press on touch).
 */
@Composable
internal fun DsTarget(
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    select: DsSelect = DsSelect.None,
    role: Role = Role.Button,
    visualHeight: Dp = DsSize.control,
    visualMinWidth: Dp = DsSize.control,
    shape: Shape = DsShape.small,
    shortcut: String? = null,
    tooltip: Boolean = true,
    /** The tooltip's words when they differ from the accessible [name]. */
    tooltipName: String = name,
    onLongClick: (() -> Unit)? = null,
    touchHeight: Dp = DsSize.touch,
    touchWidth: Dp = DsSize.touch,
    fillWidth: Boolean = false,
    look: @Composable (DsInteraction) -> DsLook,
    content: @Composable BoxScope.(DsInteraction) -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val forced = LocalForcedState.current
    val i = DsInteraction(
        hovered = hovered || forced == DsState.Hover,
        pressed = pressed || forced == DsState.Pressed,
        focused = focused || forced == DsState.Focus,
        selected = selected || forced == DsState.Selected,
        enabled = enabled && forced != DsState.Disabled,
    )
    val l = look(i)
    val colors = Ds.colors
    var visual by remember { mutableStateOf(IntSize.Zero) }

    val interact = when {
        onLongClick != null -> Modifier.combinedClickable(
            interactionSource = src, indication = null, enabled = i.enabled, role = role, onLongClick = onLongClick, onClick = onClick,
        ).semantics { if (select != DsSelect.None) this.selected = selected }
        select == DsSelect.Toggle -> Modifier.toggleable(
            value = selected, interactionSource = src, indication = null, enabled = i.enabled, role = role, onValueChange = { onClick() },
        )
        select == DsSelect.Radio -> Modifier.selectable(
            selected = selected, interactionSource = src, indication = null, enabled = i.enabled, role = role, onClick = onClick,
        )
        else -> Modifier.clickable(interactionSource = src, indication = null, enabled = i.enabled, role = role, onClick = onClick)
    }

    val body: @Composable () -> Unit = {
      Box(
        modifier = modifier
            .let { if (fillWidth) it.fillMaxWidth() else it }
            .defaultMinSize(minWidth = touchWidth, minHeight = touchHeight)
            .hoverable(src)
            .then(interact)
            .semantics(mergeDescendants = true) {
                contentDescription = Words.say(name)
                dsVisualSize = visual
                dsControl = name
                if (visualHeight < DsSize.control || touchHeight < DsSize.touch || touchWidth < DsSize.touch) dsDense = true
                if (!i.enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .let { if (fillWidth) it.fillMaxWidth() else it }
                .heightIn(min = visualHeight)
                .widthIn(min = visualMinWidth)
                .onSizeChanged { visual = it }
                .dsFocusRing(i.focused && i.enabled, colors.focusRing, shape)
                .background(l.container, shape)
                .let { if (l.border != null) it.border(l.borderWidth, l.border, shape) else it },
            contentAlignment = Alignment.Center,
        ) { content(i) }
      }
    }
    if (tooltip) DsTooltipHost(tooltipName, shortcut, body) else body()
}

/** Wraps [anchor] in a tooltip that shows [name] and [shortcut]. */
@Composable
internal fun DsTooltipHost(name: String, shortcut: String?, anchor: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(spacingBetweenTooltipAndAnchor = 4.dp),
        tooltip = { DsTooltip(name, shortcut) },
        state = rememberTooltipState(),
        content = anchor,
    )
}

/** The tooltip bubble: the name, and the shortcut when this platform has keyboards. */
@Composable
fun DsTooltip(name: String, shortcut: String? = null, modifier: Modifier = Modifier) {
    val c = Ds.colors
    val showKeys = LocalShowShortcuts.current && shortcut != null
    Row(
        modifier
            .dsShadow(DsElevation.Floating, DsShape.small)
            .background(c.inverseSurface, DsShape.small)
            .padding(horizontal = DsSpace.sm + 2.dp, vertical = DsSpace.xs + 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = DsType.caption, color = c.onInverseSurface)
        if (showKeys) {
            Box(Modifier.padding(start = DsSpace.sm).background(c.onInverseSurface.copy(alpha = 0.18f), DsShape.small).padding(horizontal = 6.dp, vertical = 1.dp)) {
                Text(shortcut!!, style = DsType.caption, color = c.onInverseSurface)
            }
        }
    }
}

/**
 * The design system's shadow: a few soft layers, the same on every platform and at any window
 * size (the platform shadow depends on the window's light position). Level [DsElevation.Canvas]
 * draws nothing.
 */
fun Modifier.dsShadow(level: DsElevation, shape: Shape): Modifier = if (level.dp.value <= 0f) this else drawBehind {
    val e = level.dp.toPx()
    val outline = shape.createOutline(size, layoutDirection, this)
    val rr = when (outline) {
        is androidx.compose.ui.graphics.Outline.Rounded -> outline.roundRect
        is androidx.compose.ui.graphics.Outline.Rectangle -> androidx.compose.ui.geometry.RoundRect(outline.rect)
        else -> return@drawBehind
    }
    softShadow(rr, e)
}

/**
 * The layers of [dsShadow] around [rr] at elevation [e] px; the Desk's pages are drawn with it too.
 *
 * Every layer is a fill of the shape grown by a little. A shape with one corner radius all round (the
 * pages, cards and buttons) is drawn as a rounded rectangle, which the GPU fills directly. It used to be
 * a new [androidx.compose.ui.graphics.Path] per layer per frame (five per page in view), a heavier call on
 * Android's renderer than a rounded rectangle and the same on every frame, ink or no ink. Same geometry,
 * so the same pixels (`SoftShadowTest`).
 */
fun DrawScope.softShadow(rr: androidx.compose.ui.geometry.RoundRect, e: Float) {
    val layers = 5
    val uniform = rr.topLeftCornerRadius == rr.topRightCornerRadius && rr.topLeftCornerRadius == rr.bottomRightCornerRadius &&
        rr.topLeftCornerRadius == rr.bottomLeftCornerRadius
    for (k in layers downTo 1) {
        val g = e * k / layers * 0.9f
        val color = Color.Black.copy(alpha = 0.012f + 0.004f * (layers - k) * (e / 8f))
        val top = rr.top - g + e * 0.45f
        val bottom = rr.bottom + g + e * 0.45f
        if (uniform) {
            val r = rr.topLeftCornerRadius
            drawRoundRect(
                color, androidx.compose.ui.geometry.Offset(rr.left - g, top),
                androidx.compose.ui.geometry.Size(rr.width + 2f * g, bottom - top), CornerRadius(r.x + g, r.y + g),
            )
        } else {
            val grow = { r: CornerRadius -> CornerRadius(r.x + g, r.y + g) }
            val r = androidx.compose.ui.geometry.RoundRect(
                rr.left - g, top, rr.right + g, bottom,
                grow(rr.topLeftCornerRadius), grow(rr.topRightCornerRadius), grow(rr.bottomRightCornerRadius), grow(rr.bottomLeftCornerRadius),
            )
            drawPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(r) }, color)
        }
    }
}
