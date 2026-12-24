package app.anotelly.core.storage

/** Where a notebook of a backup already is on this device. */
enum class RestoreState { New, InLibrary, InTrash }

/** What to do with a notebook that is already here. [Skip] is the default and changes nothing. */
enum class RestoreChoice {
    Skip,
    /** Trash only: moves this device's copy back to the library. The backup version is not read. */
    MoveFromTrash,
    /** Overwrites this device's copy with the backup version. It stays in the library or in Trash. */
    Replace,
}

/**
 * One notebook of a checked backup, matched by [id]. [title] is the backup's, [localTitle] this device's.
 * The edit dates are epoch ms, both read from the notebook itself so that unchanged copies compare equal.
 */
data class RestoreItem(
    val id: String,
    val title: String,
    val state: RestoreState,
    val trashedInBackup: Boolean = false,
    val localTitle: String? = null,
    val backupEditedAt: Long = 0,
    val localEditedAt: Long? = null,
)

/** [restored] notebooks were read from the backup, [moved] came back from Trash. */
data class RestoreOutcome(val restored: Int, val moved: Int)
