package app.anotelly.core.ui

/** The window edge the Desk layout's tool shelf is docked to. */
enum class ShelfEdge(val id: String, val label: String) {
    Top("top", "Top"), Bottom("bottom", "Bottom"), Left("left", "Left"), Right("right", "Right");

    val horizontal: Boolean get() = this == Top || this == Bottom

    /** Left and Right swapped, for a left-handed user. */
    fun mirrored(): ShelfEdge = when (this) {
        Left -> Right
        Right -> Left
        else -> this
    }

    companion object {
        /** A window at least this wide on its smaller side is a tablet. */
        const val TABLET_MIN_DP = 600f

        fun fromId(id: String?) = entries.firstOrNull { it.id == id }

        /** Left on Windows, Top on tablets, Bottom on phones; Left and Right mirror for a left-handed user. */
        fun defaultFor(mouse: Boolean, smallestSideDp: Float, leftHanded: Boolean): ShelfEdge {
            val e = if (mouse) Left else if (smallestSideDp >= TABLET_MIN_DP) Top else Bottom
            return if (leftHanded) e.mirrored() else e
        }
    }
}
