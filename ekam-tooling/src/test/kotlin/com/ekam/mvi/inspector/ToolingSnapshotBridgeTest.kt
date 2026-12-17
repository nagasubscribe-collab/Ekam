package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.TraceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class ToolingSnapshotBridgeTest {
  private data class State(val query: String, val token: String, val count: Int) : EkamState

  @Test
  fun `observer enforces allowlist redaction and value bounds`() {
    val received = mutableListOf<ToolingStateSnapshot>()
    val observer = ToolingSnapshotObserver(
      sessionId = "session-1",
      schemaVersion = 2,
      includedFields = setOf("query", "token"),
      redactedFields = setOf("token"),
      provider = ToolingSnapshotProvider { state ->
        state as State
        mapOf("query" to state.query, "token" to state.token, "count" to state.count.toString())
      },
      sink = ToolingSnapshotSink { received.add(it) },
      maxValueCharacters = 12,
    )
    observer.onTransition(entry(State("search", "secret", 99)))
    assertEquals(mapOf("query" to "search", "token" to "[REDACTED]"), received.single().fields)
    assertEquals("session-1:snapshot:1", received.single().snapshotId)
    assertEquals(2, received.single().schemaVersion)
  }

  @Test
  fun `provider and sink failures do not escape observer callback`() {
    val providerFailure = ToolingSnapshotObserver(
      sessionId = "s", schemaVersion = 1, includedFields = setOf("value"),
      provider = ToolingSnapshotProvider { error("provider") },
      sink = ToolingSnapshotSink { error("sink") },
    )
    providerFailure.onTransition(entry(State("q", "t", 0)))

    val sinkFailure = ToolingSnapshotObserver(
      sessionId = "s2", schemaVersion = 1, includedFields = setOf("value"),
      provider = ToolingSnapshotProvider { mapOf("value" to "safe") },
      sink = ToolingSnapshotSink { error("sink") },
    )
    sinkFailure.onTransition(entry(State("q", "t", 0)))
  }

  @Test
  fun `snapshot encoder emits escaped typed ndjson frame`() {
    val json = ToolingSnapshotJsonEncoder.encode(
      ToolingStateSnapshot(1, "s", "s:snapshot:1", "SearchStore", 1, 10L, 2L,
        mapOf("query" to "say \"hi\"\\nnext")),
    )
    assertTrue(json.contains("\"frameType\":\"snapshot\""))
    assertTrue(json.contains("\"schemaVersion\":1"))
    assertTrue(json.contains("say \\\"hi\\\"\\\\nnext"))
  }

  private fun entry(state: State) = TraceEntry(
    index = 1, storeName = "SearchStore", timestampMs = 10L, intentSummary = "QueryChanged",
    stateSnapshot = state, stateSummary = state.toString(), diffs = emptyList(),
    commands = emptyList(), effects = emptyList(), reducerDurationMicros = 1L,
  )
}
