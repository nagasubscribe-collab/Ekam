package com.ekam.mvi.studio

/** Small projections over the stable JSON envelope fields; payloads remain opaque in this MVP. */
internal object StudioEventProjection {
  private val storeIdPattern = Regex("\"storeId\"\\s*:\\s*\"([^\"]+)\"")
  private val frameTypePattern = Regex("\"frameType\"\\s*:\\s*\"([^\"]+)\"")
  private val kindPattern = Regex("\"kind\"\\s*:\\s*\"([^\"]+)\"")

  fun storeId(event: String): String? = storeIdPattern.find(event)?.groupValues?.get(1)

  fun frameType(frame: String): String? = frameTypePattern.find(frame)?.groupValues?.get(1)

  fun kind(event: String): String? = kindPattern.find(event)?.groupValues?.get(1)

  fun stores(events: List<String>): List<String> =
    events.mapNotNull(::storeId).distinct().sorted()

  fun visibleEvents(
    events: List<String>,
    selectedStore: String?,
    panel: StudioPanel,
    query: String = "",
    kindFilter: String = "",
  ): List<String> {
    val normalizedQuery = query.trim()
    val normalizedKind = kindFilter.trim()
    return events.filter { event ->
      (selectedStore == null || storeId(event) == selectedStore) &&
        when (panel) {
          StudioPanel.Timeline -> true
          StudioPanel.Commands -> kind(event)?.startsWith("COMMAND_") == true
          StudioPanel.State -> frameType(event) == "snapshot"
        } &&
        (normalizedQuery.isEmpty() || event.contains(normalizedQuery, ignoreCase = true)) &&
        (normalizedKind.isEmpty() || kind(event)?.contains(normalizedKind, ignoreCase = true) == true)
    }
  }
}
