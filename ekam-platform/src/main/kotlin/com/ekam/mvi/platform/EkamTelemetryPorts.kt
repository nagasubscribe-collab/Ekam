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

/**
 * Structured analytics event emitted via [EkamAnalytics] or automatically from [TrackableIntent]s.
 *
 * @property name Canonical snake_case event name (e.g., `"checkout_submitted"`, `"experiment_exposure"`).
 * @property params Key-value event attributes forwarded to the configured analytics backend.
 * @property timestampMs Epoch timestamp in milliseconds stamped by [EkamClock].
 */
data class AnalyticsEvent(
  val name: String,
  val params: Map<String, Any> = emptyMap(),
  val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Opt-in contract implemented on [EkamIntent]s that should automatically track analytics events
 * whenever dispatched to an [com.ekam.mvi.core.EkamStore] wired with [AnalyticsStoreObserver].
 */
interface TrackableIntent : EkamIntent {
  /** Converts this intent into the [AnalyticsEvent] sent to [EkamAnalytics]. */
  fun toAnalyticsEvent(): AnalyticsEvent
}

/**
 * Pluggable Analytics port (Port 1). Swap the default [DefaultEkamAnalytics] for Firebase Analytics,
 * Amplitude, Mixpanel, or PostHog inside [EkamPlatform.build].
 */
interface EkamAnalytics {
  /** Recent in-memory event ring buffer surfaced inside Ekam's live Inspector. */
  val recentEvents: StateFlow<List<AnalyticsEvent>>

  /** Records a structured analytics [event]. */
  fun trackEvent(event: AnalyticsEvent)

  /** Records a screen-view event with optional [params]. */
  fun trackScreen(screenName: String, params: Map<String, Any> = emptyMap())

  /** Sets or clears (`value = null`) a persistent user attribute. */
  fun setUserProperty(key: String, value: String?)
}

/**
 * Default in-memory + Logcat [EkamAnalytics] implementation retaining up to [maxBuffered] events
 * for live inspection and unit tests.
 */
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

/**
 * [StoreObserver] automatically forwarding any [TrackableIntent] received by a store into [analytics].
 */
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

/** Diagnostic breadcrumb attached to subsequent [CrashRecord]s. */
data class CrashBreadcrumb(
  val timestampMs: Long,
  val category: String,
  val message: String,
  val data: Map<String, String> = emptyMap(),
)

/** Recorded non-fatal or unhandled exception snapshot enriched with metadata and trailing [breadcrumbs]. */
data class CrashRecord(
  val timestampMs: Long,
  val exceptionType: String,
  val message: String,
  val metadata: Map<String, String>,
  val breadcrumbs: List<CrashBreadcrumb>,
)

/**
 * Pluggable Crash Reporting port (Port 2). Swap [DefaultCrashReporter] for Firebase Crashlytics,
 * Sentry, Bugsnag, or Datadog Error Tracking in [EkamPlatform.build].
 */
interface EkamCrashReporter {
  /** Ring buffer of recent [CrashBreadcrumb]s displayed in the Inspector. */
  val recentBreadcrumbs: StateFlow<List<CrashBreadcrumb>>

  /** Ring buffer of recent [CrashRecord]s displayed in the Inspector. */
  val recentCrashes: StateFlow<List<CrashRecord>>

  /** Records a contextual breadcrumb trail entry for subsequent crash reports. */
  fun leaveBreadcrumb(message: String, category: String = "mvi", data: Map<String, String> = emptyMap())

  /** Records a non-fatal [throwable] enriched with [metadata]. */
  fun recordException(throwable: Throwable, metadata: Map<String, String> = emptyMap())

  /** Attaches a persistent diagnostic key/value pair to crash reports. */
  fun setCustomKey(key: String, value: String)

  /** Associates or clears (`null`) the current user identifier on crash reports. */
  fun setUserId(userId: String?)
}

/** Default in-memory + Logcat [EkamCrashReporter] retaining bounded breadcrumbs and crash records. */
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

/**
 * [StoreObserver] automatically logging every dispatched intent as a crash breadcrumb and reporting
 * unhandled [EkamCommand] failures to [crashReporter].
 */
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

  override fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) {
    crashReporter.recordException(
      throwable = throwable,
      metadata = mapOf(
        "store" to storeName,
        "event_source" to sourceName,
      ),
    )
  }
}

