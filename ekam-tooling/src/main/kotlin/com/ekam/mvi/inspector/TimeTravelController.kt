package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.StrictModeWarning
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.TaskTraceEvent
import com.ekam.mvi.core.TraceEntry
import com.ekam.mvi.core.TransitionCommittedEvent
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Debug-mode guardrail checking state immutability and handler frame-budget responsiveness.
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

  /** Performs a conservative heuristic check of state properties for mutable collections. */
  fun inspectState(storeName: String, state: Any, storeId: String = storeName): List<StrictModeWarning> {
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

  private fun isKnownMutableCollection(value: Any): Boolean {
    val type = value.javaClass
    val name = type.name
    if (type.isArray) return true
    if (value !is Collection<*> && value !is Map<*, *>) return false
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
    if (entry.handlerDurationMicros > slowReducerThresholdMicros) {
      emitWarning(
        StrictModeWarning(
          storeName = entry.storeName,
          timestampMs = entry.timestampMs,
          message = "EkamStrictMode: Slow handler in '${entry.storeName}' (${entry.handlerDurationMicros / 1000.0}ms > 16ms frame budget).",
          fixHint = "Move heavy computation or IO out of the synchronous handler into task(...) work.",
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
 * Bounded ring-buffer [StoreObserver] powering Ekam's in-app Time-Travel Debugger and JSON trace export.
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
  val entries: StateFlow<List<TraceEntry>> = _entries.asStateFlow()

  private val _taskEvents = MutableStateFlow<List<TaskTraceEvent>>(emptyList())
  val taskEvents: StateFlow<List<TaskTraceEvent>> = _taskEvents.asStateFlow()

  private val _warnings = MutableStateFlow<List<StrictModeWarning>>(emptyList())
  val warnings: StateFlow<List<StrictModeWarning>> = _warnings.asStateFlow()

  private var nextIndex = 0

  private val _displayedState = MutableStateFlow<Any?>(null)
  /** Historical state projection shown by tooling; never mutates the live EkamStore state. */
  val displayedState: StateFlow<Any?> = _displayedState.asStateFlow()

  private val _isTimeTraveling = MutableStateFlow(false)
  val isTimeTraveling: StateFlow<Boolean> = _isTimeTraveling.asStateFlow()

  private val _activeCursorIndex = MutableStateFlow<Int?>(null)
  val activeCursorIndex: StateFlow<Int?> = _activeCursorIndex.asStateFlow()

  /** Seeds the timeline with the store's initial state snapshot at index `0`. */
  fun recordInitial(state: Any, timestampMs: Long) {
    val entry = TraceEntry(
      index = nextIndex++,
      storeName = storeName,
      timestampMs = timestampMs,
      actionSummary = "<InitialState>",
      stateSnapshot = state,
      stateSummary = state.toString(),
      diffs = emptyList(),
      tasks = emptyList(),
      events = emptyList(),
      handlerDurationMicros = 0L,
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

  override fun onTaskEvent(event: TaskTraceEvent) {
    _taskEvents.update { (it + event).takeLast(maxEntries) }
  }

  override fun onStrictModeWarning(warning: StrictModeWarning) {
    _warnings.update { (it + warning).takeLast(50) }
  }

  fun clear() {
    val head = _entries.value.lastOrNull()
    _entries.value = if (head != null) listOf(head.copy(index = 0)) else emptyList()
    nextIndex = _entries.value.size
    _taskEvents.value = emptyList()
    _isTimeTraveling.value = false
    _activeCursorIndex.value = null
    _displayedState.value = _entries.value.lastOrNull()?.stateSnapshot
  }

  fun timeTravelTo(index: Int): Boolean {
    val entry = _entries.value.firstOrNull { it.index == index } ?: return false
    _displayedState.value = entry.stateSnapshot
    _activeCursorIndex.value = index
    _isTimeTraveling.value = true
    return true
  }

  fun resumeLive() {
    _displayedState.value = _entries.value.lastOrNull()?.stateSnapshot
    _activeCursorIndex.value = null
    _isTimeTraveling.value = false
  }

  fun exportTraceJson(limit: Int = 25): String {
    val recentEntries = _entries.value.takeLast(limit)
    val recentTasks = _taskEvents.value.takeLast(limit)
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
        append("\"action\": \"${escapeJson(e.actionSummary)}\", ")
        append("\"handlerUs\": ${e.handlerDurationMicros}, ")
        append("\"tasks\": [${e.tasks.joinToString { "\"${escapeJson(it)}\"" }}], ")
        append("\"events\": [${e.events.joinToString { "\"${escapeJson(it)}\"" }}], ")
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
      appendLine("  \"taskPolicies\": [")
      recentTasks.forEachIndexed { idx, t ->
        append("    {\"taskId\":\"${escapeJson(t.taskId)}\",\"task\":\"${escapeJson(t.taskName)}\",\"mode\":\"${t.mode.name}\",\"key\":\"${escapeJson(t.key)}\",\"outcome\":\"${t.outcome.name}\",\"attempt\":${t.attempt ?: "null"},\"durationMs\":${t.durationMillis ?: "null"},\"detail\":\"${escapeJson(t.detail)}\"}")
        if (idx < recentTasks.lastIndex) append(",")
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

@EkamExperimentalApi
object EkamInspectorRegistry {
  private val lock = Any()
  private val handleStacks = LinkedHashMap<String, MutableList<InspectableStoreHandle>>()
  private val _stores = MutableStateFlow<Map<String, InspectableStoreHandle>>(emptyMap())

  val stores: StateFlow<Map<String, InspectableStoreHandle>> = _stores.asStateFlow()

  fun register(handle: InspectableStoreHandle) {
    synchronized(lock) {
      val stack = handleStacks.getOrPut(handle.storeName) { mutableListOf() }
      stack.removeAll { it === handle }
      stack.add(handle)
      publishSnapshotLocked()
    }
  }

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

  fun unregister(storeName: String) {
    synchronized(lock) {
      handleStacks.remove(storeName)
      publishSnapshotLocked()
    }
  }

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

  override fun onStoreCreated(storeName: String, storeId: String, initialState: Any) {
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

  override fun onTaskEvent(event: TaskTraceEvent) {
    observers[event.storeId]?.onTaskEvent(event)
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

  fun observerFor(storeId: String): TimeTravelObserver? = observers[storeId]
}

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

  override fun onStoreCreated(storeName: String, initialState: Any) =
    notifyEach { it.onStoreCreated(storeName, initialState) }
  override fun onStoreCreated(storeName: String, storeId: String, initialState: Any) =
    notifyEach { it.onStoreCreated(storeName, storeId, initialState) }
  override fun onStoreClosed(storeName: String) = notifyEach { it.onStoreClosed(storeName) }
  override fun onStoreClosed(storeName: String, storeId: String) =
    notifyEach { it.onStoreClosed(storeName, storeId) }
  override fun onActionReceived(storeName: String, action: Any) =
    notifyEach { it.onActionReceived(storeName, action) }
  override fun onActionReceived(storeName: String, storeId: String, action: Any) =
    notifyEach { it.onActionReceived(storeName, storeId, action) }
  override fun onTransitionCommitted(event: TransitionCommittedEvent) =
    notifyEach { it.onTransitionCommitted(event) }
  override fun onTransition(entry: TraceEntry) = notifyEach { it.onTransition(entry) }
  override fun onTaskEvent(event: TaskTraceEvent) = notifyEach { it.onTaskEvent(event) }
  override fun onTaskFailure(storeName: String, taskId: String, taskName: String, throwable: Throwable) =
    notifyEach { it.onTaskFailure(storeName, taskId, taskName, throwable) }
  override fun onObserveError(storeName: String, sourceName: String, throwable: Throwable) =
    notifyEach { it.onObserveError(storeName, sourceName, throwable) }
  override fun onStatePersistenceError(storeName: String, throwable: Throwable) =
    notifyEach { it.onStatePersistenceError(storeName, throwable) }
  override fun onEventDropped(storeName: String, event: Any) =
    notifyEach { it.onEventDropped(storeName, event) }
  override fun onStrictModeWarning(warning: StrictModeWarning) =
    notifyEach { it.onStrictModeWarning(warning) }
}
