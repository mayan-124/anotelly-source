package app.anotelly.core.ui

/** Read-only snapshots. A last event or a renderer alone cannot certify complete coverage. */
internal object PenBusy {
    fun windows(inContact: Boolean?, penRecentlyActive: Boolean?, complete: Boolean = false) =
        !complete || inContact != false || penRecentlyActive != false

    fun android(isDrawing: Boolean?, sinceEventMs: Long?, complete: Boolean = false) =
        !complete || isDrawing != false || sinceEventMs == null || sinceEventMs < 700L
}
