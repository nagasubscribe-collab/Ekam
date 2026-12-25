package com.ekam.mvi.core

/**
 * Lifecycle outcome recorded for an asynchronous task executed by [EkamStore].
 */
enum class TaskOutcome {
  /** Task was handed to the concurrency scheduler. */
  Scheduled,

  /** Task work began for an attempt. */
  Started,

  /** Task work completed normally. */
  Executed,

  /** Task was cancelled for a reason other than [TaskMode.Latest] supersession. */
  Cancelled,

  /** In-flight task was cancelled because newer [TaskMode.Latest] work arrived on the same key. */
  CancelledByLatest,

  /** Incoming task was ignored because [TaskMode.Drop] work was already active on the same key. */
  DroppedWhileBusy,

  /** Task failed on an intermediate attempt and was scheduled for backoff retry via [TaskRetryPolicy]. */
  Retried,

  /** Task terminated with an uncaught exception after exhausting any configured retries. */
  Failed,
}

/**
 * Single changed property between two consecutive state snapshots computed by [StateDiffCalculator].
 */
data class StateDiffField(
  val field: String,
  val before: String,
  val after: String,
)

/**
 * Immutable audit record emitted after every committed synchronous transition inside [EkamStore].
 */
data class TraceEntry(
  val index: Int,
  val storeName: String,
  val timestampMs: Long,
  val actionSummary: String,
  val stateSnapshot: Any,
  val stateSummary: String,
  val diffs: List<StateDiffField>,
  val tasks: List<String>,
  val events: List<String>,
  val handlerDurationMicros: Long,
  /** Unique identity for this store instance, even when multiple stores share a display name. */
  val storeId: String = storeName,
)

/**
 * Telemetry event describing an asynchronous task scheduling, cancellation, drop, retry, or completion event.
 */
data class TaskTraceEvent(
  val storeName: String,
  val timestampMs: Long,
  val taskName: String,
  val mode: TaskMode,
  val key: String,
  val outcome: TaskOutcome,
  val detail: String = "",
  /** Stable identifier shared by every lifecycle event for one scheduled task. */
  val taskId: String = "",
  /** One-based execution attempt, or null for scheduling-only events. */
  val attempt: Int? = null,
  /** Monotonic elapsed duration of the attempt when known. */
  val durationMillis: Long? = null,
  /** Unique identity for this store instance, even when multiple stores share a display name. */
  val storeId: String = storeName,
)

/**
 * Actionable debug warning emitted by optional tooling validators when state immutability or
 * frame-budget invariants are violated.
 */
data class StrictModeWarning(
  val storeName: String,
  val timestampMs: Long,
  val message: String,
  val fixHint: String,
  /** Unique identity for the store instance when known. */
  val storeId: String? = null,
)

/**
 * Cross-cutting runtime observer.
 *
 * Runtime notifications are delivered in order on a bounded background queue, never on the
 * serialized transition actor. Slow observers can cause diagnostic notifications to be dropped;
 * inspect [EkamStore.droppedObserverNotificationCount] to monitor overflow.
 *
 * Lifecycle callbacks ([onStoreCreated], [onStoreClosed]) run synchronously during construction
 * and shutdown; action, transition, and diagnostic callbacks use the bounded async queue.
 */
interface StoreObserver {
  /**
   * Set to `true` only when this observer needs the full state snapshot/diff [TraceEntry].
   * The default avoids allocating trace snapshots and structural diffs for ordinary observers.
   */
  val requiresTransitionTrace: Boolean get() = false

  /** Convenience callback for store creation when the observer does not need instance identity. */
  fun onStoreCreated(storeName: String, initialState: Any) {}

  /** Identity-aware lifecycle callback invoked by the runtime before the store accepts actions. */
  fun onStoreCreated(storeName: String, storeId: String, initialState: Any) =
    onStoreCreated(storeName, initialState)

  /** Convenience callback for store shutdown when the observer does not need instance identity. */
  fun onStoreClosed(storeName: String) {}

  /** Identity-aware lifecycle callback invoked when this store instance closes. */
  fun onStoreClosed(storeName: String, storeId: String) = onStoreClosed(storeName)

  /** Convenience callback for observers that intentionally aggregate same-named stores. */
  fun onActionReceived(storeName: String, action: Any) {}

  /** Identity-aware action notification invoked through the bounded asynchronous observer queue. */
  fun onActionReceived(storeName: String, storeId: String, action: Any) =
    onActionReceived(storeName, action)

  /** Called for every committed transition with lightweight timing metadata. */
  fun onTransitionCommitted(event: TransitionCommittedEvent) {}

  /** Called only when [requiresTransitionTrace] is `true`, with a full state snapshot and diff. */
  fun onTransition(entry: TraceEntry) {}

  /** Called whenever asynchronous task work is scheduled, executed, cancelled, dropped, retried, or fails. */
  fun onTaskEvent(event: TaskTraceEvent) {}

  /** Called when an async task terminates with an unhandled [throwable] after exhausting retries. */
  fun onTaskFailure(storeName: String, taskId: String, taskName: String, throwable: Throwable) {}

  /** Called when an `observe(...)` stream terminates with an unhandled [throwable]. */
  fun onObserveError(storeName: String, sourceName: String, throwable: Throwable) {}

  /** Called when the optional state-persistence callback fails after a state transition commits. */
  fun onStatePersistenceError(storeName: String, throwable: Throwable) {}

  /** Called when the bounded one-shot event queue cannot accept an [event]. */
  fun onEventDropped(storeName: String, event: Any) {}

  /** Called when an optional tooling validator detects a mutable state field or slow handler. */
  fun onStrictModeWarning(warning: StrictModeWarning) {}
}

/**
 * Structural top-level field diff calculator for immutable Kotlin state data classes.
 */
object StateDiffCalculator {
  /** Reads top-level state properties as string values in deterministic alphabetical field order. */
  fun parseFields(state: Any): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    val getters = state::class.java.methods
      .filter { method ->
        method.parameterCount == 0 &&
          method.returnType != Void.TYPE &&
          (method.name.startsWith("get") && method.name.length > 3 ||
            method.name.startsWith("is") && method.name.length > 2) &&
          method.name !in setOf("getClass")
      }
      .sortedBy { it.name }

    getters.forEach { getter ->
      runCatching {
        val propertyName = when {
          getter.name.startsWith("get") -> getter.name.substring(3).replaceFirstChar { it.lowercase() }
          else -> getter.name.substring(2).replaceFirstChar { it.lowercase() }
        }
        result[propertyName] = getter.invoke(state)?.toString() ?: "null"
      }
    }

    if (result.isEmpty()) {
      result["value"] = state.toString()
    }
    return result
  }

  /** Computes a list of [StateDiffField] entries representing every changed top-level property. */
  fun diff(previous: Any, next: Any): List<StateDiffField> {
    if (previous == next) return emptyList()
    val prevFields = parseFields(previous)
    val nextFields = parseFields(next)
    val allKeys = (prevFields.keys + nextFields.keys).distinct().sorted()
    return allKeys.mapNotNull { key ->
      val before = prevFields[key] ?: "<none>"
      val after = nextFields[key] ?: "<none>"
      if (before != after) StateDiffField(field = key, before = before, after = after) else null
    }
  }
}
