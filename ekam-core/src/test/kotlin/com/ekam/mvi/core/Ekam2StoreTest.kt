package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Ekam2StoreTest {
  private class TestDispatchers(private val dispatcher: TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
  }

  private data class CounterState(
    val value: Int = 0,
    val loading: Boolean = false,
    val order: List<String> = emptyList(),
  ) : EkamState

  private sealed interface CounterIntent : EkamIntent {
    data object Increment : CounterIntent
    data object Load : CounterIntent
    data class Loaded(val value: Int) : CounterIntent
    data class StartSequential(val id: String) : CounterIntent
    data class SequentialDone(val id: String) : CounterIntent
  }

  private sealed interface CounterEffect : EkamEffect {
    data object Incremented : CounterEffect
  }

  private sealed interface StrictIntent : EkamIntent {
    data object Missing : StrictIntent
  }

  @Test
  fun `progressive DSL commits one synchronous transition and emits effect`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "counter",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Increment> {
        reduce { copy(value = value + 1) }
        effect(CounterEffect.Incremented)
      }
    }
    val effects = mutableListOf<CounterEffect>()
    val collector = backgroundScope.launch { store.effects.collect { effects += it } }

    store.send(CounterIntent.Increment)

    assertEquals(1, store.state.value.value)
    runCurrent()
    assertEquals(listOf(CounterEffect.Incremented), effects)
    collector.cancel()
    store.close()
  }

  @Test
  fun `async work executes outside reducer and routes typed result back through actor`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "counter-load",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        reduce { copy(loading = true) }
        runAsync(key = "load", policy = ConcurrencyPolicy.Latest) {
          delay(25)
          send(CounterIntent.Loaded(42))
        }
      }
      on<CounterIntent.Loaded> { result ->
        reduce { copy(value = result.value, loading = false) }
      }
    }

    store.send(CounterIntent.Load)
    assertEquals(true, store.state.value.loading)
    advanceUntilIdle()

    assertEquals(CounterState(value = 42), store.state.value)
    store.close()
  }

  @Test
  fun `sequential tasks execute in FIFO order for a shared key`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "counter-sequential",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.StartSequential> { request ->
        runAsync(key = "writes", policy = ConcurrencyPolicy.Sequential) {
          delay(10)
          send(CounterIntent.SequentialDone(request.id))
        }
      }
      on<CounterIntent.SequentialDone> { result ->
        reduce { copy(order = order + result.id) }
      }
    }

    store.send(CounterIntent.StartSequential("first"))
    store.send(CounterIntent.StartSequential("second"))
    advanceUntilIdle()

    assertEquals(listOf("first", "second"), store.state.value.order)
    store.close()
  }

  @Test
  fun `result reducer failure is terminal and does not retry completed async work`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var executions = 0
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "counter-result-failure",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "load", retryPolicy = RetryPolicy(maxAttempts = 3)) {
          executions++
          send(CounterIntent.Loaded(1))
        }
      }
      on<CounterIntent.Loaded> { error("result reducer failed") }
    }

    store.send(CounterIntent.Load)
    advanceUntilIdle()

    assertEquals(1, executions)
    store.closeAndJoin()
  }

  @Test
  fun `strict mode reports unhandled intents while non-strict mode remains permissive`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val events = mutableListOf<StoreEvent>()
    val store = ekamStore2<CounterState, StrictIntent, CounterEffect>(
      name = "strict-unhandled",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(
        dispatchers = TestDispatchers(dispatcher),
        defaultStoreConfig = EkamStoreConfig(enableStrictMode = true),
      ),
    ) { }
    val collector = backgroundScope.launch { store.events.collect { events += it } }

    try {
      store.send(StrictIntent.Missing)
      throw AssertionError("Expected strict mode to reject an unhandled intent")
    } catch (_: IllegalArgumentException) {
      // Expected: strict mode surfaces missing handler registration to the caller.
    }
    runCurrent()
    assertEquals(1, events.filterIsInstance<UnhandledIntentEvent>().size)
    collector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `native child composition projects state and closes owned child`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "child-counter",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 5) } }
    }
    val parent = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "parent-counter",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Loaded> { result -> reduce { copy(value = result.value) } }
    }
    val connection = parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.OWNED,
      mapStateToParentIntent = { CounterIntent.Loaded(it.value) },
      mapEffectToParentIntent = { null },
    )

    child.send(CounterIntent.Increment)
    advanceUntilIdle()
    assertEquals(5, parent.state.value.value)
    connection.closeAndJoin()
    assertEquals(false, child.lifecycleJob.isActive)
    parent.closeAndJoin()
  }

  @Test
  fun `persistence callback runs after state commit and event sources feed intents`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val persisted = mutableListOf<CounterState>()
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "counter-persistence",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      eventSources = listOf(
        eventSource<CounterIntent>(name = "initial-load", mode = SubscriptionMode.AlwaysActive) {
          flowOf(CounterIntent.Increment)
        },
      ),
      onStatePersisted = { persisted += it },
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    advanceUntilIdle()
    assertEquals(1, store.state.value.value)
    assertEquals(listOf(CounterState(value = 1)), persisted)
    store.closeAndJoin()
  }

  @Test
  fun `latest policy cancels superseded task before starting newest task`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val started = CompletableDeferred<Unit>()
    var firstCancelled = false
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "latest-policy",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.StartSequential> { request ->
        runAsync(key = "latest", policy = ConcurrencyPolicy.Latest) {
          if (request.id == "first") {
            try {
              started.complete(Unit)
              awaitCancellation()
            } finally {
              firstCancelled = true
            }
          } else {
            send(CounterIntent.SequentialDone(request.id))
          }
        }
      }
      on<CounterIntent.SequentialDone> { result -> reduce { copy(order = order + result.id) } }
    }

    store.send(CounterIntent.StartSequential("first"))
    runCurrent()
    started.await()
    store.send(CounterIntent.StartSequential("second"))
    advanceUntilIdle()

    assertEquals(true, firstCancelled)
    assertEquals(listOf("second"), store.state.value.order)
    store.closeAndJoin()
  }

  @Test
  fun `drop policy reports duplicate work without queueing it`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val events = mutableListOf<StoreEvent>()
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "drop-policy",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.StartSequential> { request ->
        runAsync(key = "drop", policy = ConcurrencyPolicy.Drop) {
          if (request.id == "first") {
            started.complete(Unit)
            release.await()
          }
          send(CounterIntent.SequentialDone(request.id))
        }
      }
      on<CounterIntent.SequentialDone> { result -> reduce { copy(order = order + result.id) } }
    }
    val collector = backgroundScope.launch { store.events.collect { events += it } }

    store.send(CounterIntent.StartSequential("first"))
    runCurrent()
    started.await()
    store.send(CounterIntent.StartSequential("second"))
    runCurrent()
    release.complete(Unit)
    advanceUntilIdle()

    assertEquals(listOf("first"), store.state.value.order)
    assertEquals(1, events.filterIsInstance<TaskLifecycleEvent>().count { it.outcome == TaskLifecycleOutcome.DROPPED })
    collector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `retry policy retries failed task within configured attempt limit`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var attempts = 0
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "retry-policy",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "retry", retryPolicy = RetryPolicy(initialDelayMs = 0, shouldRetry = { true })) {
          attempts++
          if (attempts == 1) error("transient")
          send(CounterIntent.Loaded(7))
        }
      }
      on<CounterIntent.Loaded> { result -> reduce { copy(value = result.value) } }
    }

    store.send(CounterIntent.Load)
    advanceUntilIdle()

    assertEquals(2, attempts)
    assertEquals(7, store.state.value.value)
    store.closeAndJoin()
  }

  @Test
  fun `close and join waits for task cancellation cleanup`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val started = CompletableDeferred<Unit>()
    var cleanedUp = false
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "close-and-join",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "long-running") {
          try {
            started.complete(Unit)
            awaitCancellation()
          } finally {
            cleanedUp = true
          }
        }
      }
    }

    store.send(CounterIntent.Load)
    runCurrent()
    started.await()
    store.closeAndJoin()

    assertEquals(true, cleanedUp)
  }

  @Test
  fun `tasks receive unique stable identifiers across separate transitions`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val events = mutableListOf<StoreEvent>()
    val store = ekamStore2<CounterState, CounterIntent, CounterEffect>(
      name = "counter-task-ids",
      initialState = CounterState(),
      scope = backgroundScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "refresh") { send(CounterIntent.Loaded(1)) }
      }
      on<CounterIntent.Loaded> { reduce { copy(value = it.value) } }
    }
    val collector = backgroundScope.launch { store.events.collect { events += it } }

    store.send(CounterIntent.Load)
    runCurrent()
    store.send(CounterIntent.Load)
    advanceUntilIdle()

    val taskIds = events.filterIsInstance<TaskLifecycleEvent>()
      .filter { it.outcome == TaskLifecycleOutcome.SCHEDULED }
      .map { it.taskId }
    assertEquals(2, taskIds.distinct().size)
    assertNotEquals(taskIds[0], taskIds[1])
    collector.cancel()
    store.close()
  }
}
