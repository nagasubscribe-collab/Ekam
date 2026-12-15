package com.ekam.mvi.studio

import com.squareup.moshi.Moshi
import java.io.IOException

internal data class StudioTransitionSummary(val index: Long?, val changedFields: List<String>, val reducerDurationMicros: Long?)

internal data class StudioCommandSummary(val commandType: String?, val policy: String?, val outcome: String?, val attempt: Int?, val durationMillis: Long?)

/** Read-only presentation helpers for structured tooling event frames. */
internal object StudioEventDetails {
  private val adapter = Moshi.Builder().build().adapter(Any::class.java).indent("  ")
  private val storeIdPattern = Regex("\"storeId\"\\s*:\\s*\"([^\"]+)\"")
  private val kindPattern = Regex("\"kind\"\\s*:\\s*\"([^\"]+)\"")
  private val eventIdPattern = Regex("\"eventId\"\\s*:\\s*\"([^\"]+)\"")
  private val correlationIdPattern = Regex("\"correlationId\"\\s*:\\s*\"([^\"]+)\"")
  fun storeId(frame: String): String? = storeIdPattern.find(frame)?.groupValues?.get(1)
  fun kind(frame: String): String? = kindPattern.find(frame)?.groupValues?.get(1)
  fun eventId(frame: String): String? = eventIdPattern.find(frame)?.groupValues?.get(1)
  fun correlationId(frame: String): String? = correlationIdPattern.find(frame)?.groupValues?.get(1)

  fun transitionSummary(frame: String): StudioTransitionSummary? {
    if (kind(frame) != "TRANSITION_COMMITTED") return null
    val payload = payload(frame) ?: return null
    return StudioTransitionSummary(
      index = (payload["transitionIndex"] as? Number)?.toLong(),
      changedFields = (payload["changedFields"] as? List<*>)?.filterIsInstance<String>()?.take(16).orEmpty(),
      reducerDurationMicros = (payload["reducerDurationMicros"] as? Number)?.toLong(),
    )
  }

  fun commandSummary(frame: String): StudioCommandSummary? {
    if (kind(frame)?.startsWith("COMMAND_") != true) return null
    val payload = payload(frame) ?: return null
    return StudioCommandSummary(
      commandType = payload["commandType"] as? String,
      policy = payload["policy"] as? String,
      outcome = payload["outcome"] as? String,
      attempt = (payload["attempt"] as? Number)?.toInt(),
      durationMillis = (payload["durationMillis"] as? Number)?.toLong(),
    )
  }

  private fun payload(frame: String): Map<*, *>? = runCatching {
    (adapter.fromJson(frame) as? Map<*, *>)?.get("payload") as? Map<*, *>
  }.getOrNull()
  /** Returns bounded direct neighbors linked by the protocol correlation identifier. */
  fun relatedEvents(events: List<String>, selected: String): List<String> {
    val selectedId = eventId(selected)
    val selectedCorrelation = correlationId(selected)
    return events.asSequence().filter { it != selected }
      .filter { candidate ->
        (selectedId != null && correlationId(candidate) == selectedId) ||
          (selectedCorrelation != null && eventId(candidate) == selectedCorrelation) ||
          (selectedCorrelation != null && correlationId(candidate) == selectedCorrelation)
      }.take(20).toList()
  }

  /** Formats valid JSON; malformed frames are returned unchanged for diagnosis. */
  fun prettyJson(frame: String): String = try {
    adapter.toJson(adapter.fromJson(frame))
  } catch (_: IOException) {
    frame
  } catch (_: RuntimeException) {
    frame
  }
}