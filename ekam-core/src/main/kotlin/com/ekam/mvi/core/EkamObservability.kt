package com.ekam.mvi.core


/**
 * Lifecycle outcome recorded for an asynchronous task executed by [EkamStore].
 */
enum class CommandOutcome {
  /** Task was handed to the concurrency scheduler. */
  Scheduled,

  /** Task work began for an attempt. */
  Started,

  /** Task work completed normally. */
  Executed,

  /** Command was cancelled for a reason other than Latest supersession. */
  Cancelled,

  /** In-flight task was cancelled because newer [ConcurrencyPolicy.Latest] work arrived on the same key. */
  CancelledByLatest,

  /** Incoming task was ignored because [ConcurrencyPolicy.Drop] work was already active on the same key. */
  DroppedWhileBusy,

  /** Task failed on an intermediate attempt and was scheduled for backoff retry via [RetryPolicy]. */
  Retried,

  /** Task terminated with an uncaught exception after exhausting any configured retries. */
  Failed,
}

/**
 * Single changed property between two consecutive [EkamState] snapshots computed by [StateDiffCalculator].
 *
 * @property field Property name read from the state's JVM backing field.
 * @property before Value string before the transition (or `"<none>"`).
 * @property after Value string after the transition (or `"<none>"`).
 */
data class StateDiffField(
  val field: String,
  val before: String,
  val after: String,
)

/**
 * Immutable audit record emitted after every committed synchronous intent transition inside [EkamStore].
 *
 * @property index Monotonically increasing transition sequence number within a tooling time-travel observer.
 * @property storeName Name of the [EkamStore] that produced this transition.
 * @property timestampMs Epoch timestamp in milliseconds obtained from [EkamClock].
 * @property intentSummary Human-readable summary of the triggering [EkamIntent].
 * @property stateSnapshot Exact immutable [EkamState] snapshot captured for time-travel restoration.
 * @property stateSummary String representation of [stateSnapshot].
 * @property diffs Field-by-field differences relative to the prior state.
 * @property commands Summary labels of asynchronous tasks scheduled by this transition (legacy property name).
 * @property effects Summary labels of one-shot effects emitted by this transition.
 * @property reducerDurationMicros Synchronous handler execution time in microseconds (legacy property name).
 */
data class TraceEntry(
  val index: Int,
  val storeName: String,
  val timestampMs: Long,
  val intentSummary: String,
  val stateSnapshot: EkamState,
  val stateSummary: String,
  val diffs: List<StateDiffField>,
  val commands: List<String>,
  val effects: List<String>,
  val reducerDurationMicros: Long,
  /** Unique identity for this store instance, even when multiple stores share a display name. */
  val storeId: String = storeName,
)

/**
 * Telemetry event describing an asynchronous task scheduling, cancellation, drop, retry, or completion event.
 *
 * @property storeName Originating [EkamStore.name].
 * @property timestampMs Epoch timestamp in milliseconds.
 * @property commandName Task type label (legacy property name).
 * @property policy [ConcurrencyPolicy] governing this command.
 * @property key Task concurrency lane identifier.
 * @property outcome Observed [CommandOutcome].
 * @property detail Optional diagnostic context (e.g., retry delay or error message).
 */
data class CommandTraceEvent(
  val storeName: String,
  val timestampMs: Long,
  val commandName: String,
  val policy: ConcurrencyPolicy,
  val key: String,
  val outcome: CommandOutcome,
  val detail: String = "",
  /** Stable identifier shared by every lifecycle event for one scheduled command. */
  val commandId: String = "",
  /** One-based execution attempt, or null for scheduling-only events. */
  val attempt: Int? = null,
  /** Monotonic elapsed duration of the attempt when known. */
  val durationMillis: Long? = null,
  /** Unique identity for this store instance, even when multiple stores share a display name. */
  val storeId: String = storeName,
)

/**
 * Actionable debug warning emitted by the optional tooling StrictModeValidator when state immutability or frame-budget
 * invariants are violated.
 *
 * @property storeName Store where the violation occurred.
 * @property timestampMs Epoch timestamp in milliseconds.
 * @property message Human-readable summary of the detected problem.
 * @property fixHint Concrete remediation hint for developers and AI coding assistants.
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
 * Read-only observer hook for cross-cutting concerns (Time-Travel, Analytics, Crash Breadcrumbs,
 * Performance Tracing, StrictMode validation) without polluting synchronous intent handlers.
 *
 * All callbacks default to no-ops so observers only implement the events they care about.
 */
