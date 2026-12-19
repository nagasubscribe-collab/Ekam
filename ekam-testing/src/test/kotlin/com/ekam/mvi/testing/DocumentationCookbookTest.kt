package com.ekam.mvi.testing

import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.ekamStore
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Compile-and-behavior checks for the runnable examples in docs/testing/cookbook.md. */
class DocumentationCookbookTest {
  private data class CounterState(val count: Int = 0) : EkamState

  private sealed interface CounterIntent : EkamIntent {
    data object Increment : CounterIntent
    data object Refresh : CounterIntent
    data class Refreshed(val value: Int) : CounterIntent
  }

  private sealed interface CounterEffect : EkamEffect {
    data object ReachedLimit : CounterEffect
  }

  private class FakeCounterRepository(var result: Int = 42) {
    var calls: Int = 0

    suspend fun load(): Int {
      calls += 1
      return result
    }
  }

  @Test
  fun incrementCommitsStateAndEffect() = runTest {
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "docs-counter-test",
      initialState = CounterState(),
      scope = this,
    ) {
      on<CounterIntent.Increment> {
        reduce { copy(count = count + 1) }
        if (state.count == 1) effect(CounterEffect.ReachedLimit)
      }
    }

    store.test(this) {
      send(CounterIntent.Increment)
      assertStateEquals(CounterState(count = 1))
      assertEffects(CounterEffect.ReachedLimit)
    }
  }

  @Test
  fun asyncTaskRoutesRepositoryResultThroughIntent() = runTest {
    val repository = FakeCounterRepository()
    val store = ekamStore<CounterState, CounterIntent>(
      name = "docs-counter-refresh-test",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(
        dispatchers = TestEkamDispatchers(StandardTestDispatcher(testScheduler)),
        clock = TestClock(),
      ),
    ) {
      on<CounterIntent.Refresh> {
        runAsync(key = "counter-refresh", policy = ConcurrencyPolicy.Latest) {
          send(CounterIntent.Refreshed(repository.load()))
        }
      }
      on<CounterIntent.Refreshed> { result ->
        reduce { copy(count = result.value) }
      }
    }

    store.send(CounterIntent.Refresh)
    advanceUntilIdle()

    assertEquals(CounterState(count = 42), store.state.value)
    assertEquals(1, repository.calls)
    store.closeAndJoin()
  }
}
