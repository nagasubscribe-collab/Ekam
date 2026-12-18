package com.ekam.mvi.platform

import android.content.Context
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.SystemEkamClock

/** Applies the platform's middleware chain consistently to both default and custom HTTP ports. */
private class InterceptingEkamHttpClient(
  private val delegate: EkamHttpClient,
  private val interceptors: List<EkamNetworkInterceptor>,
) : EkamHttpClient {
  override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> =
    executeAt(0, request)

  private suspend fun executeAt(index: Int, request: EkamHttpRequest): EkamResult<EkamHttpResponse> =
    if (index < interceptors.size) {
      interceptors[index].intercept(request) { next -> executeAt(index + 1, next) }
    } else {
      delegate.execute(request)
    }
}


/**
 * Unified, immutable service registry holding all 15 pluggable Ekam Platform ports (ADR-007).
 *
 * Swap any vendor library (Firebase, LaunchDarkly, Statsig, Sentry, Ktor, Play Core, Gemini Nano)
 * in a single [EkamPlatform.build] block without modifying feature stores or Compose UI screens.
 *
 * @property clock Deterministic wall-clock abstraction shared across stores and telemetry.
 * @property dispatchers Injectable coroutine dispatcher bundle.
 * @property analytics Event and screen-view analytics port.
 * @property crashReporter Crash reporting and breadcrumb capture port.
 * @property logger Structured logging port with optional custom [LogSink] fan-out.
 * @property performanceTracer Frame, reducer, and network span tracing port.
 * @property keyValueStore Persistent key-value preference port (default: Jetpack DataStore).
 * @property featureFlags Typed boolean feature-flag evaluation & QA override port.
 * @property sessionProvider Authentication and stable A/B bucketing identity port.
 * @property experiments Typed A/B experimentation engine with deduplicated exposure tracking.
 * @property connectivity Reactive network connectivity monitor with offline simulation support.
 * @property httpClient HTTP client port supporting pluggable [EkamNetworkInterceptor]s.
 * @property demoHttpClient Reference to [LocalDemoEkamHttpClient] when using default demo routing, or `null` when a custom [httpClient] was supplied.
 * @property appUpdater Play-compliant In-App Updates port.
 * @property appReviewer Play-compliant throttled In-App Review port.
 * @property workScheduler Background synchronization port (default: Jetpack WorkManager).
 * @property onDeviceAi Private on-device AI inference & streaming port (default: [HybridOnDeviceAi]).
 * @property navigator Multi-module navigation & deep-link contract.
 */
