package com.ekam.mvi.studio

/** Classification for one allowlisted field between two retained snapshots. */
internal data class StudioSnapshotFieldChange(
  val name: String,
  val previousValue: String?,
  val currentValue: String?,
) {
  val kind: Kind get() = when { previousValue == null -> Kind.ADDED; currentValue == null -> Kind.REMOVED; else -> Kind.CHANGED }
  enum class Kind { ADDED, REMOVED, CHANGED }
}

/** Read-only comparison. Incompatible sessions, stores, or schema versions are not compared. */
internal object StudioSnapshotDiff {
  fun compare(previous: StudioStateSnapshot, current: StudioStateSnapshot): List<StudioSnapshotFieldChange>? {
    if (previous.sessionId != current.sessionId || previous.storeId != current.storeId || previous.schemaVersion != current.schemaVersion) return null
    return (previous.fields.keys + current.fields.keys).distinct().sorted().mapNotNull { name ->
      val before = previous.fields[name]
      val after = current.fields[name]
      if (before == after) null else StudioSnapshotFieldChange(name, before, after)
    }
  }
}