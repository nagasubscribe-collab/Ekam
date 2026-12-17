package com.ekam.mvi.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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
 * @property index Monotonically increasing transition sequence number within [TimeTravelObserver].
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
 * Actionable debug warning raised by [StrictModeValidator] when state immutability or frame-budget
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
 * inspect [EkamStore.droppedObserverNotificationCount] to monitor overflow. Store lifecycle
 * registration callbacks are synchronous and should remain fast.
 */
interface StoreObserver {
  /** Called once when a store is created, before it begins accepting intents. */
  fun onStoreCreated(storeName: String, initialState: EkamState) {}
  fun onStoreCreated(storeName: String, storeId: String, initialState: EkamState) =
    onStoreCreated(storeName, initialState)

  /** Called once when a store has stopped accepting work and is being removed from tooling. */
  fun onStoreClosed(storeName: String) {}
  fun onStoreClosed(storeName: String, storeId: String) = onStoreClosed(storeName)

  /** Called immediately before an [intent] enters its matching synchronous DSL handler. */
  fun onIntentReceived(storeName: String, intent: EkamIntent) {}
  fun onIntentReceived(storeName: String, storeId: String, intent: EkamIntent) =
    onIntentReceived(storeName, intent)

  /** Called after the synchronous handler commits a new state snapshot and builds its [TraceEntry]. */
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

