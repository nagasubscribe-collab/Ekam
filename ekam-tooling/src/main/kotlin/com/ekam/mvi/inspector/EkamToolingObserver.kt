package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.StrictModeWarning
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.TaskOutcome
import com.ekam.mvi.core.TaskTraceEvent
import com.ekam.mvi.core.TraceEntry
import java.util.concurrent.ConcurrentHashMap

/**
 * Receives a normalized event for a Studio/Flow/AI tooling consumer.
 */
@EkamExperimentalApi
fun interface ToolingEventSink {
  fun publish(event: ToolingEventEnvelope)
}

/**
 * Adapts [StoreObserver] callbacks to the shared versioned tooling protocol.
 */
@EkamExperimentalApi
class EkamToolingObserver(
  session: ToolingSession,
  private val clock: EkamClock = SystemEkamClock,
  private val sink: ToolingEventSink,
) : StoreObserver {
  override val requiresTransitionTrace: Boolean = true

  private val sequencer = ToolingEventSequencer(session)
  private val lastActionEventByStore = ConcurrentHashMap<String, String>()
  private val lastTransitionEventByStore = ConcurrentHashMap<String, String>()

  override fun onStoreClosed(storeName: String, storeId: String) {
    lastActionEventByStore.remove(storeId)
    lastTransitionEventByStore.remove(storeId)
  }

  override fun onActionReceived(storeName: String, action: Any) {
    onActionReceived(storeName, storeName, action)
  }

  override fun onActionReceived(storeName: String, storeId: String, action: Any) {
    val event = publish(
      storeId = storeId,
      kind = ToolingEventKind.INTENT_RECEIVED,
      payload = ToolingEventPayload.IntentReceived(
        intentType = action::class.simpleName ?: "Action",
        summary = action.toString(),
      ),
    )
    lastActionEventByStore[storeId] = event.eventId
  }

  override fun onTransition(entry: TraceEntry) {
    val event = publish(
      storeId = entry.storeId,
      kind = ToolingEventKind.TRANSITION_COMMITTED,
      payload = ToolingEventPayload.TransitionCommitted(
        transitionIndex = entry.index.takeIf { it > 0 }?.toLong(),
        intentSummary = entry.actionSummary,
        changedFields = entry.diffs.map { it.field },
        reducerDurationMicros = entry.handlerDurationMicros,
      ),
      correlationId = lastActionEventByStore[entry.storeId],
    )
    lastTransitionEventByStore[entry.storeId] = event.eventId
  }

  override fun onTaskEvent(event: TaskTraceEvent) {
    val kind = when (event.outcome) {
      TaskOutcome.Scheduled -> ToolingEventKind.COMMAND_SCHEDULED
      TaskOutcome.Started -> ToolingEventKind.COMMAND_STARTED
      TaskOutcome.Executed -> ToolingEventKind.COMMAND_COMPLETED
      TaskOutcome.Cancelled,
      TaskOutcome.CancelledByLatest -> ToolingEventKind.COMMAND_CANCELLED
      TaskOutcome.DroppedWhileBusy -> ToolingEventKind.COMMAND_DROPPED
      TaskOutcome.Retried -> ToolingEventKind.COMMAND_RETRIED
      TaskOutcome.Failed -> ToolingEventKind.COMMAND_FAILED
    }
    publish(
      storeId = event.storeId,
      kind = kind,
      payload = ToolingEventPayload.CommandLifecycle(
        commandId = event.taskId.ifBlank {
          "task-${sequencer.currentSequence() + 1L}"
        },
        commandType = event.taskName,
        policy = event.mode.name,
        concurrencyKey = event.key,
        outcome = event.outcome.name,
        attempt = event.attempt,
        durationMillis = event.durationMillis,
        detail = event.detail.takeIf { it.isNotBlank() },
      ),
      correlationId = lastTransitionEventByStore[event.storeId],
      occurredAtEpochMs = event.timestampMs,
    )
  }

  override fun onEventDropped(storeName: String, event: Any) {
    publish(
      storeId = storeName,
      kind = ToolingEventKind.EFFECT_DROPPED,
      payload = ToolingEventPayload.Diagnostic(
        code = "EVENT_DROPPED",
        message = event.toString(),
      ),
    )
  }

  override fun onObserveError(storeName: String, sourceName: String, throwable: Throwable) {
    publish(
      storeId = storeName,
      kind = ToolingEventKind.EVENT_SOURCE_FAILED,
      payload = ToolingEventPayload.Diagnostic(
        code = "OBSERVE_FAILED",
        message = "$sourceName: ${throwable.message ?: throwable::class.simpleName.orEmpty()}",
      ),
    )
  }

  override fun onStrictModeWarning(warning: StrictModeWarning) {
    publish(
      storeId = warning.storeId ?: warning.storeName,
      kind = ToolingEventKind.STRICT_MODE_WARNING,
      payload = ToolingEventPayload.Diagnostic(
        code = "STRICT_MODE_WARNING",
        message = warning.message,
      ),
      occurredAtEpochMs = warning.timestampMs,
    )
  }

  private fun publish(
    storeId: String,
    kind: ToolingEventKind,
    payload: ToolingEventPayload,
    correlationId: String? = null,
    occurredAtEpochMs: Long = clock.nowEpochMillis(),
  ): ToolingEventEnvelope {
    val event = sequencer.next(
      storeId = storeId,
      kind = kind,
      occurredAtEpochMs = occurredAtEpochMs,
      payload = payload,
      correlationId = correlationId,
    )
    runCatching { sink.publish(event) }
    return event
  }
}
