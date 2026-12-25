package com.ekam.mvi.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class EkamStoreTest {
  private class TestDispatchers(private val dispatcher: TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
  }

  private data class CounterState(
    val value: Int = 0,
    val loading: Boolean = false,
    val query: String = "",
    val results: List<String> = emptyList(),
    val order: List<String> = emptyList(),
    val error: String? = null,
    val started: Boolean = false,
  )

  private sealed interface CounterAction {
    data object Increment : CounterAction
    data object Load : CounterAction
    data class Search(val query: String) : CounterAction
    data class StartSequential(val id: String) : CounterAction
    data class StartDrop(val id: String) : CounterAction
    data class StartConcurrent(val id: String) : CounterAction
    data object FailTask : CounterAction
    data object CancelTask : CounterAction
    data object Unhandled : CounterAction
  }

  private sealed interface CounterEvent {
    data object Incremented : CounterEvent
    data class Toast(val message: String) : CounterEvent
  }

  @Test
  fun `unified DSL commits synchronous transition and emits event`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createStore<CounterState, CounterAction, CounterEvent>(
      initialState = CounterState(),
      scope = this,
      name = "counter",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.Increment> {
        update { copy(value = value + 1) }
        emitEvent(CounterEvent.Incremented)
      }
    }
    val events = mutableListOf<CounterEvent>()
    val collector = launch(dispatcher) { store.events.collect { events += it } }

    store.send(CounterAction.Increment)
    assertEquals(1, store.state.value.value)
    runCurrent()
    assertEquals(listOf(CounterEvent.Incremented), events)

    collector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `duplicate action registration fails fast at build time`() = runTest {
    assertThrows(IllegalArgumentException::class.java) {
      createStateStore<CounterState, CounterAction>(
        initialState = CounterState(),
        scope = this,
        name = "duplicate-handler",
      ) {
        on<CounterAction.Increment> { update { copy(value = value + 1) } }
        on<CounterAction.Increment> { update { copy(value = value + 2) } }
      }
    }
  }

  @Test
  fun `exact concrete class matching ignores unregistered subtypes and emits diagnostic`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val diagnostics = mutableListOf<StoreEvent>()
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "exact-match",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.Increment> { update { copy(value = value + 1) } }
    }
    val diagJob = launch(dispatcher) { store.diagnostics.collect { diagnostics += it } }

    store.send(CounterAction.Unhandled)
    runCurrent()

    assertEquals(0, store.state.value.value)
    assertTrue(diagnostics.any { it is UnhandledActionEvent && it.actionType == "Unhandled" })
    diagJob.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `failOnUnhandledAction throws on missing handler`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "strict-unhandled",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(failOnUnhandledAction = true),
    ) {
      on<CounterAction.Increment> { update { copy(value = value + 1) } }
    }

    var caught: Throwable? = null
    try {
      store.send(CounterAction.Unhandled)
    } catch (e: IllegalArgumentException) {
      caught = e
    }
    assertTrue(caught is IllegalArgumentException)
    store.closeAndJoin()
  }

  @Test
  fun `task routes update and emitEvent through single-writer actor`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createStore<CounterState, CounterAction, CounterEvent>(
      initialState = CounterState(),
      scope = this,
      name = "task-actor-routing",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.Load> {
        update { copy(loading = true) }
        task(key = "load", mode = TaskMode.Latest) {
          delay(25.milliseconds)
          update { copy(value = 42, loading = false) }
          assertEquals(42, currentState.value)
          emitEvent(CounterEvent.Toast("loaded"))
        }
      }
    }
    val events = mutableListOf<CounterEvent>()
    val collector = launch(dispatcher) { store.events.collect { events += it } }

    store.send(CounterAction.Load)
    assertTrue(store.state.value.loading)
    advanceUntilIdle()

    assertEquals(42, store.state.value.value)
    assertFalse(store.state.value.loading)
    assertEquals(listOf(CounterEvent.Toast("loaded")), events)
    collector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `TaskMode Latest cancels prior work and prevents ghost writes`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val startedFirst = CompletableDeferred<Unit>()
    var cancelledCount = 0
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "latest-cancel",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.Search> { action ->
        update { copy(query = action.query) }
        task(key = "search", mode = TaskMode.Latest) {
          if (action.query == "first") {
            startedFirst.complete(Unit)
            try {
              delay(500.milliseconds)
              update { copy(results = listOf("stale-first")) }
            } catch (c: CancellationException) {
              cancelledCount++
              throw c
            }
          } else {
            delay(50.milliseconds)
            update { copy(results = listOf("fresh-${action.query}")) }
          }
        }
      }
    }

    store.send(CounterAction.Search("first"))
    runCurrent()
    startedFirst.await()
    store.send(CounterAction.Search("second"))
    advanceUntilIdle()

    assertEquals(1, cancelledCount)
    assertEquals(listOf("fresh-second"), store.state.value.results)
    store.closeAndJoin()
  }

  @Test
  fun `TaskMode Sequential executes keyed tasks strictly in FIFO order`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "sequential-fifo",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.StartSequential> { action ->
        task(key = "writes", mode = TaskMode.Sequential) {
          delay(if (action.id == "first") 50.milliseconds else 5.milliseconds)
          update { copy(order = order + action.id) }
        }
      }
    }

    store.send(CounterAction.StartSequential("first"))
    store.send(CounterAction.StartSequential("second"))
    store.send(CounterAction.StartSequential("third"))
    advanceUntilIdle()

    assertEquals(listOf("first", "second", "third"), store.state.value.order)
    store.closeAndJoin()
  }

  @Test
  fun `TaskMode Drop ignores duplicate work while busy and accepts after completion`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val gate = CompletableDeferred<Unit>()
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "drop-mode",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.StartDrop> { action ->
        task(key = "submit", mode = TaskMode.Drop) {
          if (action.id == "first") gate.await()
          update { copy(order = order + action.id) }
        }
      }
    }

    store.send(CounterAction.StartDrop("first"))
    runCurrent()
    store.send(CounterAction.StartDrop("dropped"))
    runCurrent()
    gate.complete(Unit)
    advanceUntilIdle()
    store.send(CounterAction.StartDrop("after"))
    advanceUntilIdle()

    assertEquals(listOf("first", "after"), store.state.value.order)
    store.closeAndJoin()
  }

  @Test
  fun `TaskMode Concurrent allows overlapping execution on the same key`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "concurrent-mode",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.StartConcurrent> { action ->
        task(key = "parallel", mode = TaskMode.Concurrent) {
          delay(if (action.id == "slow") 100.milliseconds else 10.milliseconds)
          update { copy(order = order + action.id) }
        }
      }
    }

    store.send(CounterAction.StartConcurrent("slow"))
    store.send(CounterAction.StartConcurrent("fast"))
    advanceUntilIdle()

    assertEquals(listOf("fast", "slow"), store.state.value.order)
    store.closeAndJoin()
  }

  @Test
  fun `task debounce suppresses rapid superseding work under virtual time`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val executedQueries = mutableListOf<String>()
    var errorCalls = 0
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "debounce-search",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.Search> { action ->
        update { copy(query = action.query) }
        task(
          key = "search",
          mode = TaskMode.Latest,
          debounce = 300.milliseconds,
          onError = { errorCalls++ },
        ) {
          executedQueries += action.query
          update { copy(results = listOf("match:${action.query}")) }
        }
      }
    }

    store.send(CounterAction.Search("e"))
    advanceTimeBy(100)
    store.send(CounterAction.Search("ek"))
    advanceTimeBy(100)
    store.send(CounterAction.Search("ekam"))
    advanceTimeBy(250)
    runCurrent()
    assertTrue("Work should not run before 300ms debounce elapses", executedQueries.isEmpty())

    advanceTimeBy(50)
    advanceUntilIdle()

    assertEquals(listOf("ekam"), executedQueries)
    assertEquals(listOf("match:ekam"), store.state.value.results)
    assertEquals(0, errorCalls)
    store.closeAndJoin()
  }

  @Test
  fun `task onError catches non-cancellation failures and never catches CancellationException`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var onErrorInvocations = 0
    val store = createStore<CounterState, CounterAction, CounterEvent>(
      initialState = CounterState(),
      scope = this,
      name = "error-and-cancel",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.FailTask> {
        task(
          key = "work",
          mode = TaskMode.Latest,
          onError = { error ->
            onErrorInvocations++
            update { copy(error = error.message) }
            emitEvent(CounterEvent.Toast("failed"))
          },
        ) {
          throw IllegalStateException("network down")
        }
      }
      on<CounterAction.CancelTask> {
        task(
          key = "cancellable",
          mode = TaskMode.Latest,
          onError = {
            onErrorInvocations++
            update { copy(error = "must-not-run") }
          },
        ) {
          awaitCancellation()
        }
      }
    }
    val events = mutableListOf<CounterEvent>()
    val collector = launch(dispatcher) { store.events.collect { events += it } }

    store.send(CounterAction.FailTask)
    advanceUntilIdle()
    assertEquals("network down", store.state.value.error)
    assertEquals(1, onErrorInvocations)
    assertEquals(listOf(CounterEvent.Toast("failed")), events)

    // Supersede and close a cancelled task: onError must never be called.
    store.send(CounterAction.CancelTask)
    runCurrent()
    store.send(CounterAction.CancelTask)
    runCurrent()
    collector.cancel()
    store.closeAndJoin()

    assertEquals(1, onErrorInvocations)
    assertEquals("network down", store.state.value.error)
  }

  @Test
  fun `task retries recoverable failures with backoff before succeeding`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var attempts = 0
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "task-retry",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterAction.Load> {
        task(
          key = "load",
          mode = TaskMode.Latest,
          retry = TaskRetryPolicy(maxAttempts = 3, initialDelay = 100.milliseconds),
        ) {
          attempts++
          if (attempts < 3) {
            throw EkamErrorException(EkamError("TEMP", "try again", recoverable = true))
          }
          update { copy(value = attempts) }
        }
      }
    }

    store.send(CounterAction.Load)
    advanceUntilIdle()

    assertEquals(3, attempts)
    assertEquals(3, store.state.value.value)
    store.closeAndJoin()
  }

  @Test
  fun `onStart runs once after state restoration and before externally dispatched actions`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val persistence = object : StatePersistence<CounterState> {
      override fun restore(defaultState: CounterState): CounterState = defaultState.copy(value = 10)
      override suspend fun persist(state: CounterState) = Unit
    }
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "on-start-order",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      persistence = persistence,
    ) {
      onStart {
        update { copy(started = true, order = order + "start:$value") }
      }
      on<CounterAction.Increment> {
        update { copy(value = value + 1, order = order + "inc:$value") }
      }
    }

    assertEquals(10, store.state.value.value)
    store.send(CounterAction.Increment)
    assertTrue(store.state.value.started)
    assertEquals(listOf("start:10", "inc:10"), store.state.value.order)
    assertEquals(11, store.state.value.value)
    store.closeAndJoin()
  }

  @Test
  fun `observe collects flows on actor, supports WhileSubscribed, and cleans up on close`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val liveFlow = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    var activeCollectors = 0
    val trackedFlow = flow {
      activeCollectors++
      try {
        liveFlow.collect { emit(it) }
      } finally {
        activeCollectors--
      }
    }
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "observe-lifecycle",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      observe(
        flow = trackedFlow,
        name = "ticks",
        mode = ObserveMode.WhileSubscribed(stopTimeout = 1.seconds),
      ) { tick ->
        update { copy(value = tick) }
      }
    }

    runCurrent()
    assertEquals(0, activeCollectors)

    val sub = launch(dispatcher) { store.state.collect {} }
    runCurrent()
    assertEquals(1, activeCollectors)

    liveFlow.emit(7)
    advanceUntilIdle()
    assertEquals(7, store.state.value.value)

    sub.cancel()
    advanceTimeBy(1_100)
    runCurrent()
    assertEquals(0, activeCollectors)

    store.closeAndJoin()
  }

  @Test
  fun `observe retries transient failure and invokes onError when exhausted`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var attempts = 0
    val flaky = flow<Int> {
      attempts++
      throw IllegalStateException("stream broken #$attempts")
    }
    val store = createStateStore<CounterState, CounterAction>(
      initialState = CounterState(),
      scope = this,
      name = "observe-retry-error",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      observe(
        flow = flaky,
        name = "flaky",
        retry = ObserveRetryPolicy(maxAttempts = 2, initialDelay = 10.milliseconds),
        onError = { failure -> update { copy(error = failure.message) } },
      ) { value ->
        update { copy(value = value) }
      }
    }

    advanceUntilIdle()

    assertEquals(2, attempts)
    assertEquals("stream broken #2", store.state.value.error)
    store.closeAndJoin()
  }

  @Test
  fun `child store composition works natively via observe and onClose`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher))
    val child = createStore<CounterState, CounterAction, CounterEvent>(
      initialState = CounterState(),
      scope = this,
      name = "child",
      runtime = runtime,
    ) {
      on<CounterAction.Increment> {
        update { copy(value = value + 5) }
        emitEvent(CounterEvent.Toast("child-bumped"))
      }
    }
    val parent = createStore<CounterState, CounterAction, CounterEvent>(
      initialState = CounterState(),
      scope = this,
      name = "parent",
      runtime = runtime,
      onClose = { child.close() },
    ) {
      observe(child.state, name = "child-state") { childState ->
        update { copy(value = childState.value) }
      }
      observe(child.events, name = "child-events") { childEvent ->
        emitEvent(childEvent)
      }
    }
    val parentEvents = mutableListOf<CounterEvent>()
    val collector = launch(dispatcher) { parent.events.collect { parentEvents += it } }

    child.send(CounterAction.Increment)
    advanceUntilIdle()

    assertEquals(5, parent.state.value.value)
    assertEquals(listOf(CounterEvent.Toast("child-bumped")), parentEvents)

    collector.cancel()
    parent.closeAndJoin()
    assertFalse("Owned child must close when parent closes", child.dispatch(CounterAction.Increment))
  }
}