  /** Called when [StrictModeValidator] detects a mutable state field or slow reducer. */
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

/**
 * Debug-mode guardrail checking [EkamState] immutability and [Reducer] frame-budget responsiveness.
 *
 * Inspects declared state fields for exposed mutable collections (`ArrayList`, `HashMap`, `HashSet`,
 * `MutableList`, `MutableMap`) and flags reducers exceeding [slowReducerThresholdMicros].
 *
 * @property enabled When `false`, all checks become no-ops (recommended for release builds).
 * @property slowReducerThresholdMicros Maximum expected synchronous reducer duration in microseconds (default `16_000L` = 16ms).
 * @property clock Clock used to stamp emitted [StrictModeWarning]s.
 * @property onWarning Callback invoked immediately whenever a warning is emitted.
 */
internal class StrictModeValidator(
  private val enabled: Boolean = true,
  private val slowReducerThresholdMicros: Long = 16_000L,
  private val clock: EkamClock = SystemEkamClock,
  private val onWarning: (StrictModeWarning) -> Unit = {},
) : StoreObserver {

  private val _warnings = MutableStateFlow<List<StrictModeWarning>>(emptyList())

  /** Reactive stream of the most recent 50 [StrictModeWarning]s recorded by this validator. */
  val warnings: StateFlow<List<StrictModeWarning>> = _warnings.asStateFlow()

  /**
   * Performs a conservative, shallow heuristic check of public state properties for collection values
   * that may be mutable. JVM collection interfaces cannot prove deep immutability.
   *
   * @param storeName Name of the owning store.
   * @param state State instance to inspect.
   * @return List of newly discovered [StrictModeWarning]s (empty if valid or disabled).
   */
  fun inspectState(storeName: String, state: EkamState): List<StrictModeWarning> {
    if (!enabled) return emptyList()
    val found = mutableListOf<StrictModeWarning>()
    val fields = runCatching { state::class.java.declaredFields }.getOrDefault(emptyArray())
    for (field in fields) {
      if (field.isSynthetic || java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
      runCatching {
        field.isAccessible = true
        val value = field.get(state) ?: return@runCatching
        val isSuspiciousMutable = isKnownMutableCollection(value) ||
          value.javaClass.isArray ||
          value is MutableCollection<*> && isMutableArrayOrSetExposed(field.type) ||
          value is MutableMap<*, *> && isMutableMapExposed(field.type)
        if (isSuspiciousMutable) {
          val cls = value::class.java.name
          found += StrictModeWarning(
            storeName = storeName,
            timestampMs = clock.nowEpochMillis(),
            message = "EkamStrictMode: State field '${field.name}' in ${state::class.simpleName} is mutable ($cls).",
            fixHint = "Replace with immutable List<T>/Set<T>/Map<K,V> created via listOf()/toList() so Compose & Time-Travel remain deterministic.",
          )
        }
      }
    }
    found.forEach { emitWarning(it) }
    return found
  }

  /**
   * Detects common mutable collection implementations even when the state property is declared
   * using a read-only Kotlin interface such as [List] or [Map].
   *
   * Kotlin's read-only collection interfaces do not guarantee an immutable runtime object, so
   * checking only the declared field type misses values such as `val items: List<T> = mutableListOf()`.
   */
  private fun isKnownMutableCollection(value: Any): Boolean {
    val type = value.javaClass
    val name = type.name
    if (type.isArray) return true
    if (value !is Collection<*> && value !is Map<*, *>) return false

    // Kotlin/JDK immutable collection implementations are safe to ignore. For other collection
    // implementations, including custom wrappers, conservatively warn: the JVM interfaces do
    // not expose whether mutation is supported or whether a wrapper is backed by mutable data.
    val knownImmutable = name.startsWith("java.util.ImmutableCollections\$") ||
      name.startsWith("kotlin.collections.Empty") ||
      name.startsWith("kotlin.collections.Singleton") ||
      name.startsWith("kotlin.collections.builders.")
    return !knownImmutable
  }
  private fun isMutableArrayOrSetExposed(declaredType: Class<*>): Boolean =
    declaredType.name.contains("ArrayList") ||
      declaredType.name.contains("HashSet") ||
      declaredType.name.contains("LinkedList") ||
      declaredType.name.contains("MutableList")

  private fun isMutableMapExposed(declaredType: Class<*>): Boolean =
    declaredType.name.contains("HashMap") ||
      declaredType.name.contains("LinkedHashMap") ||
      declaredType.name.contains("MutableMap")

  override fun onTransition(entry: TraceEntry) {
    if (!enabled) return
    inspectState(entry.storeName, entry.stateSnapshot)
    if (entry.reducerDurationMicros > slowReducerThresholdMicros) {
      emitWarning(
        StrictModeWarning(
          storeName = entry.storeName,
          timestampMs = entry.timestampMs,
          message = "EkamStrictMode: Slow reducer in '${entry.storeName}' (${entry.reducerDurationMicros / 1000.0}ms > 16ms frame budget).",
          fixHint = "Move heavy computation or IO out of Reducer.reduce() into an EffectHandler command.",
        ),
      )
    }
  }

  private fun emitWarning(warning: StrictModeWarning) {
    _warnings.update { (it + warning).takeLast(50) }
    onWarning(warning)
  }
}

/**
 * Bounded ring-buffer [StoreObserver] powering Ekam's in-app Time-Travel Debugger and 1-click
 * AI-ready JSON trace export.
 *
 * @property storeName Name of the observed [EkamStore].
 * @property maxEntries Maximum number of transitions and command events retained in memory.
 */
@EkamExperimentalApi
internal class TimeTravelObserver(
  val storeName: String,
  private val maxEntries: Int = 100,
) : StoreObserver {
  init {
    require(storeName.isNotBlank()) { "storeName must not be blank" }
    require(maxEntries > 0) { "maxEntries must be positive" }
  }

  private val _entries = MutableStateFlow<List<TraceEntry>>(emptyList())

  /** Ordered ring buffer of recorded state transitions, starting with `<InitialState>`. */
  val entries: StateFlow<List<TraceEntry>> = _entries.asStateFlow()

  private val _commandEvents = MutableStateFlow<List<CommandTraceEvent>>(emptyList())

  /** Ordered ring buffer of command scheduling, cancellation, drop, retry, and failure events. */
  val commandEvents: StateFlow<List<CommandTraceEvent>> = _commandEvents.asStateFlow()

  private val _warnings = MutableStateFlow<List<StrictModeWarning>>(emptyList())

  /** Ordered ring buffer of [StrictModeWarning]s captured for this store. */
  val warnings: StateFlow<List<StrictModeWarning>> = _warnings.asStateFlow()

  private var nextIndex = 0

  /**
   * Seeds the timeline with the store's initial state snapshot at index `0`.
   *
   * @param state Initial [EkamState] snapshot.
   * @param timestampMs Creation epoch timestamp in milliseconds.
   */
  fun recordInitial(state: EkamState, timestampMs: Long) {
    val entry = TraceEntry(
      index = nextIndex++,
      storeName = storeName,
      timestampMs = timestampMs,
      intentSummary = "<InitialState>",
      stateSnapshot = state,
      stateSummary = state.toString(),
      diffs = emptyList(),
      commands = emptyList(),
      effects = emptyList(),
      reducerDurationMicros = 0L,
    )
    _entries.value = listOf(entry)
  }

  override fun onTransition(entry: TraceEntry) {
    val indexed = entry.copy(index = nextIndex++)
    _entries.update { (it + indexed).takeLast(maxEntries) }
  }

  override fun onCommandEvent(event: CommandTraceEvent) {
    _commandEvents.update { (it + event).takeLast(maxEntries) }
  }

  override fun onStrictModeWarning(warning: StrictModeWarning) {
    _warnings.update { (it + warning).takeLast(50) }
  }

  /**
   * Resets historical trace entries while retaining the latest live head snapshot at index `0`.
   */
  fun clear() {
    val head = _entries.value.lastOrNull()
    _entries.value = if (head != null) listOf(head.copy(index = 0)) else emptyList()
    nextIndex = _entries.value.size
    _commandEvents.value = emptyList()
  }

  /**
   * Serializes the most recent transitions, command policy outcomes, and StrictMode warnings into
   * a compact JSON payload designed for pasting directly into an LLM (Claude, Gemini, ChatGPT) to
   * diagnose state bugs or concurrency races.
   *
   * @param limit Maximum number of recent transitions and command events to include.
   * @return Formatted JSON document string.
   */
  fun exportTraceJson(limit: Int = 25): String {
    val recentEntries = _entries.value.takeLast(limit)
    val recentCommands = _commandEvents.value.takeLast(limit)
    val recentWarnings = _warnings.value.takeLast(10)
    return buildString {
      appendLine("{")
      appendLine("  \"framework\": \"Ekam MVI 1.0.0\",")
      appendLine("  \"store\": \"${escapeJson(storeName)}\",")
      appendLine("  \"transitions\": [")
      recentEntries.forEachIndexed { idx, e ->
        append("    {")
        append("\"index\": ${e.index}, ")
        append("\"ts\": ${e.timestampMs}, ")
        append("\"intent\": \"${escapeJson(e.intentSummary)}\", ")
        append("\"reducerUs\": ${e.reducerDurationMicros}, ")
        append("\"commands\": [${e.commands.joinToString { "\"${escapeJson(it)}\"" }}], ")
        append("\"effects\": [${e.effects.joinToString { "\"${escapeJson(it)}\"" }}], ")
        append("\"diffs\": [")
        append(
          e.diffs.joinToString { d ->
            "{\"field\":\"${escapeJson(d.field)}\",\"before\":\"${escapeJson(d.before)}\",\"after\":\"${escapeJson(d.after)}\"}"
          },
        )
        append("]}")
        if (idx < recentEntries.lastIndex) append(",")
        appendLine()
      }
      appendLine("  ],")
      appendLine("  \"commandPolicies\": [")
      recentCommands.forEachIndexed { idx, c ->
        append("    {\"commandId\":\"${escapeJson(c.commandId)}\",\"command\":\"${escapeJson(c.commandName)}\",\"policy\":\"${c.policy.name}\",\"key\":\"${escapeJson(c.key)}\",\"outcome\":\"${c.outcome.name}\",\"attempt\":${c.attempt ?: "null"},\"durationMs\":${c.durationMillis ?: "null"},\"detail\":\"${escapeJson(c.detail)}\"}")
        if (idx < recentCommands.lastIndex) append(",")
        appendLine()
      }
      appendLine("  ],")
      appendLine("  \"strictModeWarnings\": [")
      recentWarnings.forEachIndexed { idx, w ->
        append("    {\"message\":\"${escapeJson(w.message)}\",\"fixHint\":\"${escapeJson(w.fixHint)}\"}")
        if (idx < recentWarnings.lastIndex) append(",")
        appendLine()
      }
      appendLine("  ]")
      append("}")
    }
  }

  /**
   * Escapes JSON string content after applying a raw-character length bound.
   *
   * Escaping before truncation can cut an escape sequence in half and produce invalid JSON.
   * Preserve all JSON control characters, including carriage returns, rather than deleting data.
   */
  private fun escapeJson(value: String): String = buildString {
    value.take(240).forEach { character ->
      when (character) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\b' -> append("\\b")
        '\u000C' -> append("\\f")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> if (character.code < 0x20) {
          append("\\u")
          append(character.code.toString(16).padStart(4, '0'))
        } else {
          append(character)
        }
      }
    }
  }
}

