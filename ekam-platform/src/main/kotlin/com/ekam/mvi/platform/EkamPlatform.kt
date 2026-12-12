package com.ekam.mvi.platform

import android.content.Context
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.SystemEkamClock

/**
 * Unified, immutable registry holding all 15 pluggable Ekam Platform ports.
 * Swap any vendor library in a single `EkamPlatform.build(context) { ... }` block without
 * ever modifying feature stores or Compose UI screens (ADR-007).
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
  /** Returns standard cross-cutting [StoreObserver]s wired automatically into feature stores. */
  fun defaultObservers(): List<StoreObserver> = listOf(
    AnalyticsStoreObserver(analytics),
    CrashBreadcrumbObserver(crashReporter),
    PerformanceStoreObserver(performanceTracer),
  )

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
      val realOkHttp = OkHttpEkamClient(
        interceptors = listOf(authInterceptor),
        performanceTracer = resolvedPerf,
      )
      val demoClient = LocalDemoEkamHttpClient(
        realClient = realOkHttp,
        interceptors = listOf(authInterceptor),
        connectivity = resolvedConnectivity,
        performanceTracer = resolvedPerf,
      )
      val resolvedHttp = httpClient ?: demoClient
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
    fun default(context: Context): EkamPlatform = Builder(context).build()

    fun build(context: Context, configure: Builder.() -> Unit): EkamPlatform =
      Builder(context).apply(configure).build()
  }
}
