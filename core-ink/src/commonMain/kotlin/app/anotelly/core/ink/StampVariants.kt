package app.anotelly.core.ink

import app.anotelly.core.ink.stamp.StampParam
import app.anotelly.core.ink.stamp.StampPreset
import app.anotelly.core.ink.stamp.StampPresets

/**
 * One of a stamp brush's presets as the user keeps it: the built-in one ([BUILT_IN], which the
 * user may also edit and reset) or a duplicate with its own [name]. [params] are the changes to
 * built-in preset [version] of the brush, by [StampParam.key].
 */
data class StampVariant(val uid: String, val name: String, val version: Int, val params: Map<Int, Float> = emptyMap()) {
    val isBuiltIn: Boolean get() = uid == BUILT_IN

    /** The preset this variant draws, for brush [brushId], with [size] as the dab size. */
    fun preset(brushId: String, size: Float): StampPreset =
        StampPresets.version(brushId, version).withParams(params).copy(size = size)

    /** True when this variant has changes from its built-in preset. */
    val isEdited: Boolean get() = params.isNotEmpty()

    companion object {
        const val BUILT_IN = "builtin"
        const val MAX_NAME = 40
        const val MAX_VARIANTS = 24

        /** The factory variant of [brushId]. */
        fun builtIn(brushId: String): StampVariant = StampPresets.latest(brushId).let { StampVariant(BUILT_IN, it.label, it.version) }

        /** `uid~nameHex~version~key=value,…` joined by `;` (names as UTF-8 hex, so any text is safe). */
        fun encode(list: List<StampVariant>): String = list.joinToString(";") { v ->
            val name = v.name.encodeToByteArray().joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
            "${v.uid}~$name~${v.version}~" + v.params.entries.joinToString(",") { "${it.key}=${it.value}" }
        }

        /** Reads [encode]'s output; malformed entries are skipped. */
        fun decode(text: String?): List<StampVariant> = text.orEmpty().split(';').mapNotNull { e ->
            val p = e.split('~')
            if (p.size != 4 || p[0].isBlank() || !p[0].all { it.isLetterOrDigit() || it == '-' }) return@mapNotNull null
            val name = runCatching {
                p[1].chunked(2).map { it.toInt(16).toByte() }.toByteArray().decodeToString(throwOnInvalidSequence = true)
            }.getOrNull() ?: return@mapNotNull null
            val version = p[2].toIntOrNull()?.coerceAtLeast(1) ?: return@mapNotNull null
            val params = p[3].split(',').filter { it.isNotBlank() }.mapNotNull { kv ->
                val (k, v) = kv.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
                val key = k.toIntOrNull() ?: return@mapNotNull null
                val value = v.toFloatOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
                key to value
            }.toMap()
            StampVariant(p[0], name.take(MAX_NAME), version, params)
        }
    }
}

/** The settings of a stamp brush's presets inside its [PenConfig]. */
object StampConfig {
    /** The active variant of [c] (the built-in one if the active one is gone). */
    fun active(c: PenConfig): StampVariant =
        c.stampVariants.firstOrNull { it.uid == c.stampActive } ?: c.stampVariants.firstOrNull { it.isBuiltIn } ?: StampVariant.builtIn(c.brushId)

    /** The preset new strokes are drawn with. */
    fun preset(c: PenConfig): StampPreset = active(c).preset(c.brushId, c.width)

    /** [c] with parameter [p] of the active variant set to [value]. */
    fun withParam(c: PenConfig, p: StampParam, value: Float): PenConfig {
        val v = active(c)
        val base = StampPresets.version(c.brushId, v.version)
        val next = base.withParams(v.params).with(p, value)
        return replace(c, v.copy(params = next.copy(size = base.size).diff(base)))
    }

    /** A copy of the active variant under a new [uid] and [name], made active. */
    fun duplicate(c: PenConfig, uid: String, name: String = active(c).name + " copy"): PenConfig {
        if (c.stampVariants.size >= StampVariant.MAX_VARIANTS) return c
        val copy = active(c).copy(uid = uid, name = name.trim().take(StampVariant.MAX_NAME).ifEmpty { "Brush" })
        return c.copy(stampVariants = c.stampVariants + copy, stampActive = uid)
    }

    fun rename(c: PenConfig, uid: String, name: String): PenConfig {
        val v = c.stampVariants.firstOrNull { it.uid == uid } ?: return c
        val n = name.trim().take(StampVariant.MAX_NAME)
        if (n.isEmpty()) return c
        return replace(c, v.copy(name = n))
    }

    /**
     * The active variant back to the built-in preset: the newest version, no changes. The
     * built-in variant also gets its name and the preset's size back.
     */
    fun reset(c: PenConfig): PenConfig {
        val v = active(c)
        val latest = StampPresets.latest(c.brushId)
        val r = replace(c, v.copy(version = latest.version, params = emptyMap(), name = if (v.isBuiltIn) latest.label else v.name))
        return if (v.isBuiltIn) r.copy(width = latest.size) else r
    }

    /** Removes duplicate [uid] (the built-in variant stays). */
    fun delete(c: PenConfig, uid: String): PenConfig {
        if (uid == StampVariant.BUILT_IN) return c
        return c.copy(stampVariants = c.stampVariants.filter { it.uid != uid }, stampActive = if (c.stampActive == uid) StampVariant.BUILT_IN else c.stampActive)
    }

    fun select(c: PenConfig, uid: String): PenConfig = if (c.stampVariants.any { it.uid == uid }) c.copy(stampActive = uid) else c

    private fun replace(c: PenConfig, v: StampVariant) = c.copy(stampVariants = c.stampVariants.map { if (it.uid == v.uid) v else it })
}
