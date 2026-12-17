package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamRuntime

/**
 * Returns a new runtime with the opt-in Ekam tooling observer installed.
 *
 * EkamRuntime is immutable: this does not mutate a global registry or instrument stores that were
 * already created. Pass the returned runtime to each store that should be inspectable.
 */
@EkamExperimentalApi
fun EkamRuntime.installTooling(): EkamRuntime {
  val toolingObserver = EkamToolingRuntime.observer
  if (observers.any { it === toolingObserver }) return this
  return EkamRuntime(
    dispatchers = dispatchers,
    clock = clock,
    defaultStoreConfig = defaultStoreConfig,
    observers = observers + toolingObserver,
  )
}
