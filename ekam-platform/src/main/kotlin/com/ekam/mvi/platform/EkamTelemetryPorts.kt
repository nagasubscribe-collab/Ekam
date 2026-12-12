package com.ekam.mvi.platform

import android.os.Trace
import android.util.Log
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.TraceEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// ---------------------------------------------------------------------------
// Port 1: Analytics (Swappable for Firebase Analytics, Mixpanel, Amplitude, PostHog)
// ---------------------------------------------------------------------------

data class AnalyticsEvent(
  val name: String,
  val params: Map<String, Any> = emptyMap(),
  val timestampMs: Long = System.currentTimeMillis(),
)

/** Implement on intents that should automatically emit analytics events via [AnalyticsStoreObserver]. */
interface TrackableIntent : EkamIntent {
  fun toAnalyticsEvent(): AnalyticsEvent
}

interface EkamAnalytics {
  val recentEvents: StateFlow<List<AnalyticsEvent>>
  fun trackEvent(event: AnalyticsEvent)
  fun trackScreen(screenName: String, params: Map<String, Any> = emptyMap())
  fun setUserProperty(key: String, value: String?)
}

class DefaultEkamAnalytics(
  private val clock: EkamClock = SystemEkamClock,
  private val maxBuffered: Int = 100,
) : EkamAnalytics {
  private val _events = MutableStateFlow<List<AnalyticsEvent>>(emptyList())
  override val recentEvents: StateFlow<List<AnalyticsEvent>> = _events.asStateFlow()

  private val userProps = mutableMapOf<String, String?>()

  override fun trackEvent(event: AnalyticsEvent) {
    val stamped = event.copy(timestampMs = clock.nowEpochMillis())
    _events.update { (it + stamped).takeLast(maxBuffered) }
    runCatching { Log.d("EkamAnalytics", "event=${stamped.name} params=${stamped.params}") }
  }

  override fun trackScreen(screenName: String, params: Map<String, Any>) {
    trackEvent(AnalyticsEvent(name = "screen_view", params = params + ("screen" to screenName)))
  }

  override fun setUserProperty(key: String, value: String?) {
    userProps[key] = value
  }
}

class AnalyticsStoreObserver(
  private val analytics: EkamAnalytics,
) : StoreObserver {
  override fun onIntentReceived(storeName: String, intent: EkamIntent) {
    if (intent is TrackableIntent) {
      val event = intent.toAnalyticsEvent()
      analytics.trackEvent(event.copy(params = event.params + ("store" to storeName)))
    }
  }
}

// ---------------------------------------------------------------------------
// Port 2: Crash Monitoring (Swappable for Crashlytics, Sentry, Bugsnag, Datadog)
// ---------------------------------------------------------------------------

data class CrashBreadcrumb(
  val timestampMs: Long,
  val category: String,
  val message: String,
  val data: Map<String, String> = emptyMap(),
)

data class CrashRecord(
  val timestampMs: Long,
  val exceptionType: String,
  val message: String,
  val metadata: Map<String, String>,
  val breadcrumbs: List<CrashBreadcrumb>,
)

interface EkamCrashReporter {
  val recentBreadcrumbs: StateFlow<List<CrashBreadcrumb>>
  val recentCrashes: StateFlow<List<CrashRecord>>
  fun leaveBreadcrumb(message: String, category: String = "mvi", data: Map<String, String> = emptyMap())
  fun recordException(throwable: Throwable, metadata: Map<String, String> = emptyMap())
  fun setCustomKey(key: String, value: String)
  fun setUserId(userId: String?)
}

class DefaultCrashReporter(
  private val clock: EkamClock = SystemEkamClock,
  private val maxBreadcrumbs: Int = 40,
) : EkamCrashReporter {
  private val _breadcrumbs = MutableStateFlow<List<CrashBreadcrumb>>(emptyList())
  override val recentBreadcrumbs: StateFlow<List<CrashBreadcrumb>> = _breadcrumbs.asStateFlow()

  private val _crashes = MutableStateFlow<List<CrashRecord>>(emptyList())
  override val recentCrashes: StateFlow<List<CrashRecord>> = _crashes.asStateFlow()

  private val customKeys = mutableMapOf<String, String>()
  private var userId: String? = null

  override fun leaveBreadcrumb(message: String, category: String, data: Map<String, String>) {
    val crumb = CrashBreadcrumb(clock.nowEpochMillis(), category, message, data)
    _breadcrumbs.update { (it + crumb).takeLast(maxBreadcrumbs) }
  }

  override fun recordException(throwable: Throwable, metadata: Map<String, String>) {
    val allMeta = customKeys.toMap() + metadata + listOfNotNull(userId?.let { "userId" to it })
    val record = CrashRecord(
      timestampMs = clock.nowEpochMillis(),
      exceptionType = throwable::class.simpleName ?: "Throwable",
      message = throwable.message ?: "Unhandled exception",
      metadata = allMeta,
      breadcrumbs = _breadcrumbs.value.takeLast(12),
    )
    _crashes.update { (it + record).takeLast(30) }
    runCatching { Log.e("EkamCrashReporter", "Recorded ${record.exceptionType}: ${record.message}", throwable) }
  }

  override fun setCustomKey(key: String, value: String) {
    customKeys[key] = value
  }

  override fun setUserId(userId: String?) {
    this.userId = userId
  }
}

