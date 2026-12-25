package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StrictModeWarning
import com.ekam.mvi.core.createStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(com.ekam.mvi.core.EkamExperimentalApi::class)
class TimeTravelControllerTest {
  private data class CounterState(val value: Int = 0)
  private sealed interface CounterAction {
    data object Increment : CounterAction
  }
  private data class MutableState(val values: List<String> = mutableListOf("mutable"))
  private sealed interface MutableAction {
    data object Change : MutableAction
  }

  @Test
  fun `time travel changes only tooling projection and live store keeps advancing`() = runTest {
    EkamInspectorRegistry.clear()
    val controller = TimeTravelController()
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = CoroutineScope(currentCoroutineContext()),
      name = "tooling-counter",
      runtime = EkamRuntime(observers = listOf(controller)),
    ) {
      on<CounterAction.Increment> { update { copy(value = value + 1) } }
    }

    val handle = EkamInspectorRegistry.stores.value["tooling-counter"]
    assertNotNull(handle)
    store.send(CounterAction.Increment)
    withTimeout(2_000) {
      while (handle!!.observer.entries.value.size < 2) delay(1)
    }
    assertEquals(2, handle!!.observer.entries.value.size)

    assertTrue(handle.timeTravelTo(0))
    assertTrue(handle.isTimeTraveling.value)
    assertEquals(0, (handle.observer.displayedState.value as CounterState).value)
    assertEquals(1, store.state.value.value)

    store.send(CounterAction.Increment)
    assertEquals(2, store.state.value.value)
    withTimeout(2_000) {
      while (handle.observer.entries.value.size < 3) delay(1)
    }
    assertEquals(0, (handle.observer.displayedState.value as CounterState).value)

    handle.resumeLive()
    assertFalse(handle.isTimeTraveling.value)
    assertEquals(2, (handle.observer.displayedState.value as CounterState).value)

    store.closeAndJoin()
    withTimeout(2_000) {
      while (EkamInspectorRegistry.stores.value.containsKey("tooling-counter")) delay(1)
    }
    assertEquals(null, controller.observerFor(handle.storeId))
  }

  @Test
  fun `strict mode validator runs as an opt in observer`() = runTest {
    val warnings = mutableListOf<StrictModeWarning>()
    val validator = StrictModeValidator(onWarning = warnings::add)
    val store = createStateStore<MutableState, MutableAction>(
      initialState = MutableState(),
      scope = this,
      name = "strict-mode",
      runtime = EkamRuntime(observers = listOf(validator)),
    ) {
      on<MutableAction.Change> { update { copy(values = values + "next") } }
    }

    store.send(MutableAction.Change)
    withTimeout(2_000) {
      while (warnings.none { it.message.contains("mutable") }) delay(1)
    }
    assertTrue(warnings.any { it.message.contains("mutable") })
    store.closeAndJoin()
  }
}
