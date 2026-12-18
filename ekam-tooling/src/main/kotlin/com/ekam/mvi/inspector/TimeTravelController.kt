package com.ekam.mvi.inspector

import com.ekam.mvi.core.CommandTraceEvent
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.StrictModeWarning
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.TraceEntry
import com.ekam.mvi.core.TransitionCommittedEvent
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Debug-mode guardrail checking [EkamState] immutability and intent handler frame-budget responsiveness.
 *
 * Inspects declared state fields for exposed mutable collections (`ArrayList`, `HashMap`, `HashSet`,
 * `MutableList`, `MutableMap`) and flags reducers exceeding [slowReducerThresholdMicros].
 *
 * @property enabled When `false`, all checks become no-ops (recommended for release builds).
 * @property slowReducerThresholdMicros Maximum expected synchronous reducer duration in microseconds (default `16_000L` = 16ms).
 * @property clock Clock used to stamp emitted [StrictModeWarning]s.
 * @property onWarning Callback invoked immediately whenever a warning is emitted.
 */
@EkamExperimentalApi
class StrictModeValidator(
  private val enabled: Boolean = true,
  private val slowReducerThresholdMicros: Long = 16_000L,
  private val clock: EkamClock = SystemEkamClock,
  private val onWarning: (StrictModeWarning) -> Unit = {},
) : StoreObserver {
  override val requiresTransitionTrace: Boolean = enabled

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
  fun inspectState(storeName: String, state: EkamState, storeId: String = storeName): List<StrictModeWarning> {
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
            storeId = storeId,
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
    inspectState(entry.storeName, entry.stateSnapshot, entry.storeId)
    if (entry.reducerDurationMicros > slowReducerThresholdMicros) {
      emitWarning(
        StrictModeWarning(
          storeName = entry.storeName,
          timestampMs = entry.timestampMs,
          message = "EkamStrictMode: Slow reducer in '${entry.storeName}' (${entry.reducerDurationMicros / 1000.0}ms > 16ms frame budget).",
          fixHint = "Move heavy computation or IO out of the synchronous handler into runAsync work.",
          storeId = entry.storeId,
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
class TimeTravelObserver(
  val storeName: String,
  val storeId: String = storeName,
  private val maxEntries: Int = 100,
) : StoreObserver {
  override val requiresTransitionTrace: Boolean = true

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

  private val _displayedState = MutableStateFlow<EkamState?>(null)
  /** Historical state projection shown by tooling; never mutates the live EkamStore state. */
  val displayedState: StateFlow<EkamState?> = _displayedState.asStateFlow()

  private val _isTimeTraveling = MutableStateFlow(false)
  val isTimeTraveling: StateFlow<Boolean> = _isTimeTraveling.asStateFlow()

  private val _activeCursorIndex = MutableStateFlow<Int?>(null)
  val activeCursorIndex: StateFlow<Int?> = _activeCursorIndex.asStateFlow()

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
      storeId = storeId,
    )
    _entries.value = listOf(entry)
    _displayedState.value = state
    _isTimeTraveling.value = false
    _activeCursorIndex.value = null
  }

  override fun onTransition(entry: TraceEntry) {
    val indexed = entry.copy(index = nextIndex++)
    _entries.update { (it + indexed).takeLast(maxEntries) }
    if (!_isTimeTraveling.value) _displayedState.value = indexed.stateSnapshot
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
    _isTimeTraveling.value = false
    _activeCursorIndex.value = null
    _displayedState.value = _entries.value.lastOrNull()?.stateSnapshot
  }

  /** Selects a historical snapshot without replaying reducers or changing the live store state. */
  fun timeTravelTo(index: Int): Boolean {
    val entry = _entries.value.firstOrNull { it.index == index } ?: return false
    _displayedState.value = entry.stateSnapshot
    _activeCursorIndex.value = index
    _isTimeTraveling.value = true
    return true
  }

  /** Returns the tooling projection to the latest observed live state. */
  fun resumeLive() {
    _displayedState.value = _entries.value.lastOrNull()?.stateSnapshot
    _activeCursorIndex.value = null
    _isTimeTraveling.value = false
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
data class InspectableStoreHandle(
  val storeName: String,
  val observer: TimeTravelObserver,
  val storeId: String = observer.storeId,
  val isTimeTraveling: StateFlow<Boolean>,
  val activeCursorIndex: StateFlow<Int?>,
  val timeTravelTo: (Int) -> Boolean,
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
object EkamInspectorRegistry {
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

/**
 * Opt-in controller that owns historical projections for active stores.
 *
 * It is installed as a StoreObserver by the tooling runtime. Scrubbing changes only the
 * controller's displayedState; the application's live EkamStore state and side effects are
 * never rewound or replayed.
 */
@EkamExperimentalApi
class TimeTravelController(
  private val maxEntriesPerStore: Int = 100,
  private val clock: EkamClock = SystemEkamClock,
) : StoreObserver {
  override val requiresTransitionTrace: Boolean = true

  private val observers = ConcurrentHashMap<String, TimeTravelObserver>()
  private val handles = ConcurrentHashMap<String, InspectableStoreHandle>()

  init {
    require(maxEntriesPerStore > 0) { "maxEntriesPerStore must be positive" }
  }

  override fun onStoreCreated(storeName: String, storeId: String, initialState: EkamState) {
    val observer = TimeTravelObserver(
      storeName = storeName,
      storeId = storeId,
      maxEntries = maxEntriesPerStore,
    )
    observer.recordInitial(initialState, clock.nowEpochMillis())
    val handle = InspectableStoreHandle(
      storeName = storeName,
      observer = observer,
      storeId = storeId,
      isTimeTraveling = observer.isTimeTraveling,
      activeCursorIndex = observer.activeCursorIndex,
      timeTravelTo = { observer.timeTravelTo(it) },
      resumeLive = observer::resumeLive,
    )
    observers[storeId] = observer
    handles[storeId] = handle
    EkamInspectorRegistry.register(handle)
  }

  override fun onTransition(entry: TraceEntry) {
    observers[entry.storeId]?.onTransition(entry)
  }

  override fun onCommandEvent(event: CommandTraceEvent) {
    observers[event.storeId]?.onCommandEvent(event)
  }

  override fun onStrictModeWarning(warning: StrictModeWarning) {
    val storeId = warning.storeId
    if (storeId != null) observers[storeId]?.onStrictModeWarning(warning)
    else observers.values.filter { it.storeName == warning.storeName }.forEach {
      it.onStrictModeWarning(warning)
    }
  }

  override fun onStoreClosed(storeName: String, storeId: String) {
    observers.remove(storeId)
    handles.remove(storeId)?.let(EkamInspectorRegistry::unregister)
  }

  /** Active timeline observer for the unique [storeId], if the store is registered. */
  fun observerFor(storeId: String): TimeTravelObserver? = observers[storeId]
}

/** Fans lifecycle and runtime observer callbacks out to a fixed set of opt-in tooling observers. */
@EkamExperimentalApi
class CompositeStoreObserver(
  private val delegates: List<StoreObserver>,
) : StoreObserver {
  override val requiresTransitionTrace: Boolean
    get() = delegates.any { it.requiresTransitionTrace }

  private fun notifyEach(callback: (StoreObserver) -> Unit) {
    delegates.forEach { observer ->
      try {
        callback(observer)
      } catch (_: Exception) {
        // One optional tooling observer must not prevent delivery to another observer.
      }
    }
  }

  override fun onStoreCreated(storeName: String, initialState: EkamState) =
    notifyEach { it.onStoreCreated(storeName, initialState) }
  override fun onStoreCreated(storeName: String, storeId: String, initialState: EkamState) =
    notifyEach { it.onStoreCreated(storeName, storeId, initialState) }
  override fun onStoreClosed(storeName: String) = notifyEach { it.onStoreClosed(storeName) }
  override fun onStoreClosed(storeName: String, storeId: String) =
    notifyEach { it.onStoreClosed(storeName, storeId) }
  override fun onIntentReceived(storeName: String, intent: com.ekam.mvi.core.EkamIntent) =
    notifyEach { it.onIntentReceived(storeName, intent) }
  override fun onIntentReceived(storeName: String, storeId: String, intent: com.ekam.mvi.core.EkamIntent) =
    notifyEach { it.onIntentReceived(storeName, storeId, intent) }
  override fun onTransitionCommitted(event: TransitionCommittedEvent) =
    notifyEach { it.onTransitionCommitted(event) }
  override fun onTransition(entry: TraceEntry) = notifyEach { it.onTransition(entry) }
  override fun onCommandEvent(event: CommandTraceEvent) = notifyEach { it.onCommandEvent(event) }
  override fun onTaskFailure(storeName: String, taskId: String, taskType: String, throwable: Throwable) =
    notifyEach { it.onTaskFailure(storeName, taskId, taskType, throwable) }
  override fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) =
    notifyEach { it.onEventSourceError(storeName, sourceName, throwable) }
  override fun onStatePersistenceError(storeName: String, throwable: Throwable) =
    notifyEach { it.onStatePersistenceError(storeName, throwable) }
  override fun onEffectDropped(storeName: String, effect: com.ekam.mvi.core.EkamEffect) =
    notifyEach { it.onEffectDropped(storeName, effect) }
  override fun onStrictModeWarning(warning: StrictModeWarning) =
    notifyEach { it.onStrictModeWarning(warning) }
}