/**
 * Cross-cutting runtime observer.
 *
 * Runtime notifications are delivered in order on a bounded background queue, never on the
 * serialized transition actor. Slow observers can cause diagnostic notifications to be dropped;
 * inspect [EkamStore.droppedObserverNotificationCount] to monitor overflow.
 *
 * This fan-out callback contract is distinct from [EkamStore.events], a per-store bounded
 * single-consumer flow. StoreObserver is intended for cross-cutting diagnostics that must be
 * delivered to each registered observer; events is intended for an application-owned consumer
 * that wants to collect runtime event objects from one store. Neither is the serialized tooling
 * protocol; tooling adapters translate runtime observations into wire envelopes.
 *
 * The storeId-bearing lifecycle and intent callbacks are the identity-aware entry points invoked
 * by the runtime. Their name-only counterparts are convenience hooks for observers that do not
 * need to distinguish two live stores with the same display name. Lifecycle callbacks run
 * synchronously during construction/shutdown; intent and diagnostic callbacks use the async queue.
 */
interface StoreObserver {
  /**
   * Set to `true` only when this observer needs the full state snapshot/diff [TraceEntry].
   * The default avoids allocating trace snapshots and structural diffs for ordinary observers.
   * This value must remain stable for the lifetime of a store using this observer.
   */
  val requiresTransitionTrace: Boolean get() = false

  /** Convenience callback for store creation when the observer does not need instance identity. */
  fun onStoreCreated(storeName: String, initialState: EkamState) {}

  /** Identity-aware lifecycle callback invoked by the runtime before the store accepts intents. */
  fun onStoreCreated(storeName: String, storeId: String, initialState: EkamState) =
    onStoreCreated(storeName, initialState)

  /** Convenience callback for store shutdown when the observer does not need instance identity. */
  fun onStoreClosed(storeName: String) {}

  /** Identity-aware lifecycle callback invoked when this store instance is removed. */
  fun onStoreClosed(storeName: String, storeId: String) = onStoreClosed(storeName)

  /** Convenience callback for observers that intentionally aggregate same-named stores. */
  fun onIntentReceived(storeName: String, intent: EkamIntent) {}

  /** Identity-aware intent notification invoked through the bounded asynchronous observer queue. */
  fun onIntentReceived(storeName: String, storeId: String, intent: EkamIntent) =
    onIntentReceived(storeName, intent)

  /** Called for every committed transition with lightweight timing metadata. */
  fun onTransitionCommitted(event: TransitionCommittedEvent) {}

  /** Called only when [requiresTransitionTrace] is `true`, with a full state snapshot and diff. */
  fun onTransition(entry: TraceEntry) {}

  /** Called whenever asynchronous task work is scheduled, executed, cancelled, dropped, retried, or fails. */
  fun onCommandEvent(event: CommandTraceEvent) {}

  /** Called when asynchronous task work fails with an unhandled [throwable] after exhausting retries. */

  /** Called when a 1.0 async task terminates after exhausting its retry policy. */
  fun onTaskFailure(storeName: String, taskId: String, taskType: String, throwable: Throwable) {}

  /** Called when an [EventSource] stream terminates with an unhandled [throwable]. */
  fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) {}

  /** Called when the optional state-persistence callback fails after a state transition commits. */
  fun onStatePersistenceError(storeName: String, throwable: Throwable) {}

  /** Called when the bounded one-shot effect queue cannot accept an [effect]. */
  fun onEffectDropped(storeName: String, effect: EkamEffect) {}

  /** Called when the optional tooling StrictModeValidator detects a mutable state field or slow reducer. */
  fun onStrictModeWarning(warning: StrictModeWarning) {}
}

/**
 * Structural top-level field diff calculator for Kotlin state data classes.
 *
 * Reads backing fields directly instead of parsing `toString()`, so commas, equals signs, and
 * nested delimiters inside property values cannot be mistaken for property boundaries.
 */
object StateDiffCalculator {
  /**
   * Reads top-level state properties as string values in deterministic alphabetical field order.
   *
   * @param state Immutable state instance.
   * @return Ordered map of backing-field names to stringified values.
   */
  fun parseFields(state: EkamState): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    // Read through public property getters only. This respects custom redaction getters and
    // includes inherited/delegated properties without opening private backing fields.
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
  /**
   * Computes a list of [StateDiffField] entries representing every top-level field whose
   * stringified value changed between [previous] and [next].
   *
   * @param previous State before reduction.
   * @param next State after reduction.
   * @return List of changed fields, or an empty list if [previous] equals [next].
   */
  fun diff(previous: EkamState, next: EkamState): List<StateDiffField> {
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
