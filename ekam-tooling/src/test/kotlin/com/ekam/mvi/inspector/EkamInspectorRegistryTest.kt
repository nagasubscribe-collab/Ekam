package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.ekamStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class EkamInspectorRegistryTest {
  private data class State(val value: Int = 0) : EkamState
  private sealed interface Intent : EkamIntent {
    data object Increment : Intent
  }
  private sealed interface Effect : EkamEffect

  @Test
  fun `closing duplicate named store restores the previous active inspector handle`() = runTest {
    EkamInspectorRegistry.clear()
    val runtime = EkamRuntime(observers = listOf(TimeTravelController()))
    val first = ekamStore<State, Intent, Effect>(
      name = "duplicate-name",
      initialState = State(),
      scope = this,
      runtime = runtime,
    ) {
      on<Intent.Increment> { reduce { copy(value = value + 1) } }
    }
    val firstHandle = EkamInspectorRegistry.stores.value.getValue("duplicate-name")
    val second = ekamStore<State, Intent, Effect>(
      name = "duplicate-name",
      initialState = State(value = 10),
      scope = this,
      runtime = runtime,
    ) {
      on<Intent.Increment> { reduce { copy(value = value + 1) } }
    }

    val secondHandle = EkamInspectorRegistry.stores.value.getValue("duplicate-name")
    assertTrue(EkamInspectorRegistry.stores.value["duplicate-name"] === secondHandle)
    second.closeAndJoin()
    assertTrue(EkamInspectorRegistry.stores.value["duplicate-name"] === firstHandle)

    first.closeAndJoin()
    assertNull(EkamInspectorRegistry.stores.value["duplicate-name"])
    assertTrue(EkamInspectorRegistry.stores.value.isEmpty())
    EkamInspectorRegistry.clear()
  }
}
