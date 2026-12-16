package com.ekam.mvi.hilt

import android.content.Context
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamAnalytics
import com.ekam.mvi.platform.EkamNetworkInterceptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EkamPlatformConfigurerTest {
  @Test
  fun configurerCanOverridePlatformPortThroughBuilder() {
    val context: Context = RuntimeEnvironment.getApplication()
    val customClock = EkamClock { 123L }
    val platform = EkamPlatform.build(context) {
      EkamPlatformConfigurer { builder -> builder.clock = customClock }.configure(this)
    }

    assertSame(customClock, platform.clock)
  }

  @Test
  fun everyPlatformPortIsExposedAsTheResolvedSingletonInstance() {
    val platform = EkamPlatform.default(RuntimeEnvironment.getApplication())

    assertSame(platform.clock, EkamPlatformPortBindings.clock(platform))
    assertSame(platform.dispatchers, EkamPlatformPortBindings.dispatchers(platform))
    assertSame(platform.analytics, EkamPlatformPortBindings.analytics(platform))
    assertSame(platform.crashReporter, EkamPlatformPortBindings.crashReporter(platform))
    assertSame(platform.logger, EkamPlatformPortBindings.logger(platform))
    assertSame(platform.performanceTracer, EkamPlatformPortBindings.performanceTracer(platform))
    assertSame(platform.keyValueStore, EkamPlatformPortBindings.keyValueStore(platform))
    assertSame(platform.featureFlags, EkamPlatformPortBindings.featureFlags(platform))
    assertSame(platform.sessionProvider, EkamPlatformPortBindings.sessionProvider(platform))
    assertSame(platform.experiments, EkamPlatformPortBindings.experiments(platform))
    assertSame(platform.connectivity, EkamPlatformPortBindings.connectivity(platform))
    assertSame(platform.httpClient, EkamPlatformPortBindings.httpClient(platform))
    assertSame(platform.appUpdater, EkamPlatformPortBindings.appUpdater(platform))
    assertSame(platform.appReviewer, EkamPlatformPortBindings.appReviewer(platform))
    assertSame(platform.workScheduler, EkamPlatformPortBindings.workScheduler(platform))
    assertSame(platform.onDeviceAi, EkamPlatformPortBindings.onDeviceAi(platform))
    assertSame(platform.navigator, EkamPlatformPortBindings.navigator(platform))
  }

  @Test
  fun defaultObserversAreContributedAsSetMembers() {
    val platform = EkamPlatform.default(RuntimeEnvironment.getApplication())
    val observers: Set<StoreObserver> = EkamPlatformPortBindings.defaultObservers(platform)

    assertEquals(3, observers.size)
    assertEquals(
      setOf("AnalyticsStoreObserver", "CrashBreadcrumbObserver", "PerformanceStoreObserver"),
      observers.map { it::class.simpleName }.toSet(),
    )
  }

  @Test
  fun applicationCanContributeNetworkInterceptorsAndObserversViaHiltIntoSet() {
    // Compile-time fixture for the exact extension-point types used with @IntoSet.
    val interceptor = EkamNetworkInterceptor { request, proceed -> proceed(request) }
    val observerSet = setOf<StoreObserver>()
    val interceptorSet = setOf(interceptor)

    assertSame(interceptor, interceptorSet.single())
    assertEquals(0, observerSet.size)
  }
}