/**
 * Control handle registered by an active [EkamStore] with [EkamInspectorRegistry] so the in-app
 * Inspector UI and floating Trace Pill can inspect and time-travel the store safely.
 *
 * @property storeName Unique store identifier.
 * @property observer Backing [TimeTravelObserver] holding transitions and command traces.
 * @property isTimeTraveling Reactive flag indicating whether the store is currently paused on a historical snapshot.
 * @property activeCursorIndex Currently selected trace index while time-traveling, or `null` when live.
 * @property timeTravelTo Callback jumping UI state to a recorded trace index without re-running side effects.
 * @property resumeLive Callback exiting time-travel mode and restoring live head state.
 */
@EkamExperimentalApi
internal data class InspectableStoreHandle(
  val storeName: String,
  val observer: TimeTravelObserver,
  val isTimeTraveling: StateFlow<Boolean>,
  val activeCursorIndex: StateFlow<Int?>,
  val timeTravelTo: (Int) -> Unit,
  val resumeLive: () -> Unit,
)

/**
 * Process-wide debug registry allowing the Live Inspector screen and floating Trace Pill to discover
 * and scrub all currently active [EkamStore] instances.
 *
 * Safely tracks a per-name stack of handles so multi-instance navigation (e.g., pushing
 * `ProductDetail B` on top of `ProductDetail A`) automatically restores `A` when `B` closes.
 */
