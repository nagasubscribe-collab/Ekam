package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.TraceEntry
import java.util.concurrent.atomic.AtomicLong

/** A point-in-time set of host-approved scalar state values; never contains an EkamState object. */
@EkamExperimentalApi
data class ToolingStateSnapshot(
  val protocolVersion: Int,
  val sessionId: String,
  val snapshotId: String,
  val storeId: String,
  val schemaVersion: Int,
  val capturedAtEpochMs: Long,
  val transitionIndex: Long?,
  val fields: Map<String, String>,
) {
  init {
    require(protocolVersion > 0 && schemaVersion > 0)
    require(sessionId.isNotBlank() && snapshotId.isNotBlank() && storeId.isNotBlank())
    require(fields.keys.none(String::isBlank))
  }
}

@EkamExperimentalApi
fun interface ToolingSnapshotProvider {
  /** Host-controlled conversion. Do not return arbitrary object graphs or sensitive values. */
  fun capture(state: EkamState): Map<String, String>
}

@EkamExperimentalApi
fun interface ToolingSnapshotSink {
  fun publish(snapshot: ToolingStateSnapshot)
}

/**
 * Opt-in observer. Only [includedFields] cross the process boundary; [redactedFields] are masked.
 * Values are redacted and bounded before being sent. Provider/sink failures never affect reducers.
 */
@OptIn(EkamExperimentalApi::class)
class ToolingSnapshotObserver(
  private val sessionId: String,
  private val schemaVersion: Int,
  includedFields: Set<String>,
  private val provider: ToolingSnapshotProvider,
  private val sink: ToolingSnapshotSink,
  redactedFields: Set<String> = emptySet(),
  private val maxFieldCount: Int = 64,
  private val maxValueCharacters: Int = 512,
  private val maxFieldNameCharacters: Int = 128,
  private val redactor: ToolingTextRedactor = ToolingTextRedactor { it },
) : StoreObserver {
  override val requiresTransitionTrace: Boolean = true

  private val allowlist = includedFields.toSet()
  private val masked = redactedFields.toSet()
  private val sequence = AtomicLong()

  init {
    require(sessionId.isNotBlank())
    require(schemaVersion > 0)
    require(allowlist.isNotEmpty() && allowlist.none(String::isBlank))
    require(maxFieldCount > 0 && maxValueCharacters > 0 && maxFieldNameCharacters > 0)
  }

  override fun onTransition(entry: TraceEntry) {
    val values = try {
      provider.capture(entry.stateSnapshot).toMap()
    } catch (_: Exception) {
      return
    }
    val safe = linkedMapOf<String, String>()
    values.keys.asSequence()
      .filter { it in allowlist && it.length <= maxFieldNameCharacters }
      .sorted()
      .take(maxFieldCount)
      .forEach { key ->
      safe[key] = if (key in masked) "[REDACTED]".take(maxValueCharacters) else
        try {
          redactor.redact(values[key].orEmpty()).take(maxValueCharacters)
        } catch (_: Exception) {
          "[REDACTED]".take(maxValueCharacters)
        }
    }
    val id = sequence.incrementAndGet()
    val snapshot = ToolingStateSnapshot(
      protocolVersion = 1,
      sessionId = sessionId,
      snapshotId = "$sessionId:snapshot:$id",
      storeId = entry.storeId,
      schemaVersion = schemaVersion,
      capturedAtEpochMs = entry.timestampMs,
      transitionIndex = entry.index.takeIf { it >= 0 }?.toLong(),
      fields = safe.toMap(),
    )
    try {
      sink.publish(snapshot)
    } catch (_: Exception) {
      // Snapshot tooling must never change reducer behavior.
    }
  }
}

/** NDJSON encoder for typed snapshot frames. */
@OptIn(EkamExperimentalApi::class)
object ToolingSnapshotJsonEncoder {
  fun encode(snapshot: ToolingStateSnapshot): String = buildString {
    append('{')
    field("frameType", "snapshot"); append(',')
    number("protocolVersion", snapshot.protocolVersion); append(',')
    field("sessionId", snapshot.sessionId); append(',')
    field("snapshotId", snapshot.snapshotId); append(',')
    field("storeId", snapshot.storeId); append(',')
    number("schemaVersion", snapshot.schemaVersion); append(',')
    number("capturedAtEpochMs", snapshot.capturedAtEpochMs); append(',')
    append("\"transitionIndex\":"); snapshot.transitionIndex?.let { append(it) } ?: append("null")
    append(",\"fields\":{")
    snapshot.fields.toSortedMap().entries.forEachIndexed { index, entry ->
      if (index > 0) append(',')
      string(entry.key); append(':'); string(entry.value)
    }
    append("}}")
  }

  private fun StringBuilder.field(name: String, value: String) { string(name); append(':'); string(value) }
  private fun StringBuilder.number(name: String, value: Number) { string(name); append(':'); append(value) }
  private fun StringBuilder.string(value: String) {
    append('"')
    value.forEach { c ->
      when (c) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        '\b' -> append("\\b")
        '\u000C' -> append("\\f")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> if (c.code < 0x20) {
          append("\\u"); append(c.code.toString(16).padStart(4, '0'))
        } else append(c)
      }
    }
    append('"')
  }
}
