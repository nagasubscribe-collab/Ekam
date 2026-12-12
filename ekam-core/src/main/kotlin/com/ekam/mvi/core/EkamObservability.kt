package com.ekam.mvi.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.reflect.KProperty1

enum class CommandOutcome {
  Scheduled,
  Executed,
  CancelledByLatest,
  DroppedWhileBusy,
  Retried,
  Failed,
}

data class StateDiffField(
  val field: String,
  val before: String,
  val after: String,
)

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
)

data class CommandTraceEvent(
  val storeName: String,
  val timestampMs: Long,
  val commandName: String,
  val policy: ConcurrencyPolicy,
  val key: String,
  val outcome: CommandOutcome,
  val detail: String = "",
)

data class StrictModeWarning(
  val storeName: String,
  val timestampMs: Long,
  val message: String,
  val fixHint: String,
)

/**
 * Read-only observer hook for cross-cutting concerns (Time-Travel, Analytics, Crash Breadcrumbs,
 * Performance Tracing, StrictMode validation) without polluting pure reducers.
 */
interface StoreObserver {
  fun onIntentReceived(storeName: String, intent: EkamIntent) {}
  fun onTransition(entry: TraceEntry) {}
  fun onCommandEvent(event: CommandTraceEvent) {}
  fun onUnhandledError(storeName: String, command: EkamCommand, throwable: Throwable) {}
  fun onStrictModeWarning(warning: StrictModeWarning) {}
}

/**
 * Extracts readable key=value fields from Kotlin data class toString() without kotlin-reflect.
 */
object StateDiffCalculator {
  fun parseFields(state: EkamState): Map<String, String> {
    val raw = state.toString()
    val start = raw.indexOf('(')
    val end = raw.lastIndexOf(')')
    if (start == -1 || end <= start) return mapOf("value" to raw)
    val body = raw.substring(start + 1, end)
    val result = LinkedHashMap<String, String>()
    var depth = 0
    val token = StringBuilder()
    for (ch in body) {
      when (ch) {
        '(', '[', '{' -> {
          depth++
          token.append(ch)
        }
        ')', ']', '}' -> {
          depth = (depth - 1).coerceAtLeast(0)
          token.append(ch)
        }
        ',' -> {
          if (depth == 0) {
            recordPair(token.toString(), result)
            token.clear()
          } else {
            token.append(ch)
          }
        }
        else -> token.append(ch)
      }
    }
    if (token.isNotEmpty()) recordPair(token.toString(), result)
    return result
  }

  private fun recordPair(entry: String, target: MutableMap<String, String>) {
    val idx = entry.indexOf('=')
    if (idx > 0) {
      val key = entry.substring(0, idx).trim()
      val value = entry.substring(idx + 1).trim()
      target[key] = value
    }
  }

  fun diff(previous: EkamState, next: EkamState): List<StateDiffField> {
    if (previous == next) return emptyList()
    val prevFields = parseFields(previous)
    val nextFields = parseFields(next)
    val allKeys = (prevFields.keys + nextFields.keys).distinct()
    return allKeys.mapNotNull { key ->
      val before = prevFields[key] ?: "<none>"
      val after = nextFields[key] ?: "<none>"
      if (before != after) StateDiffField(field = key, before = before, after = after) else null
    }
  }
}

/**
 * Debug-mode guardrail checking state immutability and reducer responsiveness.
 */
class StrictModeValidator(
  private val enabled: Boolean = true,
  private val slowReducerThresholdMicros: Long = 16_000L,
  private val clock: EkamClock = SystemEkamClock,
  private val onWarning: (StrictModeWarning) -> Unit = {},
) : StoreObserver {

  private val _warnings = MutableStateFlow<List<StrictModeWarning>>(emptyList())
  val warnings: StateFlow<List<StrictModeWarning>> = _warnings.asStateFlow()

  fun inspectState(storeName: String, state: EkamState): List<StrictModeWarning> {
    if (!enabled) return emptyList()
    val found = mutableListOf<StrictModeWarning>()
    val fields = runCatching { state::class.java.declaredFields }.getOrDefault(emptyArray())
    for (field in fields) {
      runCatching {
        field.isAccessible = true
        val value = field.get(state) ?: return@runCatching
        val cls = value::class.java.name
        val isSuspiciousMutable =
          cls.startsWith("java.util.ArrayList") && field.type.name.contains("Mutable") ||
            value is MutableCollection<*> && isMutableArrayOrSetExposed(field.type) ||
            value is MutableMap<*, *> && isMutableMapExposed(field.type)
        if (isSuspiciousMutable) {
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
 * Bounded ring-buffer Time-Travel Observer with AI-ready JSON trace export.
 */
@EkamExperimentalApi
class TimeTravelObserver(
  val storeName: String,
  private val maxEntries: Int = 100,
) : StoreObserver {

  private val _entries = MutableStateFlow<List<TraceEntry>>(emptyList())
  val entries: StateFlow<List<TraceEntry>> = _entries.asStateFlow()

  private val _commandEvents = MutableStateFlow<List<CommandTraceEvent>>(emptyList())
  val commandEvents: StateFlow<List<CommandTraceEvent>> = _commandEvents.asStateFlow()

  private val _warnings = MutableStateFlow<List<StrictModeWarning>>(emptyList())
  val warnings: StateFlow<List<StrictModeWarning>> = _warnings.asStateFlow()

  private var nextIndex = 0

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

  fun clear() {
    val head = _entries.value.lastOrNull()
    _entries.value = if (head != null) listOf(head.copy(index = 0)) else emptyList()
    nextIndex = _entries.value.size
    _commandEvents.value = emptyList()
  }

  /**
   * Produces a compact, self-contained JSON report tailored for pasting into an LLM
   * to diagnose state bugs, concurrency races, or unexpected side effects.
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
        append("    {\"command\":\"${escapeJson(c.commandName)}\",\"policy\":\"${c.policy.name}\",\"key\":\"${escapeJson(c.key)}\",\"outcome\":\"${c.outcome.name}\"}")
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

  private fun escapeJson(value: String): String =
    value.replace("\\", "\\\\")
      .replace("\"", "\\\"")
      .replace("\n", "\\n")
      .replace("\r", "")
      .take(240)
}

/** Handle exposed by active stores to the live Inspector overlay. */
@EkamExperimentalApi
data class InspectableStoreHandle(
  val storeName: String,
  val observer: TimeTravelObserver,
  val isTimeTraveling: StateFlow<Boolean>,
  val activeCursorIndex: StateFlow<Int?>,
  val timeTravelTo: (Int) -> Unit,
  val resumeLive: () -> Unit,
)

/** Global debug registry allowing the Live Inspector & Trace Pill to observe active Ekam stores. */
@EkamExperimentalApi
object EkamInspectorRegistry {
  private val _stores = MutableStateFlow<Map<String, InspectableStoreHandle>>(emptyMap())
  val stores: StateFlow<Map<String, InspectableStoreHandle>> = _stores.asStateFlow()

  fun register(handle: InspectableStoreHandle) {
    _stores.update { it + (handle.storeName to handle) }
  }

  fun unregister(storeName: String) {
    _stores.update { it - storeName }
  }

  fun clear() {
    _stores.value = emptyMap()
  }
}
