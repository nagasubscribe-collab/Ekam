package com.ekam.mvi.studio

import com.squareup.moshi.Moshi

/** Immutable scalar-only snapshot; never retains a live Ekam state object. */
internal data class StudioStateSnapshot(
  val sessionId: String,
  val snapshotId: String,
  val storeId: String,
  val schemaVersion: Int,
  val capturedAtEpochMs: Long,
  val transitionIndex: Long?,
  val fields: Map<String, String>,
) {
  val estimatedCharacters: Int
    get() = sessionId.length + snapshotId.length + storeId.length +
      fields.entries.sumOf { it.key.length + it.value.length }
}

/** Bounded, in-memory, read-only snapshot history. There is intentionally no restore/apply API. */
internal class StudioSnapshotHistory(
  private val maxSnapshots: Int = DEFAULT_MAX_SNAPSHOTS,
  private val maxRetainedCharacters: Int = DEFAULT_MAX_RETAINED_CHARACTERS,
  private val maxFrameCharacters: Int = DEFAULT_MAX_FRAME_CHARACTERS,
) {
  private val adapter = Moshi.Builder().build().adapter(Map::class.java)
  private val history = ArrayDeque<StudioStateSnapshot>()
  private val knownIds = HashSet<String>()
  private var retainedCharacters = 0

  init { require(maxSnapshots > 0 && maxRetainedCharacters > 0 && maxFrameCharacters > 0) }

  @Synchronized
  fun add(frame: String): Boolean {
    if (frame.length > maxFrameCharacters) return false
    val root = runCatching { adapter.fromJson(frame) as? Map<*, *> }.getOrNull() ?: return false
    if (root["frameType"] != "snapshot") return false
    val session = root["sessionId"] as? String ?: return false
    val id = root["snapshotId"] as? String ?: return false
    val store = root["storeId"] as? String ?: return false
    val schema = (root["schemaVersion"] as? Number)?.toInt() ?: return false
    val captured = (root["capturedAtEpochMs"] as? Number)?.toLong() ?: return false
    val transition = (root["transitionIndex"] as? Number)?.toLong()
    val rawFields = root["fields"] as? Map<*, *> ?: return false
    if (session.isBlank() || id.isBlank() || store.isBlank() || schema <= 0 || rawFields.size > MAX_FIELDS) return false
    val fields = linkedMapOf<String, String>()
    rawFields.forEach { (key, value) ->
      val name = key as? String ?: return false
      val text = value as? String ?: return false
      if (name.isBlank() || name.length > MAX_FIELD_NAME_CHARACTERS || text.length > MAX_FIELD_VALUE_CHARACTERS) return false
      fields[name] = text
    }
    val snapshot = StudioStateSnapshot(session, id, store, schema, captured, transition, fields.toMap())
    if (snapshot.estimatedCharacters > maxRetainedCharacters || !knownIds.add(id)) return false
    history.addLast(snapshot)
    retainedCharacters += snapshot.estimatedCharacters
    while (history.size > maxSnapshots || retainedCharacters > maxRetainedCharacters) {
      val removed = history.removeFirst()
      retainedCharacters -= removed.estimatedCharacters
      knownIds.remove(removed.snapshotId)
    }
    return true
  }

  @Synchronized
  fun visible(storeId: String?): List<StudioStateSnapshot> =
    history.filter { storeId == null || it.storeId == storeId }

  @Synchronized
  fun clear() {
    history.clear()
    knownIds.clear()
    retainedCharacters = 0
  }

  companion object {
    const val DEFAULT_MAX_SNAPSHOTS = 200
    const val DEFAULT_MAX_RETAINED_CHARACTERS = 1_000_000
    const val DEFAULT_MAX_FRAME_CHARACTERS = 65_536
    private const val MAX_FIELDS = 64
    private const val MAX_FIELD_NAME_CHARACTERS = 128
    private const val MAX_FIELD_VALUE_CHARACTERS = 512
  }
}