@EkamExperimentalApi
internal object EkamInspectorRegistry {
  private val lock = Any()
  private val handleStacks = LinkedHashMap<String, MutableList<InspectableStoreHandle>>()
  private val _stores = MutableStateFlow<Map<String, InspectableStoreHandle>>(emptyMap())

  /** Reactive map of active store names to their top-most [InspectableStoreHandle]. */
  val stores: StateFlow<Map<String, InspectableStoreHandle>> = _stores.asStateFlow()

  /** Registers an active store [handle], making it the top-most handle for [InspectableStoreHandle.storeName]. */
  fun register(handle: InspectableStoreHandle) {
    synchronized(lock) {
      val stack = handleStacks.getOrPut(handle.storeName) { mutableListOf() }
      stack.removeAll { it === handle }
      stack.add(handle)
      publishSnapshotLocked()
    }
  }

  /**
   * Instance-safe unregistration removing only [handle] from its name stack.
   * If an earlier live store with the same name is still open underneath, it is restored immediately.
   */
  fun unregister(handle: InspectableStoreHandle) {
    synchronized(lock) {
      val stack = handleStacks[handle.storeName] ?: return
      stack.removeAll { it === handle }
      if (stack.isEmpty()) {
        handleStacks.remove(handle.storeName)
      }
      publishSnapshotLocked()
    }
  }

  /** Removes all handles registered under [storeName]. Prefer [unregister] with the exact handle when available. */
  fun unregister(storeName: String) {
    synchronized(lock) {
      handleStacks.remove(storeName)
      publishSnapshotLocked()
    }
  }

  /** Clears all registered handles (primarily useful in unit test teardown). */
  fun clear() {
    synchronized(lock) {
      handleStacks.clear()
      _stores.value = emptyMap()
    }
  }

  private fun publishSnapshotLocked() {
    val snapshot = LinkedHashMap<String, InspectableStoreHandle>(handleStacks.size)
    handleStacks.forEach { (name, stack) ->
      stack.lastOrNull()?.let { snapshot[name] = it }
    }
    _stores.value = snapshot
  }
}
