package com.ekam.mvi.hilt

import android.content.Context
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.platform.EkamPlatform
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Supplies one application-scoped [EkamPlatform] and [EkamRuntime] assembled from optional Hilt
 * multibindings (`Set<EkamPlatformConfigurer>`, `Set<StoreObserver>`, `Set<EkamNetworkInterceptor>`).
 *
 * Canonical Android hosting pattern:
 * - Inject [EkamRuntime] and feature repositories into a standalone, pure-JVM store factory
 *   (`class FeatureStore @Inject constructor(private val repo: Repo, private val runtime: EkamRuntime)`
 *   with `fun create(scope: CoroutineScope): EkamStore<S, A, E>`).
 * - Host that store in a thin `@HiltViewModel` that passes `viewModelScope`, exposes `state` and
 *   `events`, forwards `onAction`, and calls `store.close()` in `onCleared()`.
 */
@Module
@InstallIn(SingletonComponent::class)
object EkamPlatformHiltModule {
  @Provides
  @Singleton
  fun provideEkamPlatform(
    @ApplicationContext context: Context,
    configurers: Set<@JvmSuppressWildcards EkamPlatformConfigurer>,
    networkInterceptors: Set<@JvmSuppressWildcards com.ekam.mvi.platform.EkamNetworkInterceptor>,
  ): EkamPlatform = EkamPlatform.build(context) {
    configurers.forEach { it.configure(this) }
    // Multibound interceptors are always retained, even when a configurer supplies a custom client
    // or custom middleware list.
    this.networkInterceptors = networkInterceptors.toList() + this.networkInterceptors
  }

  /** Builds the immutable runtime with all platform and application observer contributions. */
  @Provides
  @Singleton
  fun provideEkamRuntime(
    platform: EkamPlatform,
    observers: Set<@JvmSuppressWildcards StoreObserver>,
  ): EkamRuntime = EkamRuntime(
    dispatchers = platform.dispatchers,
    clock = platform.clock,
    observers = observers.toList(),
  )
}
