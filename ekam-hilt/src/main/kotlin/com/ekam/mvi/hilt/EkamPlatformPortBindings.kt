package com.ekam.mvi.hilt

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.platform.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.multibindings.ElementsIntoSet
import dagger.multibindings.Multibinds
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Exposes each resolved platform port as a singleton binding. Consumers may inject a port
 * directly or inject the complete [EkamPlatform]. All defaults and dependency relationships
 * remain owned by EkamPlatform.Builder.
 */
@Module
@InstallIn(SingletonComponent::class)
object EkamPlatformPortBindings {
  @Provides @Singleton fun clock(platform: EkamPlatform): EkamClock = platform.clock
  @Provides @Singleton fun dispatchers(platform: EkamPlatform): EkamDispatchers = platform.dispatchers
  @Provides @Singleton fun runtime(
    platform: EkamPlatform,
    observers: Set<@JvmSuppressWildcards StoreObserver>,
  ): EkamRuntime = EkamRuntime(
    dispatchers = platform.dispatchers,
    clock = platform.clock,
    observers = observers.toList(),
  )
  @Provides @Singleton fun analytics(platform: EkamPlatform): EkamAnalytics = platform.analytics
  @Provides @Singleton fun crashReporter(platform: EkamPlatform): EkamCrashReporter = platform.crashReporter
  @Provides @Singleton fun logger(platform: EkamPlatform): EkamLogger = platform.logger
  @Provides @Singleton fun performanceTracer(platform: EkamPlatform): EkamPerformanceTracer = platform.performanceTracer
  @Provides @Singleton fun keyValueStore(platform: EkamPlatform): EkamKeyValueStore = platform.keyValueStore
  @Provides @Singleton fun featureFlags(platform: EkamPlatform): EkamFeatureFlags = platform.featureFlags
  @Provides @Singleton fun sessionProvider(platform: EkamPlatform): EkamSessionProvider = platform.sessionProvider
  @Provides @Singleton fun experiments(platform: EkamPlatform): EkamExperiments = platform.experiments
  @Provides @Singleton fun connectivity(platform: EkamPlatform): EkamConnectivity = platform.connectivity
  @Provides @Singleton fun httpClient(platform: EkamPlatform): EkamHttpClient = platform.httpClient
  @Provides @Singleton fun appUpdater(platform: EkamPlatform): EkamAppUpdater = platform.appUpdater
  @Provides @Singleton fun appReviewer(platform: EkamPlatform): EkamAppReviewer = platform.appReviewer
  @Provides @Singleton fun workScheduler(platform: EkamPlatform): EkamWorkScheduler = platform.workScheduler
  @Provides @Singleton fun onDeviceAi(platform: EkamPlatform): EkamOnDeviceAi = platform.onDeviceAi
  @Provides @Singleton fun navigator(platform: EkamPlatform): EkamNavigator = platform.navigator

  /** Contributes Ekam's three standard observers; applications can add more with @IntoSet. */
  @Provides
  @Singleton
  @ElementsIntoSet
  fun defaultObservers(platform: EkamPlatform): Set<@JvmSuppressWildcards StoreObserver> =
    platform.defaultObservers().toSet()
}

/** Declares empty-capable multibindings for application-provided network middleware. */
@Module
@InstallIn(SingletonComponent::class)
abstract class EkamPlatformMultibindings {
  @Multibinds abstract fun platformConfigurers(): Set<@JvmSuppressWildcards EkamPlatformConfigurer>
  @Multibinds abstract fun networkInterceptors(): Set<@JvmSuppressWildcards EkamNetworkInterceptor>
  @Multibinds abstract fun storeObservers(): Set<@JvmSuppressWildcards StoreObserver>
}
