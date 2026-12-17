package com.ekam.mvi.inspector

import com.ekam.mvi.core.CommandOutcome
import com.ekam.mvi.core.CommandTraceEvent
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.TraceEntry
import com.ekam.mvi.core.StateDiffField

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

@OptIn(EkamExperimentalApi::class)
class EkamToolingProtocolTest {

  @Test
  fun `sequencer creates versioned envelopes with stable session scoped identifiers`() {
    val session = ToolingSession(
      sessionId = "session-1",
      frameworkVersion = "1.0.0",
      startedAtEpochMs = 100L,
    )
    val sequencer = ToolingEventSequencer(session)

    val first = sequencer.next(
      storeId = "SearchStore",
      kind = ToolingEventKind.INTENT_RECEIVED,
      occurredAtEpochMs = 101L,
      payload = ToolingEventPayload.IntentReceived("QueryChanged", "query changed"),
    )
    val second = sequencer.next(
      storeId = "SearchStore",
      kind = ToolingEventKind.TRANSITION_COMMITTED,
      occurredAtEpochMs = 102L,
      payload = ToolingEventPayload.TransitionCommitted(
        transitionIndex = 1L,
        intentSummary = "QueryChanged",
        changedFields = listOf("query", "loading"),
        reducerDurationMicros = 42L,
      ),
      correlationId = first.eventId,
    )

    assertEquals(1, first.protocolVersion)
    assertEquals("session-1", first.sessionId)
    assertEquals(1L, first.sequence)
    assertEquals("session-1:1", first.eventId)
    assertEquals(2L, second.sequence)
    assertEquals(first.eventId, second.correlationId)
    assertEquals(2L, sequencer.currentSequence())
  }

  @Test
  fun `sequencer allocates unique monotonic identifiers under concurrent producers`() {
    val sequencer = ToolingEventSequencer(
      ToolingSession("parallel-session", "1.0.0", 0L),
    )
    val workers = 8
    val eventsPerWorker = 100
    val ready = CountDownLatch(workers)
    val start = CountDownLatch(1)
    val executor = Executors.newFixedThreadPool(workers)

    try {
      val futures = (0 until workers).map {
        executor.submit<List<ToolingEventEnvelope>> {
          ready.countDown()
          start.await()
          (0 until eventsPerWorker).map {
            sequencer.next(
              storeId = "ConcurrentStore",
              kind = ToolingEventKind.COMMAND_STARTED,
              occurredAtEpochMs = 1L,
              payload = ToolingEventPayload.CommandLifecycle(
                commandId = "command-$it",
                commandType = "Fetch",
                policy = "Concurrent",
                concurrencyKey = "fetch",
                outcome = "Started",
              ),
            )
          }
        }
      }
      ready.await()
      start.countDown()
      val events = futures.flatMap { it.get() }
      val sequences = events.map { it.sequence }

      assertEquals(workers * eventsPerWorker, sequences.distinct().size)
      assertEquals((1L..(workers * eventsPerWorker).toLong()).toSet(), sequences.toSet())
      assertEquals(workers * eventsPerWorker.toLong(), sequencer.currentSequence())
      assertEquals(sequences.size, events.map { it.eventId }.distinct().size)
    } finally {
      executor.shutdownNow()
    }
  }

  @Test
  fun `protocol models reject invalid identifiers and durations`() {
    assertThrows(IllegalArgumentException::class.java) {
      ToolingSession("", "1.0.0", 0L)
    }
    assertThrows(IllegalArgumentException::class.java) {
      ToolingSession("session", "1.0.0", 0L, protocolVersion = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      ToolingEventSequencer(ToolingSession("session", "1.0.0", 0L), initialSequence = -1L)
    }
    assertThrows(IllegalArgumentException::class.java) {
      ToolingEventPayload.CommandLifecycle(
        commandId = "",
        commandType = "Fetch",
        policy = "Latest",
        concurrencyKey = "search",
        outcome = "Scheduled",
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      ToolingEventPayload.CommandLifecycle(
        commandId = "command-1",
        commandType = "Fetch",
        policy = "Latest",
        concurrencyKey = "search",
        outcome = "Retried",
        attempt = 0,
      )
    }
    assertTrue(ToolingEventKind.entries.contains(ToolingEventKind.COMMAND_CANCELLED))
  }
  @Test
  fun `store observer adapter correlates intents transitions and command lifecycle`() {
    val events = mutableListOf<ToolingEventEnvelope>()
    val observer = EkamToolingObserver(
      session = ToolingSession("adapter-session", "1.0.0", 10L),
      clock = EkamClock { 20L },
      sink = ToolingEventSink { events += it },
    )

    observer.onIntentReceived("SearchStore", "search-store-instance", object : EkamIntent {
      override fun toString(): String = "QueryChanged(android)"
    })
    observer.onTransition(
      TraceEntry(
        index = 0,
        storeName = "SearchStore",
        timestampMs = 21L,
        intentSummary = "QueryChanged(android)",
        stateSnapshot = object : EkamState {},
        stateSummary = "SearchState",
        diffs = listOf(StateDiffField("query", "", "android")),
        commands = listOf("Search[Latest]"),
        effects = emptyList(),
        reducerDurationMicros = 15L,
        storeId = "search-store-instance",
      ),
    )
    observer.onCommandEvent(
      CommandTraceEvent(
        storeName = "SearchStore",
        timestampMs = 22L,
        commandName = "Search",
        policy = ConcurrencyPolicy.Latest,
        key = "search",
        outcome = CommandOutcome.Started,
        commandId = "SearchStore-command-1",
        attempt = 1,
        storeId = "search-store-instance",
      ),
    )

    assertEquals(
      listOf(
        ToolingEventKind.INTENT_RECEIVED,
        ToolingEventKind.TRANSITION_COMMITTED,
        ToolingEventKind.COMMAND_STARTED,
      ),
      events.map { it.kind },
    )
    assertEquals(listOf(1L, 2L, 3L), events.map { it.sequence })
    assertEquals(events[0].eventId, events[1].correlationId)
    assertEquals(events[1].eventId, events[2].correlationId)
    val command = events[2].payload as ToolingEventPayload.CommandLifecycle
    assertEquals("SearchStore-command-1", command.commandId)
    assertEquals(1, command.attempt)
  }

  @Test
  fun `tooling sink failures are isolated from observer callbacks`() {
    val observer = EkamToolingObserver(
      session = ToolingSession("sink-failure-session", "1.0.0", 0L),
      sink = ToolingEventSink { error("transport disconnected") },
    )

    observer.onIntentReceived("SearchStore", object : EkamIntent {})
    assertTrue(true)
  }

}
