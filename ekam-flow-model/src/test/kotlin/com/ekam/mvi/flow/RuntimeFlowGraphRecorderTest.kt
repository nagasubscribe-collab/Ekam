package com.ekam.mvi.flow

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.EkamToolingProtocol
import com.ekam.mvi.inspector.ToolingEventKind
import com.ekam.mvi.inspector.ToolingEventPayload
import com.ekam.mvi.inspector.ToolingEventSequencer
import com.ekam.mvi.inspector.ToolingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class RuntimeFlowGraphRecorderTest {
  @Test
  fun `runtime events create intent transition and command relationships`() {
    val sequencer = ToolingEventSequencer(
      ToolingSession("runtime-session", "1.0.0", 0L, EkamToolingProtocol.CURRENT_VERSION),
    )
    val recorder = RuntimeFlowGraphRecorder("search-feature")
    val intent = sequencer.next(
      storeId = "SearchStore",
      kind = ToolingEventKind.INTENT_RECEIVED,
      occurredAtEpochMs = 1L,
      payload = ToolingEventPayload.IntentReceived("QueryChanged", "QueryChanged(android)"),
    )
    val transition = sequencer.next(
      storeId = "SearchStore",
      kind = ToolingEventKind.TRANSITION_COMMITTED,
      occurredAtEpochMs = 2L,
      correlationId = intent.eventId,
      payload = ToolingEventPayload.TransitionCommitted(
        transitionIndex = 1L,
        intentSummary = "QueryChanged(android)",
        changedFields = listOf("query", "loading"),
        reducerDurationMicros = 35L,
      ),
    )
    val scheduled = sequencer.next(
      storeId = "SearchStore",
      kind = ToolingEventKind.COMMAND_SCHEDULED,
      occurredAtEpochMs = 3L,
      correlationId = transition.eventId,
      payload = ToolingEventPayload.CommandLifecycle(
        commandId = "SearchStore-command-1",
        commandType = "Search",
        policy = "Latest",
        concurrencyKey = "search",
        outcome = "Scheduled",
      ),
    )
    val secondScheduled = sequencer.next(
      storeId = "SearchStore",
      kind = ToolingEventKind.COMMAND_SCHEDULED,
      occurredAtEpochMs = 3L,
      correlationId = transition.eventId,
      payload = ToolingEventPayload.CommandLifecycle(
        commandId = "SearchStore-command-2",
        commandType = "LoadSuggestions",
        policy = "Concurrent",
        concurrencyKey = "suggestions",
        outcome = "Scheduled",
      ),
    )
    val completed = sequencer.next(
      storeId = "SearchStore",
      kind = ToolingEventKind.COMMAND_COMPLETED,
      occurredAtEpochMs = 4L,
      payload = ToolingEventPayload.CommandLifecycle(
        commandId = "SearchStore-command-1",
        commandType = "Search",
        policy = "Latest",
        concurrencyKey = "search",
        outcome = "Executed",
        attempt = 1,
        durationMillis = 120L,
      ),
    )

    listOf(intent, transition, scheduled, secondScheduled, completed).forEach(recorder::record)
    val graph = recorder.snapshot()

    assertEquals(4, graph.nodes.size)
    assertEquals(3, graph.edges.size)
    assertTrue(graph.edges.all { it.evidence == FlowEdgeEvidence.RUNTIME_OBSERVED })
    assertEquals("Executed", graph.node("command:SearchStore-command-1")?.metadata?.get("outcome"))
    assertEquals("120", graph.node("command:SearchStore-command-1")?.metadata?.get("durationMillis"))
    assertEquals(2, graph.edges.count { it.relationship == "schedules command" })
  }

  @Test
  fun `unrelated diagnostics do not create graph nodes`() {
    val recorder = RuntimeFlowGraphRecorder("empty")
    val sequencer = ToolingEventSequencer(ToolingSession("diagnostic-session", "1.0.0", 0L))
    recorder.record(
      sequencer.next(
        storeId = "SearchStore",
        kind = ToolingEventKind.STRICT_MODE_WARNING,
        occurredAtEpochMs = 1L,
        payload = ToolingEventPayload.Diagnostic("SLOW_REDUCER", "Reducer exceeded budget"),
      ),
    )

    assertTrue(recorder.snapshot().nodes.isEmpty())
    assertTrue(recorder.snapshot().edges.isEmpty())
  }
  @Test
  fun `runtime recorder evicts oldest nodes when retention limit is reached`() {
    val sequencer = ToolingEventSequencer(ToolingSession("bounded-session", "1.0.0", 0L))
    val recorder = RuntimeFlowGraphRecorder("bounded", maxNodes = 2)
    repeat(3) { index ->
      recorder.record(
        sequencer.next(
          storeId = "Store",
          kind = ToolingEventKind.INTENT_RECEIVED,
          occurredAtEpochMs = index.toLong(),
          payload = ToolingEventPayload.IntentReceived("Intent$index", "Intent$index"),
        ),
      )
    }

    val graph = recorder.snapshot()
    assertEquals(2, graph.nodes.size)
    assertTrue(graph.nodes.none { it.label == "Intent0" })
    assertEquals(listOf("Intent1", "Intent2"), graph.nodes.map { it.label })
  }

}
