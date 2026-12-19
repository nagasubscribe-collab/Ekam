package com.ekam.mvi.testing

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.DefaultCrashReporter
import com.ekam.mvi.platform.DefaultEkamAnalytics
import com.ekam.mvi.platform.DefaultEkamExperiments
import com.ekam.mvi.platform.DefaultEkamLogger
import com.ekam.mvi.platform.DefaultFeatureFlags
import com.ekam.mvi.platform.DefaultSessionProvider
import com.ekam.mvi.platform.DefaultSimulatedAppUpdater
import com.ekam.mvi.platform.DefaultThrottledAppReviewer
import com.ekam.mvi.platform.EkamConnectivity
import com.ekam.mvi.platform.EkamHttpClient
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamHttpResponse
import com.ekam.mvi.platform.EkamPerformanceTracer
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamRoute
import com.ekam.mvi.platform.EkamTrace
import com.ekam.mvi.platform.EkamWorkRecord
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.EkamWorkScheduler
import com.ekam.mvi.platform.EkamWorkState
import com.ekam.mvi.platform.InMemoryKeyValueStore
import com.ekam.mvi.platform.LocalDemoEkamHttpClient
import com.ekam.mvi.platform.LocalOnDeviceNlpAi
import com.ekam.mvi.platform.NetworkTransport
import com.ekam.mvi.platform.PerformanceSpan
import com.ekam.mvi.platform.AuthHeaderNetworkInterceptor
import com.ekam.mvi.platform.EkamNavigator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher

/**
 * Deterministic in-memory [EkamConnectivity] fake for JVM unit and Robolectric tests.
 *
 * Starts in [initial] state (online over Wi-Fi by default) and allows tests to toggle offline
 * simulation synchronously via [setSimulatedOffline].
 *
 * @param initial Initial connectivity state exposed by [status].
 */
class FakeConnectivity(
  initial: ConnectivityStatus = ConnectivityStatus.Online(NetworkTransport.Wifi, false),
) : EkamConnectivity {
  private val _status = MutableStateFlow(initial)
  override val status: StateFlow<ConnectivityStatus> = _status.asStateFlow()

  private val _simOffline = MutableStateFlow(initial is ConnectivityStatus.Offline)
  override val isSimulatedOffline: StateFlow<Boolean> = _simOffline.asStateFlow()

  override fun setSimulatedOffline(offline: Boolean) {
    _simOffline.value = offline
    _status.value = if (offline) ConnectivityStatus.Offline else ConnectivityStatus.Online(NetworkTransport.Wifi, false)
  }
}

/**
 * Pure JVM [EkamPerformanceTracer] fake that records deterministic [PerformanceSpan] entries
 * without calling Android `Trace.beginSection` APIs.
 *
 * Every [EkamTrace.stop] records a fixed `100L` microsecond span timestamped via [clock].
 *
 * @param clock Deterministic clock used to timestamp recorded spans.
 */
class FakePerformanceTracer(private val clock: EkamClock) : EkamPerformanceTracer {
  private val _spans = MutableStateFlow<List<PerformanceSpan>>(emptyList())
  override val recentSpans: StateFlow<List<PerformanceSpan>> = _spans.asStateFlow()

  override fun startTrace(name: String, attributes: Map<String, String>): EkamTrace {
    return object : EkamTrace {
      private val attrs = attributes.toMutableMap()
      override fun putAttribute(key: String, value: String) { attrs[key] = value }
      override fun stop() { recordSpan(name, 100L, attrs) }
    }
  }

  override fun recordSpan(name: String, durationMicros: Long, attributes: Map<String, String>) {
    _spans.update { it + PerformanceSpan(name, durationMicros, clock.nowEpochMillis(), attributes) }
  }
}

/**
 * Pure JVM [EkamWorkScheduler] fake that immediately marks enqueued jobs as
 * [EkamWorkState.Succeeded] and supports state observation and cancellation without Android WorkManager.
 *
 * @param clock Deterministic clock used to timestamp job updates.
 */
class FakeWorkScheduler(private val clock: EkamClock) : EkamWorkScheduler {
  private val _jobs = MutableStateFlow<List<EkamWorkRecord>>(emptyList())
  override val jobs: StateFlow<List<EkamWorkRecord>> = _jobs.asStateFlow()

