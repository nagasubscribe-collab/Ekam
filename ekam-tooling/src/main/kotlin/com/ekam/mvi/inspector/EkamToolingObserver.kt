package com.ekam.mvi.inspector

import com.ekam.mvi.core.CommandOutcome
import com.ekam.mvi.core.CommandTraceEvent
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.StrictModeWarning
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.TraceEntry

import java.util.concurrent.ConcurrentHashMap

/**
 * Receives a normalized event for a Studio/Flow/AI tooling consumer.
 *
 * Implementations should enqueue quickly and perform serialization, disk I/O, and transport work
 * away from the store's serialized intent-processing thread.
 */
@EkamExperimentalApi
fun interface ToolingEventSink {
  fun publish(event: ToolingEventEnvelope)
}

/**
 * Adapts the existing [StoreObserver] callbacks to the shared versioned tooling protocol.
 *
 * Use one observer and one [ToolingEventSequencer] per application recording session, then pass
 * the observer to each store. The adapter emits summaries only; it never serializes state or intent
 * object graphs.
 */
@EkamExperimentalApi
class EkamToolingObserver(
  session: ToolingSession,
  private val clock: EkamClock = SystemEkamClock,
  private val sink: ToolingEventSink,
) : StoreObserver {
  override val requiresTransitionTrace: Boolean = true

  private val sequencer = ToolingEventSequencer(session)
  private val lastIntentEventByStore = ConcurrentHashMap<String, String>()
  private val lastTransitionEventByStore = ConcurrentHashMap<String, String>()

  override fun onStoreClosed(storeName: String, storeId: String) {
    lastIntentEventByStore.remove(storeId)
    lastTransitionEventByStore.remove(storeId)
  }

  override fun onIntentReceived(storeName: String, intent: EkamIntent) {
    onIntentReceived(storeName, storeName, intent)
  }

  override fun onIntentReceived(storeName: String, storeId: String, intent: EkamIntent) {
    val event = publish(
      storeId = storeId,
      kind = ToolingEventKind.INTENT_RECEIVED,
      payload = ToolingEventPayload.IntentReceived(
        intentType = intent::class.simpleName ?: "Intent",
        summary = intent.toString(),
      ),
    )
    lastIntentEventByStore[storeId] = event.eventId
  }

  override fun onTransition(entry: TraceEntry) {
    val event = publish(
      storeId = entry.storeId,
      kind = ToolingEventKind.TRANSITION_COMMITTED,
      payload = ToolingEventPayload.TransitionCommitted(
        transitionIndex = entry.index.takeIf { it > 0 }?.toLong(),
        intentSummary = entry.intentSummary,
        changedFields = entry.diffs.map { it.field },
        reducerDurationMicros = entry.reducerDurationMicros,
      ),
      correlationId = lastIntentEventByStore[entry.storeId],
    )
    lastTransitionEventByStore[entry.storeId] = event.eventId
  }

  override fun onCommandEvent(event: CommandTraceEvent) {
    val kind = when (event.outcome) {
      CommandOutcome.Scheduled -> ToolingEventKind.COMMAND_SCHEDULED
      CommandOutcome.Started -> ToolingEventKind.COMMAND_STARTED
      CommandOutcome.Executed -> ToolingEventKind.COMMAND_COMPLETED
      CommandOutcome.Cancelled,
      CommandOutcome.CancelledByLatest -> ToolingEventKind.COMMAND_CANCELLED
      CommandOutcome.DroppedWhileBusy -> ToolingEventKind.COMMAND_DROPPED
      CommandOutcome.Retried -> ToolingEventKind.COMMAND_RETRIED
      CommandOutcome.Failed -> ToolingEventKind.COMMAND_FAILED
    }
    publish(
      storeId = event.storeId,
      kind = kind,
      payload = ToolingEventPayload.CommandLifecycle(
        commandId = event.commandId.ifBlank {
          // Compatibility for manually-created legacy events. Runtime-scheduled commands always
          // receive a stable non-blank identifier from EkamStore.
          "legacy-${sequencer.currentSequence() + 1L}"
        },
        commandType = event.commandName,
        policy = event.policy.name,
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

  override fun onEffectDropped(storeName: String, effect: EkamEffect) {
    publish(
      storeId = storeName,
      kind = ToolingEventKind.EFFECT_DROPPED,
      payload = ToolingEventPayload.Diagnostic(
        code = "EFFECT_DROPPED",
        message = effect.toString(),
      ),
    )
  }

  override fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) {
    publish(
      storeId = storeName,
      kind = ToolingEventKind.EVENT_SOURCE_FAILED,
      payload = ToolingEventPayload.Diagnostic(
        code = "EVENT_SOURCE_FAILED",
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
    // Observability must not alter application behavior when a consumer fails. Keep the sink
    // synchronous by contract but isolate ordinary exceptions; adapters should enqueue only.
    try {
      sink.publish(event)
    } catch (_: Exception) {
      // A disconnected or faulty tooling consumer must never break a store transition.
    }
    return event
  }
}
