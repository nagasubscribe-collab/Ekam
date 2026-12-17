package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamRuntimeBuilder

/**
 * Adds the opt-in tooling observer to an [EkamRuntimeBuilder].
 *
 * Import this extension from the optional tooling module to use
 * `Ekam.configure { installTooling() }`. Core itself has no tooling dependency.
 */
@EkamExperimentalApi
fun EkamRuntimeBuilder.installTooling() {
  addObserver(EkamToolingRuntime.observer)
}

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
