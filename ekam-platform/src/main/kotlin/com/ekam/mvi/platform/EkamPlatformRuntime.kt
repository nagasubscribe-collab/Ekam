package com.ekam.mvi.platform

import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStoreConfig
import com.ekam.mvi.core.StoreObserver

/**
 * Converts the immutable Android platform registry into the platform-neutral runtime.
 *
 * The platform's standard analytics, crash, and performance observers are included by default.
 * Additional observers (for example the optional inspector runtime) can be supplied without
 * introducing a dependency from `:ekam-platform` or `:ekam-core` to tooling.
 */
fun EkamPlatform.toEkamRuntime(
  defaultStoreConfig: EkamStoreConfig = EkamStoreConfig(),
  additionalObservers: List<StoreObserver> = emptyList(),
): EkamRuntime = EkamRuntime(
  dispatchers = dispatchers,
  clock = clock,
  defaultStoreConfig = defaultStoreConfig,
  observers = defaultObservers() + additionalObservers,
)