class CrashBreadcrumbObserver(
  private val crashReporter: EkamCrashReporter,
) : StoreObserver {
  override fun onIntentReceived(storeName: String, intent: EkamIntent) {
    crashReporter.leaveBreadcrumb(
      message = intent.toString().take(120),
      category = "intent:$storeName",
    )
  }

  override fun onUnhandledError(storeName: String, command: EkamCommand, throwable: Throwable) {
    crashReporter.recordException(
      throwable = throwable,
      metadata = mapOf(
        "store" to storeName,
        "command" to (command::class.simpleName ?: "UnknownCommand"),
        "policy" to command.concurrencyPolicy.name,
      ),
    )
  }
}

// ---------------------------------------------------------------------------
// Port 3: Structured Logging (Swappable for Timber, Datadog Logs, File Sink)
// ---------------------------------------------------------------------------

enum class LogLevel { Verbose, Debug, Info, Warn, Error }

data class LogEntry(
  val timestampMs: Long,
  val level: LogLevel,
  val tag: String,
  val message: String,
  val errorMessage: String? = null,
)

fun interface LogSink {
  fun write(entry: LogEntry)
}

interface EkamLogger {
  val recentLogs: StateFlow<List<LogEntry>>
  fun log(level: LogLevel, tag: String, message: String, throwable: Throwable? = null)
  fun d(tag: String, message: String) = log(LogLevel.Debug, tag, message)
  fun i(tag: String, message: String) = log(LogLevel.Info, tag, message)
  fun w(tag: String, message: String, throwable: Throwable? = null) = log(LogLevel.Warn, tag, message, throwable)
  fun e(tag: String, message: String, throwable: Throwable? = null) = log(LogLevel.Error, tag, message, throwable)
}

class DefaultEkamLogger(
  private val clock: EkamClock = SystemEkamClock,
  private val crashReporter: EkamCrashReporter? = null,
  private val extraSinks: List<LogSink> = emptyList(),
  private val maxEntries: Int = 120,
) : EkamLogger {
  private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
  override val recentLogs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

  override fun log(level: LogLevel, tag: String, message: String, throwable: Throwable?) {
    val entry = LogEntry(
      timestampMs = clock.nowEpochMillis(),
      level = level,
      tag = tag,
      message = message,
      errorMessage = throwable?.message,
    )
    _logs.update { (it + entry).takeLast(maxEntries) }
    runCatching {
      when (level) {
        LogLevel.Verbose -> Log.v(tag, message, throwable)
        LogLevel.Debug -> Log.d(tag, message, throwable)
        LogLevel.Info -> Log.i(tag, message, throwable)
        LogLevel.Warn -> Log.w(tag, message, throwable)
        LogLevel.Error -> Log.e(tag, message, throwable)
      }
    }
    if (level == LogLevel.Warn || level == LogLevel.Error) {
      crashReporter?.leaveBreadcrumb("[$tag] $message", category = "log:${level.name.lowercase()}")
    }
    extraSinks.forEach { it.write(entry) }
  }
}

// ---------------------------------------------------------------------------
// Port 4: Performance Monitoring (Swappable for Firebase Perf, Sentry Perf, Datadog RUM)
// ---------------------------------------------------------------------------

data class PerformanceSpan(
  val name: String,
  val durationMicros: Long,
  val timestampMs: Long,
  val attributes: Map<String, String> = emptyMap(),
)

interface EkamTrace {
  fun putAttribute(key: String, value: String)
  fun stop()
}

interface EkamPerformanceTracer {
  val recentSpans: StateFlow<List<PerformanceSpan>>
  fun startTrace(name: String, attributes: Map<String, String> = emptyMap()): EkamTrace
  fun recordSpan(name: String, durationMicros: Long, attributes: Map<String, String> = emptyMap())
}

inline fun <T> EkamPerformanceTracer.measure(
  name: String,
  attributes: Map<String, String> = emptyMap(),
  block: () -> T,
): T {
  val trace = startTrace(name, attributes)
  return try {
    block()
  } finally {
    trace.stop()
  }
}

class AndroidPerfettoTracer(
  private val clock: EkamClock = SystemEkamClock,
  private val maxSpans: Int = 80,
) : EkamPerformanceTracer {
  private val _spans = MutableStateFlow<List<PerformanceSpan>>(emptyList())
  override val recentSpans: StateFlow<List<PerformanceSpan>> = _spans.asStateFlow()

  override fun startTrace(name: String, attributes: Map<String, String>): EkamTrace {
    val startNanos = System.nanoTime()
    val attrs = attributes.toMutableMap()
    runCatching { Trace.beginSection(name.take(120)) }
    return object : EkamTrace {
      private var stopped = false
      override fun putAttribute(key: String, value: String) {
        attrs[key] = value
      }
      override fun stop() {
        if (stopped) return
        stopped = true
        runCatching { Trace.endSection() }
        val durationMicros = (System.nanoTime() - startNanos) / 1_000L
        recordSpan(name, durationMicros, attrs)
      }
    }
  }

  override fun recordSpan(name: String, durationMicros: Long, attributes: Map<String, String>) {
    val span = PerformanceSpan(
      name = name,
      durationMicros = durationMicros,
      timestampMs = clock.nowEpochMillis(),
      attributes = attributes,
    )
    _spans.update { (it + span).takeLast(maxSpans) }
  }
}

class PerformanceStoreObserver(
  private val tracer: EkamPerformanceTracer,
) : StoreObserver {
  override fun onTransition(entry: TraceEntry) {
    tracer.recordSpan(
      name = "reducer:${entry.storeName}",
      durationMicros = entry.reducerDurationMicros,
      attributes = mapOf("intent" to entry.intentSummary.take(40)),
    )
  }
}
