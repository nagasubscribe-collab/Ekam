package com.ekam.mvi.testing

import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.createStateStore
import com.ekam.mvi.core.createStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Compile-and-behavior checks for the runnable examples in docs/testing/cookbook.md. */
@OptIn(ExperimentalCoroutinesApi::class)
class DocumentationCookbookTest {
  private data class CounterState(val count: Int = 0)

  private sealed interface CounterAction {
    data object Increment : CounterAction
    data object Refresh : CounterAction
  }

  private sealed interface CounterEvent {
    data object ReachedLimit : CounterEvent
  }

  private class FakeCounterRepository(var result: Int = 42) {
    var calls: Int = 0

    suspend fun load(): Int {
      calls += 1
      return result
    }
  }

  @Test
  fun incrementCommitsStateAndEvent() = runTest {
    val store = createStore<CounterState, CounterAction, CounterEvent>(
      name = "docs-counter-test",
      initialState = CounterState(),
      scope = this,
    ) {
      on<CounterAction.Increment> {
        update { copy(count = count + 1) }
        if (currentState.count == 1) emitEvent(CounterEvent.ReachedLimit)
      }
    }

    store.test(this) {
      send(CounterAction.Increment)
      assertStateEquals(CounterState(count = 1))
      assertEvents(CounterEvent.ReachedLimit)
    }
  }

  @Test
  fun asyncTaskUpdatesStateThroughSingleWriterActor() = runTest {
    val repository = FakeCounterRepository()
    val store = createStateStore<CounterState, CounterAction>(
      name = "docs-counter-refresh-test",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(
        dispatchers = TestEkamDispatchers(StandardTestDispatcher(testScheduler)),
        clock = TestClock(),
      ),
    ) {
      on<CounterAction.Refresh> {
        task(key = "counter-refresh", mode = TaskMode.Latest) {
          val loaded = repository.load()
          update { copy(count = loaded) }
        }
      }
    }

    store.send(CounterAction.Refresh)
    advanceUntilIdle()

    assertEquals(CounterState(count = 42), store.state.value)
    assertEquals(1, repository.calls)
    store.closeAndJoin()
  }
}
