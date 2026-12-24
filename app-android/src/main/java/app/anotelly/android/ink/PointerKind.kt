package app.anotelly.android.ink

import android.view.MotionEvent

/** The shared enum lives in core-ink; this alias keeps the phase 1 input code unchanged. */
typealias PointerKind = app.anotelly.core.ink.PointerKind

fun MotionEvent.pointerKindAt(index: Int): PointerKind = when (getToolType(index)) {
    MotionEvent.TOOL_TYPE_STYLUS -> PointerKind.Stylus
    MotionEvent.TOOL_TYPE_ERASER -> PointerKind.StylusEraser
    MotionEvent.TOOL_TYPE_MOUSE -> PointerKind.Mouse
    // TOOL_TYPE_FINGER and TOOL_TYPE_UNKNOWN are treated as a finger.
    else -> PointerKind.Finger
}

val PointerKind.isPen: Boolean
    get() = this == PointerKind.Stylus || this == PointerKind.StylusEraser
