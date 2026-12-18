package com.ekam.mvi.hilt

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.platform.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class EkamPlatformHiltComponentTest {
  @get:Rule val hiltRule = HiltAndroidRule(this)

  @Inject lateinit var platform: EkamPlatform
  @Inject lateinit var clock: EkamClock
  @Inject lateinit var dispatchers: EkamDispatchers
  @Inject lateinit var runtime: EkamRuntime
  @Inject lateinit var analytics: EkamAnalytics
  @Inject lateinit var crashReporter: EkamCrashReporter
  @Inject lateinit var logger: EkamLogger
  @Inject lateinit var performanceTracer: EkamPerformanceTracer
  @Inject lateinit var keyValueStore: EkamKeyValueStore
  @Inject lateinit var featureFlags: EkamFeatureFlags
  @Inject lateinit var sessionProvider: EkamSessionProvider
  @Inject lateinit var experiments: EkamExperiments
  @Inject lateinit var connectivity: EkamConnectivity
  @Inject lateinit var httpClient: EkamHttpClient
  @Inject lateinit var appUpdater: EkamAppUpdater
  @Inject lateinit var appReviewer: EkamAppReviewer
  @Inject lateinit var workScheduler: EkamWorkScheduler
  @Inject lateinit var onDeviceAi: EkamOnDeviceAi
  @Inject lateinit var navigator: EkamNavigator
  @Inject lateinit var observers: Set<@JvmSuppressWildcards StoreObserver>
  @Inject lateinit var interceptors: Set<@JvmSuppressWildcards EkamNetworkInterceptor>

  @Test
  fun singletonPortsAndApplicationSetContributionsAreInjected() {
    hiltRule.inject()

    assertSame(platform.clock, clock)
    assertSame(platform.dispatchers, dispatchers)
    assertSame(platform.dispatchers, runtime.dispatchers)
    assertSame(platform.clock, runtime.clock)
    assertEquals(observers.size, runtime.observers.size)
    assertSame(platform.analytics, analytics)
    assertSame(platform.crashReporter, crashReporter)
    assertSame(platform.logger, logger)
    assertSame(platform.performanceTracer, performanceTracer)
    assertSame(platform.keyValueStore, keyValueStore)
    assertSame(platform.featureFlags, featureFlags)
    assertSame(platform.sessionProvider, sessionProvider)
    assertSame(platform.experiments, experiments)
    assertSame(platform.connectivity, connectivity)
    assertSame(platform.httpClient, httpClient)
    assertSame(platform.appUpdater, appUpdater)
    assertSame(platform.appReviewer, appReviewer)
    assertSame(platform.workScheduler, workScheduler)
    assertSame(platform.onDeviceAi, onDeviceAi)
    assertSame(platform.navigator, navigator)
    assertEquals(4, observers.size) // Three Ekam defaults plus one app contribution.
    assertEquals(1, interceptors.size)
    assertEquals(4242L, platform.clock.nowEpochMillis())
    runBlocking { platform.httpClient.execute(EkamHttpRequest(url = "ekam://hilt-interceptor-smoke")) }
    assertNotNull(platform.demoHttpClient)
    assertEquals("present", platform.demoHttpClient?.lastCapturedHeaders?.value?.get("X-Hilt-Interceptor"))
  }
}

@Module
@InstallIn(SingletonComponent::class)
object EkamHiltTestContributions {
  @Provides
  @IntoSet
  fun testClockConfigurer(): EkamPlatformConfigurer =
    EkamPlatformConfigurer { builder -> builder.clock = EkamClock { 4242L } }

  @Provides
  @IntoSet
  fun testObserver(): StoreObserver = object : StoreObserver {}

  @Provides
  @IntoSet
  fun testInterceptor(): EkamNetworkInterceptor =
    EkamNetworkInterceptor { request, proceed ->
      proceed(request.copy(headers = request.headers + ("X-Hilt-Interceptor" to "present")))
    }
}