  override fun enqueueUnique(request: EkamWorkRequest) {
    _jobs.update {
      it + EkamWorkRecord(
        uniqueName = request.uniqueName,
        taskType = request.taskType,
        payloadSummary = request.payload.toString(),
        state = EkamWorkState.Succeeded,
        updatedAtMs = clock.nowEpochMillis(),
      )
    }
  }

  override fun observeJobState(uniqueName: String): Flow<EkamWorkState?> =
    _jobs.map { list -> list.lastOrNull { it.uniqueName == uniqueName }?.state }

  override fun cancel(uniqueName: String) {
    _jobs.update { list -> list.map { if (it.uniqueName == uniqueName) it.copy(state = EkamWorkState.Cancelled) else it } }
  }
}

/**
 * Recording [EkamNavigator] test double that captures all visited routes, deep links, and back
 * stack pop counts for straightforward assertions in unit tests.
 *
 * @property navigatedRoutes Ordered log of route strings and deep-link URIs passed to this navigator.
 * @property popCount Total number of times [popBackStack] was invoked.
 */
class RecordingNavigator : EkamNavigator {
  val navigatedRoutes = mutableListOf<String>()
  var popCount = 0

  override fun navigate(route: EkamRoute, popUpToRoute: String?, inclusive: Boolean) {
    navigatedRoutes += route.route
  }

  override fun popBackStack(): Boolean {
    popCount++
    return true
  }

  override fun openDeepLink(uri: String): Boolean {
    navigatedRoutes += uri
    return true
  }
}

/**
 * Factory creating a complete 15-port [EkamPlatform] backed by pure deterministic fakes.
 *
 * Requires zero Android `Context` or instrumentation, enabling sub-millisecond JVM unit tests for
 * any feature store or platform integration.
 */
object FakeEkamPlatform {
  /**
   * Builds a fully wired test [EkamPlatform] instance.
   *
   * @param clock Deterministic [TestClock] shared by telemetry, reviewer, and scheduler fakes.
   * @param dispatchers Coroutine dispatcher bundle (defaults to [TestEkamDispatchers] with [StandardTestDispatcher]).
   * @param httpHandler Customizable stub responder backing the underlying [EkamHttpClient].
   * @return A ready-to-use [EkamPlatform] container for tests.
   */
  fun create(
    clock: TestClock = TestClock(),
    dispatchers: EkamDispatchers = TestEkamDispatchers(StandardTestDispatcher()),
    initialFlags: Map<String, Boolean> = mapOf(
      "roastops_ai_barista_notes" to true,
      "roastops_express_roast_badge" to true,
    ),
    httpHandler: suspend (EkamHttpRequest) -> EkamResult<EkamHttpResponse> = {
      EkamResult.Success(EkamHttpResponse(200, """{"ok":true}""", latencyMs = 10L))
    },
  ): EkamPlatform {
    val analytics = DefaultEkamAnalytics(clock)
    val crash = DefaultCrashReporter(clock)
    val logger = DefaultEkamLogger(clock, crash)
    val perf = FakePerformanceTracer(clock)
    val kv = InMemoryKeyValueStore()
    val flags = DefaultFeatureFlags(initialFlags)
    val session = DefaultSessionProvider()
    val experiments = DefaultEkamExperiments(session, analytics)
    val connectivity = FakeConnectivity()
    val rawHttp = object : EkamHttpClient {
      override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> = httpHandler(request)
    }
    val demoHttp = LocalDemoEkamHttpClient(
      realClient = rawHttp,
      interceptors = listOf(AuthHeaderNetworkInterceptor(session)),
      connectivity = connectivity,
      performanceTracer = perf,
    )
    return EkamPlatform(
      clock = clock,
      dispatchers = dispatchers,
      analytics = analytics,
      crashReporter = crash,
      logger = logger,
      performanceTracer = perf,
      keyValueStore = kv,
      featureFlags = flags,
      sessionProvider = session,
      experiments = experiments,
      connectivity = connectivity,
      httpClient = demoHttp,
      demoHttpClient = demoHttp,
      appUpdater = DefaultSimulatedAppUpdater(),
      appReviewer = DefaultThrottledAppReviewer(kv, clock),
      workScheduler = FakeWorkScheduler(clock),
      onDeviceAi = LocalOnDeviceNlpAi(),
      navigator = RecordingNavigator(),
    )
  }
}
