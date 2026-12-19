package com.example.ekamweather.presentation

import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.platform.AnalyticsStoreObserver
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.CrashBreadcrumbObserver
import com.ekam.mvi.platform.DefaultCrashReporter
import com.ekam.mvi.platform.DefaultEkamAnalytics
import com.ekam.mvi.platform.DefaultEkamExperiments
import com.ekam.mvi.platform.DefaultEkamLogger
import com.ekam.mvi.platform.DefaultFeatureFlags
import com.ekam.mvi.platform.DefaultSessionProvider
import com.ekam.mvi.platform.DefaultSimulatedAppUpdater
import com.ekam.mvi.platform.DefaultThrottledAppReviewer
import com.ekam.mvi.platform.EkamConnectivity
import com.ekam.mvi.platform.EkamPerformanceTracer
import com.ekam.mvi.platform.EkamTrace
import com.ekam.mvi.platform.EkamWorkRecord
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.EkamWorkScheduler
import com.ekam.mvi.platform.EkamWorkState
import com.ekam.mvi.platform.InMemoryKeyValueStore
import com.ekam.mvi.platform.LocalOnDeviceNlpAi
import com.ekam.mvi.platform.NetworkTransport
import com.ekam.mvi.platform.PerformanceSpan
import com.ekam.mvi.platform.PerformanceStoreObserver
import com.ekam.mvi.testing.TestClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

private class FakeConnectivity : EkamConnectivity {
  private val _status = MutableStateFlow<ConnectivityStatus>(ConnectivityStatus.Online(NetworkTransport.Wifi))
  override val status: StateFlow<ConnectivityStatus> = _status.asStateFlow()
  private val _isSimulatedOffline = MutableStateFlow(false)
  override val isSimulatedOffline: StateFlow<Boolean> = _isSimulatedOffline.asStateFlow()

  override fun setSimulatedOffline(offline: Boolean) {
    _isSimulatedOffline.value = offline
    _status.value = if (offline) ConnectivityStatus.Offline else ConnectivityStatus.Online(NetworkTransport.Wifi)
  }
}

private class FakePerformanceTracer : EkamPerformanceTracer {
  override val recentSpans: StateFlow<List<PerformanceSpan>> = MutableStateFlow<List<PerformanceSpan>>(emptyList()).asStateFlow()

  override fun startTrace(name: String, attributes: Map<String, String>): EkamTrace = object : EkamTrace {
    override fun putAttribute(key: String, value: String) = Unit
    override fun stop() = Unit
  }

  override fun recordSpan(name: String, durationMicros: Long, attributes: Map<String, String>) = Unit
}

private class FakeWorkScheduler(private val clock: EkamClock) : EkamWorkScheduler {
  private val _jobs = MutableStateFlow<List<EkamWorkRecord>>(emptyList())
  override val jobs: StateFlow<List<EkamWorkRecord>> = _jobs.asStateFlow()

  override fun enqueueUnique(request: EkamWorkRequest) {
    val record = EkamWorkRecord(
      uniqueName = request.uniqueName,
      taskType = request.taskType,
      payloadSummary = request.payload.entries.joinToString { "${it.key}=${it.value}" },
      state = EkamWorkState.Enqueued,
      updatedAtMs = clock.nowEpochMillis(),
    )
    _jobs.update { current -> current.filterNot { it.uniqueName == request.uniqueName } + record }
  }

  override fun observeJobState(uniqueName: String): Flow<EkamWorkState?> =
    _jobs.map { list -> list.firstOrNull { it.uniqueName == uniqueName }?.state }

  override fun cancel(uniqueName: String) {
    _jobs.update { current ->
      current.map { if (it.uniqueName == uniqueName) it.copy(state = EkamWorkState.Cancelled) else it }
    }
  }
}

fun testWeatherPorts(
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  clock: EkamClock = TestClock(),
): WeatherPlatformPorts {
  val analytics = DefaultEkamAnalytics(clock)
  val crashReporter = DefaultCrashReporter(clock)
  val logger = DefaultEkamLogger(clock, crashReporter)
  val perf = FakePerformanceTracer()
  val kv = InMemoryKeyValueStore()
  val flags = DefaultFeatureFlags(
    mapOf(
      WeatherFlags.AiBriefing.key to true,
      WeatherFlags.FiveDayForecast.key to true,
    ),
  )
  val session = DefaultSessionProvider()
  val experiments = DefaultEkamExperiments(session, analytics)
  val connectivity = FakeConnectivity()
  val updater = DefaultSimulatedAppUpdater()
  val reviewer = DefaultThrottledAppReviewer(kv, clock, minActionsRequired = 2)
  val workScheduler = FakeWorkScheduler(clock)
  val onDeviceAi = LocalOnDeviceNlpAi()
  val runtime = EkamRuntime(
    dispatchers = dispatchers,
    clock = clock,
    observers = listOf(
      AnalyticsStoreObserver(analytics),
      CrashBreadcrumbObserver(crashReporter),
      PerformanceStoreObserver(perf),
    ),
  )
  return WeatherPlatformPorts(
    runtime = runtime,
    analytics = analytics,
    crashReporter = crashReporter,
    logger = logger,
    performanceTracer = perf,
    keyValueStore = kv,
    featureFlags = flags,
    sessionProvider = session,
    experiments = experiments,
    connectivity = connectivity,
    appUpdater = updater,
    appReviewer = reviewer,
    workScheduler = workScheduler,
    onDeviceAi = onDeviceAi,
  )
}
