package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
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
