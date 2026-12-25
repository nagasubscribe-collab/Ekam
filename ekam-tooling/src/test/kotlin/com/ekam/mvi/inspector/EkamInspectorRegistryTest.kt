package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.createStateStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class EkamInspectorRegistryTest {
  private data class State(val value: Int = 0)
  private sealed interface Action {
    data object Increment : Action
  }

  @Test
  fun `closing duplicate named store restores the previous active inspector handle`() = runTest {
    EkamInspectorRegistry.clear()
    val runtime = EkamRuntime(observers = listOf(TimeTravelController()))
    val first = createStateStore<State, Action>(
      initialState = State(),
      scope = this,
      name = "duplicate-name",
      runtime = runtime,
    ) {
      on<Action.Increment> { update { copy(value = value + 1) } }
    }
    val firstHandle = EkamInspectorRegistry.stores.value.getValue("duplicate-name")
    val second = createStateStore<State, Action>(
      initialState = State(value = 10),
      scope = this,
      name = "duplicate-name",
      runtime = runtime,
    ) {
      on<Action.Increment> { update { copy(value = value + 1) } }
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