// ---------------------------------------------------------------------------
// Port 3: Structured Logging (Swappable for Timber, Datadog Logs, File Sink)
// ---------------------------------------------------------------------------

/** Log severity levels supported by [EkamLogger]. */
enum class LogLevel { Verbose, Debug, Info, Warn, Error }

/** Immutable structured log entry stored by [DefaultEkamLogger] and forwarded to [LogSink]s. */
data class LogEntry(
  val timestampMs: Long,
  val level: LogLevel,
  val tag: String,
  val message: String,
  val errorMessage: String? = null,
)

/** Pluggable secondary log consumer (e.g., Timber, file rotation, remote log shipper). */
fun interface LogSink {
  /** Processes a newly emitted [LogEntry]. */
  fun write(entry: LogEntry)
}

/**
 * Pluggable Structured Logging port (Port 3). Swap for Timber, Kermit, or attach [LogSink]s.
 */
interface EkamLogger {
  /** Ring buffer of recent [LogEntry] records visible inside the live Inspector. */
  val recentLogs: StateFlow<List<LogEntry>>

  /** Emits a structured log message at [level]. */
  fun log(level: LogLevel, tag: String, message: String, throwable: Throwable? = null)

  /** Logs a [LogLevel.Debug] message. */
  fun d(tag: String, message: String) = log(LogLevel.Debug, tag, message)

  /** Logs a [LogLevel.Info] message. */
  fun i(tag: String, message: String) = log(LogLevel.Info, tag, message)

  /** Logs a [LogLevel.Warn] message with an optional [throwable]. */
  fun w(tag: String, message: String, throwable: Throwable? = null) = log(LogLevel.Warn, tag, message, throwable)

  /** Logs a [LogLevel.Error] message with an optional [throwable]. */
  fun e(tag: String, message: String, throwable: Throwable? = null) = log(LogLevel.Error, tag, message, throwable)
}

/**
 * Default [EkamLogger] writing to an in-memory Inspector buffer, Android Logcat, optional
 * [crashReporter] breadcrumbs for warnings/errors, and any configured [extraSinks].
 */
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

/** Measured performance trace span stored by [EkamPerformanceTracer]. */
data class PerformanceSpan(
  val name: String,
  val durationMicros: Long,
  val timestampMs: Long,
  val attributes: Map<String, String> = emptyMap(),
)

/** Active trace handle returned by [EkamPerformanceTracer.startTrace] and closed via [stop]. */
interface EkamTrace {
  /** Attaches a key/value attribute to this active span. */
  fun putAttribute(key: String, value: String)

  /** Stops the span and commits its measured duration. */
  fun stop()
}

/**
 * Pluggable Performance Tracing port (Port 4). Swap [AndroidPerfettoTracer] for Firebase
 * Performance, Sentry Performance, or Datadog RUM in [EkamPlatform.build].
 */
interface EkamPerformanceTracer {
  /** Ring buffer of recently completed [PerformanceSpan]s rendered inside the Inspector. */
  val recentSpans: StateFlow<List<PerformanceSpan>>

  /** Starts a named trace section and returns an [EkamTrace] handle to stop upon completion. */
  fun startTrace(name: String, attributes: Map<String, String> = emptyMap()): EkamTrace

  /** Directly records a pre-measured span duration in microseconds. */
  fun recordSpan(name: String, durationMicros: Long, attributes: Map<String, String> = emptyMap())
}

/**
 * Executes [block] wrapped inside an [EkamPerformanceTracer.startTrace] / [EkamTrace.stop] span.
 *
 * @param name Span name.
 * @param attributes Optional diagnostic span attributes.
 * @param block Work to measure.
 * @return Result returned by [block].
 */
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

/** Default [EkamPerformanceTracer] emitting Android `Trace` (Perfetto) sections and Inspector spans. */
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

/** [StoreObserver] recording every store's synchronous reducer duration into [tracer]. */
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
