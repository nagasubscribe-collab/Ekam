package com.ekam.mvi.studio

import com.squareup.moshi.Moshi
import java.io.IOException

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