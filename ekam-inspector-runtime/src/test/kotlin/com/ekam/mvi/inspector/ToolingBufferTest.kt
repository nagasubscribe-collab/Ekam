package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.inspector.ToolingEventEnvelope
import com.ekam.mvi.inspector.ToolingEventSink
import com.ekam.mvi.inspector.ToolingEventKind
import com.ekam.mvi.inspector.ToolingEventPayload
import com.ekam.mvi.inspector.ToolingEventSequencer
import com.ekam.mvi.inspector.ToolingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class ToolingBufferTest {
  @Test
  fun `buffer retains most recent events and counts evictions`() {
    val buffer = BoundedToolingEventBuffer(maxEvents = 2)
    val sequencer = ToolingEventSequencer(ToolingSession("buffer-session", "1.0.0", 0L))

    repeat(3) { index ->
      buffer.publish(
        sequencer.next(
          storeId = "Store",
          kind = ToolingEventKind.INTENT_RECEIVED,
          occurredAtEpochMs = index.toLong(),
          payload = ToolingEventPayload.IntentReceived("Intent$index", "Intent$index"),
        ),
      )
    }

    assertEquals(listOf(2L, 3L), buffer.snapshot().map { it.sequence })
    assertEquals(1L, buffer.droppedEventCount.value)
    buffer.clear()
    assertTrue(buffer.snapshot().isEmpty())
    assertEquals(0L, buffer.droppedEventCount.value)
  }

  @Test
  fun `redacting sink transforms free form payload fields before delegation`() {
    val received = mutableListOf<ToolingEventEnvelope>()
    val delegate = ToolingEventSink { received += it }
    val sink = RedactingToolingEventSink(delegate) { value ->
      value.replace("secret-token", "[REDACTED]")
    }
    val sequencer = ToolingEventSequencer(ToolingSession("redaction-session", "1.0.0", 0L))
    val event = sequencer.next(
      storeId = "AuthStore",
      kind = ToolingEventKind.STRICT_MODE_WARNING,
      occurredAtEpochMs = 1L,
      payload = ToolingEventPayload.Diagnostic("AUTH_FAILURE", "token=secret-token"),
    )

    sink.publish(event)
    val payload = received.single().payload as ToolingEventPayload.Diagnostic
    assertEquals("token=[REDACTED]", payload.message)
    assertEquals(event.eventId, received.single().eventId)
  }

  @Test
  fun `buffer rejects non positive capacity`() {
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      BoundedToolingEventBuffer(maxEvents = 0)
    }
  }
  @Test
  fun `sample tooling runtime redacts common sensitive assignments`() {
    EkamToolingRuntime.clear()
    EkamToolingRuntime.observer.onIntentReceived(
      "AuthStore",
      "auth-store-instance",
      object : EkamIntent {
        override fun toString() = "Login(token=secret-token, password=hunter2)"
      },
    )

    val payload = EkamToolingRuntime.events.value.single().payload as ToolingEventPayload.IntentReceived
    assertTrue(payload.summary.contains("token=[REDACTED]"))
    assertTrue(payload.summary.contains("password=[REDACTED]"))
    assertTrue(!payload.summary.contains("secret-token"))
    assertTrue(!payload.summary.contains("hunter2"))
    EkamToolingRuntime.clear()
  }

}