data class EkamPlatform(
  val clock: EkamClock,
  val dispatchers: EkamDispatchers,
  val analytics: EkamAnalytics,
  val crashReporter: EkamCrashReporter,
  val logger: EkamLogger,
  val performanceTracer: EkamPerformanceTracer,
  val keyValueStore: EkamKeyValueStore,
  val featureFlags: EkamFeatureFlags,
  val sessionProvider: EkamSessionProvider,
  val experiments: EkamExperiments,
  val connectivity: EkamConnectivity,
  val httpClient: EkamHttpClient,
  val demoHttpClient: LocalDemoEkamHttpClient?,
  val appUpdater: EkamAppUpdater,
  val appReviewer: EkamAppReviewer,
  val workScheduler: EkamWorkScheduler,
  val onDeviceAi: EkamOnDeviceAi,
  val navigator: EkamNavigator,
) {
  /**
   * Returns Ekam's standard cross-cutting [StoreObserver] bundle ([AnalyticsStoreObserver],
   * [CrashBreadcrumbObserver], and [PerformanceStoreObserver]) wired into feature stores.
   */
  fun defaultObservers(): List<StoreObserver> = listOf(
    AnalyticsStoreObserver(analytics),
    CrashBreadcrumbObserver(crashReporter),
    PerformanceStoreObserver(performanceTracer),
  )

  /**
   * Mutable DSL builder constructing an immutable [EkamPlatform].
   *
   * Any port left `null` automatically receives its working local/Android default implementation.
   *
   * @param context Android [Context] (application context is retained internally).
   */
  class Builder(private val context: Context) {
    var clock: EkamClock = SystemEkamClock
    var dispatchers: EkamDispatchers = DefaultEkamDispatchers
    var analytics: EkamAnalytics? = null
    var crashReporter: EkamCrashReporter? = null
    var logger: EkamLogger? = null
    var performanceTracer: EkamPerformanceTracer? = null
    var keyValueStore: EkamKeyValueStore? = null
    var featureFlags: EkamFeatureFlags? = null
    var sessionProvider: EkamSessionProvider? = null
    var experiments: EkamExperiments? = null
    var connectivity: EkamConnectivity? = null
    var httpClient: EkamHttpClient? = null
    /** Additional middleware chained after the built-in session authorization interceptor. */
    var networkInterceptors: List<EkamNetworkInterceptor> = emptyList()
    var appUpdater: EkamAppUpdater? = null
    var appReviewer: EkamAppReviewer? = null
    var workScheduler: EkamWorkScheduler? = null
    var onDeviceAi: EkamOnDeviceAi? = null
    var navigator: EkamNavigator = NoOpEkamNavigator()

    fun build(): EkamPlatform {
      val resolvedAnalytics = analytics ?: DefaultEkamAnalytics(clock)
      val resolvedCrash = crashReporter ?: DefaultCrashReporter(clock)
      val resolvedLogger = logger ?: DefaultEkamLogger(clock, resolvedCrash)
      val resolvedPerf = performanceTracer ?: AndroidPerfettoTracer(clock)
      val resolvedKv = keyValueStore ?: DataStoreKeyValueStore(context)
      val resolvedFlags = featureFlags ?: DefaultFeatureFlags(
        initialValues = mapOf(
          "roastops_ai_barista_notes" to true,
          "roastops_express_roast_badge" to true,
        ),
      )
      val resolvedSession = sessionProvider ?: DefaultSessionProvider()
      val resolvedExperiments = experiments ?: DefaultEkamExperiments(resolvedSession, resolvedAnalytics)
      val resolvedConnectivity = connectivity ?: AndroidConnectivityMonitor(context)
      val authInterceptor = AuthHeaderNetworkInterceptor(resolvedSession)
      val resolvedInterceptors = listOf(authInterceptor) + networkInterceptors
      // LocalDemoEkamHttpClient is the outer middleware chain for both demo and real URLs.
      // Keep the delegated OkHttp client interceptor-free so real requests are not intercepted twice.
      val realOkHttp = OkHttpEkamClient(
        interceptors = emptyList(),
        performanceTracer = resolvedPerf,
      )
      val demoClient = LocalDemoEkamHttpClient(
        realClient = realOkHttp,
        interceptors = resolvedInterceptors,
        connectivity = resolvedConnectivity,
        performanceTracer = resolvedPerf,
      )
      val resolvedHttp = if (httpClient == null) demoClient else InterceptingEkamHttpClient(httpClient!!, resolvedInterceptors)
      val resolvedUpdater = appUpdater ?: DefaultSimulatedAppUpdater()
      val resolvedReviewer = appReviewer ?: DefaultThrottledAppReviewer(resolvedKv, clock)
      val resolvedWork = workScheduler ?: WorkManagerEkamScheduler(context, clock, resolvedLogger)
      val resolvedAi = onDeviceAi ?: HybridOnDeviceAi()

      return EkamPlatform(
        clock = clock,
        dispatchers = dispatchers,
        analytics = resolvedAnalytics,
        crashReporter = resolvedCrash,
        logger = resolvedLogger,
        performanceTracer = resolvedPerf,
        keyValueStore = resolvedKv,
        featureFlags = resolvedFlags,
        sessionProvider = resolvedSession,
        experiments = resolvedExperiments,
        connectivity = resolvedConnectivity,
        httpClient = resolvedHttp,
        demoHttpClient = if (httpClient == null) demoClient else null,
        appUpdater = resolvedUpdater,
        appReviewer = resolvedReviewer,
        workScheduler = resolvedWork,
        onDeviceAi = resolvedAi,
        navigator = navigator,
      )
    }
  }

  companion object {
    /** Creates an [EkamPlatform] using all 15 built-in default port implementations. */
    fun default(context: Context): EkamPlatform = Builder(context).build()

    /**
     * Creates an [EkamPlatform] applying custom vendor overrides inside [configure].
     *
     * @param context Android [Context] used for DataStore, ConnectivityManager, and WorkManager.
     * @param configure DSL block overriding any subset of the 15 ports.
     */
    fun build(context: Context, configure: Builder.() -> Unit): EkamPlatform =
      Builder(context).apply(configure).build()
  }
}
