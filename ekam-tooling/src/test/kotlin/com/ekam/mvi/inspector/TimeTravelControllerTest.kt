package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StrictModeWarning
import com.ekam.mvi.core.ekamStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(com.ekam.mvi.core.EkamExperimentalApi::class)
class TimeTravelControllerTest {
  private data class CounterState(val value: Int = 0) : EkamState
  private sealed interface CounterIntent : EkamIntent {
    data object Increment : CounterIntent
  }
  private data class MutableState(val values: List<String> = mutableListOf("mutable")) : EkamState
  private sealed interface MutableIntent : EkamIntent {
    data object Change : MutableIntent
  }

  @Test
  fun `time travel changes only tooling projection and live store keeps advancing`() = runTest {
    EkamInspectorRegistry.clear()
    val controller = TimeTravelController()
    val store = ekamStore<CounterState, CounterIntent>(
      name = "tooling-counter",
      initialState = CounterState(),
      scope = CoroutineScope(currentCoroutineContext()),
      runtime = EkamRuntime(observers = listOf(controller)),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    val handle = EkamInspectorRegistry.stores.value["tooling-counter"]
    assertNotNull(handle)
    store.send(CounterIntent.Increment)
    withTimeout(2_000) {
      while (handle!!.observer.entries.value.size < 2) delay(1)
    }
    assertEquals(2, handle!!.observer.entries.value.size)

    assertTrue(handle.timeTravelTo(0))
    assertTrue(handle.isTimeTraveling.value)
    assertEquals(0, (handle.observer.displayedState.value as CounterState).value)
    assertEquals(1, store.state.value.value)

    store.send(CounterIntent.Increment)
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
    val store = ekamStore<MutableState, MutableIntent>(
      name = "strict-mode",
      initialState = MutableState(),
      scope = this,
      runtime = EkamRuntime(observers = listOf(validator)),
    ) {
      on<MutableIntent.Change> { reduce { copy(values = values + "next") } }
    }

    store.send(MutableIntent.Change)
    withTimeout(2_000) {
      while (warnings.none { it.message.contains("mutable") }) delay(1)
    }
    assertTrue(warnings.any { it.message.contains("mutable") })
    store.closeAndJoin()
  }
}
