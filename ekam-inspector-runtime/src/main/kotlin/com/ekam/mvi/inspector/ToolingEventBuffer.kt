package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.ToolingEventEnvelope
import com.ekam.mvi.inspector.ToolingEventPayload
import com.ekam.mvi.inspector.ToolingEventSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe in-memory ring buffer for tooling events.
 *
 * Publishing is synchronous and bounded: no disk or network I/O occurs on the store callback.
 * Consumers observe immutable list snapshots through [events].
 */
@OptIn(EkamExperimentalApi::class)
class BoundedToolingEventBuffer(
  private val maxEvents: Int = 2_000,
) : ToolingEventSink {
  private val lock = Any()
  private val _events = MutableStateFlow<List<ToolingEventEnvelope>>(emptyList())
  private val _droppedEventCount = MutableStateFlow(0L)

  val events: StateFlow<List<ToolingEventEnvelope>> = _events.asStateFlow()
  val droppedEventCount: StateFlow<Long> = _droppedEventCount.asStateFlow()

  init {
    require(maxEvents > 0) { "maxEvents must be positive" }
  }

  override fun publish(event: ToolingEventEnvelope) {
    synchronized(lock) {
      val current = _events.value
      if (current.size < maxEvents) {
        _events.value = current + event
      } else {
        _events.value = current.drop(1) + event
        _droppedEventCount.value = _droppedEventCount.value + 1L
      }
    }
  }

  fun snapshot(): List<ToolingEventEnvelope> = synchronized(lock) { _events.value.toList() }

  fun clear() {
    synchronized(lock) {
      _events.value = emptyList()
      _droppedEventCount.value = 0L
    }
  }
}

/** Pluggable text redaction policy applied before tooling events enter a buffer or transport. */
fun interface ToolingTextRedactor {
  fun redact(value: String): String
}

/**
 * Decorates a sink with text redaction for free-form summaries and diagnostic details.
 *
 * The protocol deliberately excludes arbitrary state object graphs. Hosts should still provide a
 * redactor for user-controlled intent summaries, command errors, and diagnostic messages.
 */
@OptIn(EkamExperimentalApi::class)
class RedactingToolingEventSink(
  private val delegate: ToolingEventSink,
  private val redactor: ToolingTextRedactor,
) : ToolingEventSink {
  override fun publish(event: ToolingEventEnvelope) {
    val safePayload = when (val payload = event.payload) {
      is ToolingEventPayload.IntentReceived -> payload.copy(
        summary = redactor.redact(payload.summary),
      )
      is ToolingEventPayload.TransitionCommitted -> payload.copy(
        intentSummary = redactor.redact(payload.intentSummary),
      )
      is ToolingEventPayload.CommandLifecycle -> payload.copy(
        detail = payload.detail?.let(redactor::redact),
      )
      is ToolingEventPayload.Diagnostic -> payload.copy(
        message = redactor.redact(payload.message),
      )
    }
    delegate.publish(event.copy(payload = safePayload))
  }
}
