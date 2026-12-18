package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList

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
    val order: List<String> = emptyList(),
  ) : EkamState

  private sealed interface CounterIntent : EkamIntent {
    data object Increment : CounterIntent
    data object DoubleReduce : CounterIntent
    data object Load : CounterIntent
    data class Loaded(val value: Int) : CounterIntent
    data class StartSequential(val id: String) : CounterIntent
    data class SequentialDone(val id: String) : CounterIntent
  }

  private sealed interface CounterEffect : EkamEffect {
    data object Incremented : CounterEffect
  }


  private data class MatchState(val value: Int = 0) : EkamState
  private interface MatchIntent : EkamIntent
  private interface ParentMatchIntent : MatchIntent
  private interface SpecificMatchIntent : ParentMatchIntent
  private interface LeftMatchIntent : MatchIntent
  private interface RightMatchIntent : MatchIntent
  private data object SpecificMatch : SpecificMatchIntent
  private data object AmbiguousMatch : LeftMatchIntent, RightMatchIntent
  private data object ExactMatch : MatchIntent

  private sealed interface StrictIntent : EkamIntent {
    data object Missing : StrictIntent
  }

  @Test
  fun `progressive DSL commits one synchronous transition and emits effect`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "counter",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Increment> {
        reduce { copy(value = value + 1) }
        effect(CounterEffect.Incremented)
      }
    }
    val effects = mutableListOf<CounterEffect>()
    val collector = launch { store.effects.collect { effects += it } }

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
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "counter-load",
      initialState = CounterState(),
      scope = this,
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
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "counter-sequential",
      initialState = CounterState(),
      scope = this,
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
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "counter-result-failure",
      initialState = CounterState(),
      scope = this,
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
    val store = ekamStore<CounterState, StrictIntent, CounterEffect>(
      name = "strict-unhandled",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(
        dispatchers = TestDispatchers(dispatcher),
        defaultStoreConfig = EkamStoreConfig(failOnUnhandledIntent = true),
      ),
    ) { }
    val collector = launch { store.events.collect { events += it } }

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
    val child = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "child-counter",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 5) } }
    }
    val parent = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "parent-counter",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Loaded> { result -> reduce { copy(value = result.value) } }
      child(
        child = child,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { CounterIntent.Loaded(it.value) },
        mapEffectToParentIntent = { null },
      )
    }

    child.send(CounterIntent.Increment)
    advanceUntilIdle()
    assertEquals(5, parent.state.value.value)
    parent.closeAndJoin()
    assertEquals(false, child.lifecycleJob.isActive)
    parent.closeAndJoin()
  }

  @Test
  fun `persistence callback runs after state commit and event sources feed intents`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val persisted = CopyOnWriteArrayList<CounterState>()
    val persistence = object : StatePersistence<CounterState> {
      override fun restore(defaultState: CounterState): CounterState = defaultState.copy(value = 10)
      override suspend fun persist(state: CounterState) {
        persisted += state
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "counter-persistence",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      source(
        eventSource<CounterIntent>(name = "initial-load", mode = SubscriptionMode.AlwaysActive) {
          flowOf(CounterIntent.Increment)
        },
      )
      persist(persistence)
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    advanceUntilIdle()
    assertEquals(11, store.state.value.value)
    assertEquals(listOf(CounterState(value = 11)), persisted)
    store.closeAndJoin()
  }

  @Test
  fun `latest policy cancels superseded task before starting newest task`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val started = CompletableDeferred<Unit>()
    var firstCancelled = false
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "latest-policy",
      initialState = CounterState(),
      scope = this,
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
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "drop-policy",
      initialState = CounterState(),
      scope = this,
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
    val collector = launch { store.events.collect { events += it } }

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
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "retry-policy",
      initialState = CounterState(),
      scope = this,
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
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "close-and-join",
      initialState = CounterState(),
      scope = this,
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
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "counter-task-ids",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "refresh") { send(CounterIntent.Loaded(1)) }
      }
      on<CounterIntent.Loaded> { reduce { copy(value = it.value) } }
    }
    val collector = launch { store.events.collect { events += it } }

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
  @Test
  fun `event queue overflow is observable instead of silently dropping diagnostics`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "bounded-events",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(eventBufferCapacity = 1),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    store.send(CounterIntent.Increment)

    assertEquals(1L, store.droppedEventCount.value)
    store.closeAndJoin()
  }

  @Test
  fun `effect queue overflow is observable`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "bounded-effects",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(effectBufferCapacity = 1),
    ) {
      on<CounterIntent.Increment> {
        effect(CounterEffect.Incremented)
        effect(CounterEffect.Incremented)
      }
    }

    store.send(CounterIntent.Increment)

    assertEquals(1L, store.droppedEffectCount.value)
    store.closeAndJoin()
  }

  @Test
  fun `suspending send applies backpressure when the intent queue is full`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "send-backpressure",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(intentBufferCapacity = 1),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    assertEquals(true, store.dispatch(CounterIntent.Increment))
    val second = async { store.send(CounterIntent.Increment) }
    assertFalse(second.isCompleted)
    runCurrent()
    second.await()

    assertEquals(2, store.state.value.value)
    store.closeAndJoin()
  }

  @Test
  fun `onClose waits until cancelled tasks finish cleanup`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val started = CompletableDeferred<Unit>()
    val cleanupStarted = CompletableDeferred<Unit>()
    val finishCleanup = CompletableDeferred<Unit>()
    var resourceClosed = false
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "deferred-resource-close",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      onClose = { resourceClosed = true },
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "resource-user") {
          try {
            started.complete(Unit)
            kotlinx.coroutines.awaitCancellation()
          } finally {
            withContext(NonCancellable) {
              cleanupStarted.complete(Unit)
              finishCleanup.await()
            }
          }
        }
      }
    }

    store.send(CounterIntent.Load)
    runCurrent()
    started.await()
    store.close()
    cleanupStarted.await()
    assertFalse(resourceClosed)

    finishCleanup.complete(Unit)
    store.closeAndJoin()
    assertEquals(true, resourceClosed)
  }

  @Test
  fun `cancellation from retry predicate is not swallowed or reported as task failure`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val events = mutableListOf<StoreEvent>()
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "retry-predicate-cancel",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        runAsync(
          key = "retry",
          retryPolicy = RetryPolicy(maxAttempts = 2, shouldRetry = { throw CancellationException("stop retry") }),
        ) {
          error("initial failure")
        }
      }
    }
    val collector = launch { store.events.collect { events += it } }

    store.send(CounterIntent.Load)
    advanceUntilIdle()

    val outcomes = events.filterIsInstance<TaskLifecycleEvent>().map { it.outcome }
    assertEquals(1, outcomes.count { it == TaskLifecycleOutcome.CANCELLED })
    assertEquals(0, outcomes.count { it == TaskLifecycleOutcome.FAILED })
    collector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `full transition traces are opt in for observers`() = runTest {
    var traceCount = 0
    val observer = object : StoreObserver {
      override fun onTransition(entry: TraceEntry) {
        traceCount += 1
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "trace-opt-in",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(observers = listOf(observer)),
    ) {
      on<CounterIntent.Increment> {
        reduce { copy(value = value + 1) }
      }
    }

    store.send(CounterIntent.Increment)
    advanceUntilIdle()

    assertEquals(0, traceCount)
    store.closeAndJoin()
  }

  @Test
  fun `runtime observers receive intents transitions and task lifecycle safely`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val received = mutableListOf<String>()
    val observer = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onIntentReceived(storeName: String, intent: EkamIntent) {
        received += "intent:${intent::class.simpleName}"
      }
      override fun onTransition(entry: TraceEntry) {
        received += "transition:${entry.storeName}"
      }
      override fun onCommandEvent(event: CommandTraceEvent) {
        received += "task:${event.outcome}"
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "observer-counter",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "load") { send(CounterIntent.Loaded(3)) }
      }
      on<CounterIntent.Loaded> { reduce { copy(value = it.value) } }
    }
    store.send(CounterIntent.Load)
    advanceUntilIdle()
    assertTrue(received.contains("intent:Load"))
    assertTrue(received.contains("transition:observer-counter"))
    assertTrue(received.contains("task:Scheduled"))
    assertTrue(received.contains("task:Executed"))
    store.closeAndJoin()
  }

  @Test
  fun `bounded intent queue reports overload instead of silently growing`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val events = mutableListOf<StoreEvent>()
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "bounded-intents",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(intentBufferCapacity = 1),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }
    val collector = launch { store.events.collect { events += it } }

    assertEquals(true, store.dispatch(CounterIntent.Increment))
    assertEquals(false, store.dispatch(CounterIntent.Increment))
    advanceUntilIdle()

    assertEquals(1, store.state.value.value)
    assertEquals(1, events.filterIsInstance<IntentDroppedEvent>().size)
    collector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `terminal task failures are exposed to runtime observers`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val failures = mutableListOf<String>()
    val observer = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onTaskFailure(storeName: String, taskId: String, taskType: String, throwable: Throwable) {
        failures += "$storeName:$taskType:${throwable.message}"
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "failed-task-observer",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "remote-load") { error("service unavailable") }
      }
    }

    store.send(CounterIntent.Load)
    advanceUntilIdle()

    assertEquals(listOf("failed-task-observer:remote-load:service unavailable"), failures)
    store.closeAndJoin()
  }

  @Test
  fun `task failure mapper returns a typed intent after retry policy terminates`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "task-failure-mapping",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.Load> {
        runAsync(
          key = "load",
          retryPolicy = RetryPolicy(maxAttempts = 2, shouldRetry = { false }),
          onFailure = { CounterIntent.Loaded(-1) },
        ) {
          error("repository unavailable")
        }
      }
      on<CounterIntent.Loaded> { result -> reduce { copy(value = result.value) } }
    }

    store.send(CounterIntent.Load)
    advanceUntilIdle()

    assertEquals(-1, store.state.value.value)
    store.closeAndJoin()
  }


  @Test
  fun `concurrent closeAndJoin calls await owned child shutdown`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "concurrent-close-child",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { }
    val parent = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "concurrent-close-parent",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { }
    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.OWNED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { null },
    )

    val closers = (1..8).map {
      async(kotlinx.coroutines.Dispatchers.Default) { parent.closeAndJoin() }
    }
    closers.forEach { it.await() }

    assertFalse(parent.lifecycleJob.isActive)
    assertFalse(child.lifecycleJob.isActive)
  }



  @Test
  fun `closeAndJoin waits for child cleanup after an earlier non suspending close`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val childTaskStarted = CompletableDeferred<Unit>()
    val childCleanupFinished = CompletableDeferred<Unit>()
    val child = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "close-before-join-child",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      onClose = { childCleanupFinished.complete(Unit) },
    ) {
      on<CounterIntent.Load> {
        runAsync(key = "long-running-child-task") {
          childTaskStarted.complete(Unit)
          try {
            awaitCancellation()
          } finally {
            withContext(NonCancellable) { delay(25) }
          }
        }
      }
    }
    val parent = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "close-before-join-parent",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { }
    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.OWNED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { null },
    )

    child.send(CounterIntent.Load)
    runCurrent()
    childTaskStarted.await()

    parent.close()
    parent.closeAndJoin()

    assertTrue(childCleanupFinished.isCompleted)
    assertFalse(child.lifecycleJob.isActive)
  }



  @Test
  fun `observer cancellation exceptions cannot cancel the canonical store actor`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var transitionsObserved = 0
    val observer = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onIntentReceived(storeName: String, intent: EkamIntent) {
        throw CancellationException("observer must not cancel the actor")
      }

      override fun onTransition(entry: TraceEntry) {
        transitionsObserved++
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "observer-cancellation-isolation",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(
        dispatchers = TestDispatchers(dispatcher),
        observers = listOf(observer),
      ),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    store.send(CounterIntent.Increment)
    store.send(CounterIntent.Increment)
    advanceUntilIdle()

    assertEquals(2, store.state.value.value)
    assertEquals(2, transitionsObserved)
    assertTrue(store.lifecycleJob.isActive)
    store.closeAndJoin()
  }



  @Test
  fun `borrowed child can be reattached only after forwarding collectors stop`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "borrowed-child",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { }
    fun parent(name: String) = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = name,
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { }

    val firstParent = parent("first-parent")
    val secondParent = parent("second-parent")
    val firstConnection = firstParent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { null },
    )

    var rejected = false
    try {
      secondParent.connectChildStore(
        child = child,
        ownership = ChildStoreOwnership.BORROWED,
        mapStateToParentIntent = { null },
        mapEffectToParentIntent = { null },
      )
    } catch (_: IllegalStateException) {
      rejected = true
    }
    assertTrue(rejected)

    firstConnection.closeAndJoin()
    val secondConnection = secondParent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { null },
    )
    secondConnection.closeAndJoin()

    assertTrue(child.lifecycleJob.isActive)
    firstParent.closeAndJoin()
    secondParent.closeAndJoin()
    child.closeAndJoin()
  }

  @Test
  fun `simultaneous parent attachment grants exactly one child connection`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "single-parent-child",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { }
    val parents = (1..2).map { index ->
      ekamStore<CounterState, CounterIntent, CounterEffect>(
        name = "candidate-parent-$index",
        initialState = CounterState(),
        scope = this,
        runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      ) { }
    }
    val outcomes = parents.map { parent ->
      async(kotlinx.coroutines.Dispatchers.Default) {
        runCatching {
          parent.connectChildStore(
            child = child,
            ownership = ChildStoreOwnership.BORROWED,
            mapStateToParentIntent = { null },
            mapEffectToParentIntent = { null },
          )
        }.getOrNull()
      }
    }.map { it.await() }

    assertEquals(1, outcomes.count { it != null })
    parents.forEach { it.closeAndJoin() }
    child.closeAndJoin()
  }



  @Test
  fun `parent close racing borrowed child attachment never leaks the child connection`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    repeat(12) { index ->
      val child = ekamStore<CounterState, CounterIntent, CounterEffect>(
        name = "racing-child-$index",
        initialState = CounterState(),
        scope = this,
        runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      ) { }
      val parent = ekamStore<CounterState, CounterIntent, CounterEffect>(
        name = "racing-parent-$index",
        initialState = CounterState(),
        scope = this,
        runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      ) { }
      val start = CompletableDeferred<Unit>()
      val attach = async(kotlinx.coroutines.Dispatchers.Default) {
        start.await()
        runCatching {
          parent.connectChildStore(
            child = child,
            ownership = ChildStoreOwnership.BORROWED,
            mapStateToParentIntent = { null },
            mapEffectToParentIntent = { null },
          )
        }
      }
      val close = async(kotlinx.coroutines.Dispatchers.Default) {
        start.await()
        parent.close()
      }

      start.complete(Unit)
      val attachResult = attach.await()
      close.await()
      parent.closeAndJoin()
      assertFalse(parent.lifecycleJob.isActive)
      assertTrue(child.lifecycleJob.isActive)
      if (attachResult.isFailure) {
        assertTrue(attachResult.exceptionOrNull() is IllegalStateException)
      } else {
        assertTrue(checkNotNull(attachResult.getOrNull()).isClosed)
      }

      val replacementParent = ekamStore<CounterState, CounterIntent, CounterEffect>(
        name = "replacement-parent-$index",
        initialState = CounterState(),
        scope = this,
        runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      ) { }
      val replacement = replacementParent.connectChildStore(
        child = child,
        ownership = ChildStoreOwnership.BORROWED,
        mapStateToParentIntent = { null },
        mapEffectToParentIntent = { null },
      )
      replacement.closeAndJoin()
      replacementParent.closeAndJoin()
      child.closeAndJoin()
      assertFalse(child.lifecycleJob.isActive)
    }
  }



  @Test
  fun `a second reduce is rejected atomically and the actor continues`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "single-reduce",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<CounterIntent.DoubleReduce> {
        reduce { copy(value = 10) }
        reduce { copy(value = 20) }
      }
      on<CounterIntent.Increment> {
        reduce { copy(value = value + 1) }
      }
    }

    try {
      store.send(CounterIntent.DoubleReduce)
      throw AssertionError("Expected a second reduce call to fail")
    } catch (expected: IllegalStateException) {
      assertTrue(expected.message.orEmpty().contains("only once"))
    }
    assertEquals(0, store.state.value.value)

    store.send(CounterIntent.Increment)
    assertEquals(1, store.state.value.value)
    store.closeAndJoin()
  }

  @Test
  fun `persistence callback cancellation exception is isolated from the actor`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "persistence-cancellation",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      onStatePersisted = { throw CancellationException("sync persistence callback") },
    ) {
      on<CounterIntent.Increment> {
        reduce { copy(value = value + 1) }
      }
    }

    store.send(CounterIntent.Increment)
    store.send(CounterIntent.Increment)
    assertEquals(2, store.state.value.value)
    store.closeAndJoin()
  }


  @Test
  fun `most specific supertype handler wins regardless of registration order`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<MatchState, MatchIntent>(
      name = "specific-handler",
      initialState = MatchState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<ParentMatchIntent> {
        reduce { copy(value = value + 100) }
      }
      on<SpecificMatchIntent> {
        reduce { copy(value = value + 1) }
      }
    }

    store.send(SpecificMatch)
    assertEquals(1, store.state.value.value)
    store.closeAndJoin()
  }

  @Test
  fun `ambiguous unrelated supertype handlers fail without committing and actor continues`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<MatchState, MatchIntent>(
      name = "ambiguous-handler",
      initialState = MatchState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<RightMatchIntent> {
        reduce { copy(value = value + 200) }
      }
      on<LeftMatchIntent> {
        reduce { copy(value = value + 100) }
      }
      on<ExactMatch> {
        reduce { copy(value = value + 1) }
      }
    }

    val observedEvents = mutableListOf<StoreEvent>()
    val eventCollector = launch { store.events.collect { observedEvents += it } }
    val failure = runCatching { store.send(AmbiguousMatch) }.exceptionOrNull()
    assertTrue(failure is IllegalArgumentException)
    assertTrue(failure?.message.orEmpty().contains("Ambiguous"))
    runCurrent()
    assertTrue(observedEvents.any { it is IntentProcessingFailedEvent })
    assertEquals(0, store.state.value.value)

    store.send(ExactMatch)
    assertEquals(1, store.state.value.value)
    eventCollector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun `duplicate handler registration is rejected during store construction`() = runTest {
    val failure = runCatching {
      ekamStore<CounterState, CounterIntent, CounterEffect>(
        name = "duplicate-handler",
        initialState = CounterState(),
        scope = this,
      ) {
        on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
        on<CounterIntent.Increment> { reduce { copy(value = value + 2) } }
      }
    }.exceptionOrNull()

    assertTrue(failure is IllegalArgumentException)
    assertTrue(failure?.message.orEmpty().contains("already registered"))
  }



  @Test
  fun `slow observer cannot stall actor and bounded overflow is observable`() = runTest {
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    val observer = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onTransition(entry: TraceEntry) {
        if (entered.count == 1L) {
          entered.countDown()
          release.await(5, TimeUnit.SECONDS)
        }
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "slow-observer",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(observers = listOf(observer)),
      config = EkamStoreConfig(observerBufferCapacity = 2),
    ) {
      on<CounterIntent.Increment> {
        reduce { copy(value = value + 1) }
      }
    }

    try {
      store.send(CounterIntent.Increment)
      assertTrue("observer callback should have started", entered.await(2, TimeUnit.SECONDS))

      store.send(CounterIntent.Increment)
      store.send(CounterIntent.Increment)

      assertEquals(3, store.state.value.value)
      assertTrue(store.droppedObserverNotificationCount.value > 0L)
    } finally {
      release.countDown()
      store.closeAndJoin()
    }
  }



  @Test
  fun `state persistence restores before store exposure and writes committed snapshots`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val persisted = CopyOnWriteArrayList<CounterState>()
    val persistence = object : StatePersistence<CounterState> {
      override fun restore(defaultState: CounterState): CounterState = defaultState.copy(value = 10)
      override suspend fun persist(state: CounterState) {
        persisted += state
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "state-persistence-port",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      persistence = persistence,
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    assertEquals(10, store.state.value.value)
    store.send(CounterIntent.Increment)
    advanceUntilIdle()
    assertEquals(listOf(CounterState(value = 11)), persisted)
    store.closeAndJoin()
  }

  @Test
  fun `slow persistence cannot stall actor and conflates to latest committed snapshot`() = runTest {
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    val latestPersisted = CompletableDeferred<Unit>()
    val persisted = CopyOnWriteArrayList<CounterState>()
    val persistence = object : StatePersistence<CounterState> {
      override fun restore(defaultState: CounterState): CounterState = defaultState
      override suspend fun persist(state: CounterState) {
        if (entered.count == 1L) {
          entered.countDown()
          release.await(5, TimeUnit.SECONDS)
        }
        persisted += state
        if (state.value == 3) latestPersisted.complete(Unit)
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "slow-state-persistence",
      initialState = CounterState(),
      scope = this,
      persistence = persistence,
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    try {
      store.send(CounterIntent.Increment)
      assertTrue("persistence should have started", entered.await(2, TimeUnit.SECONDS))
      store.send(CounterIntent.Increment)
      store.send(CounterIntent.Increment)
      assertEquals(3, store.state.value.value)
    } finally {
      release.countDown()
    }

    latestPersisted.await()
    assertEquals(CounterState(value = 1), persisted.first())
    assertEquals(CounterState(value = 3), persisted.last())
    assertFalse(persisted.contains(CounterState(value = 2)))
    store.closeAndJoin()
  }



  @Test
  fun `close drains observer and persistence workers before lifecycle hooks`() = runTest {
    val order = CopyOnWriteArrayList<String>()
    val observer = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onTransition(entry: TraceEntry) {
        order += "transition"
      }

      override fun onStoreClosed(storeName: String, storeId: String) {
        order += "store-closed"
      }
    }
    val persistence = object : StatePersistence<CounterState> {
      override fun restore(defaultState: CounterState): CounterState = defaultState
      override suspend fun persist(state: CounterState) {
        order += "persisted"
      }
    }
    val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
      name = "close-drain-order",
      initialState = CounterState(),
      scope = this,
      runtime = EkamRuntime(observers = listOf(observer)),
      persistence = persistence,
      onClose = { order += "on-close" },
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }

    store.send(CounterIntent.Increment)
    store.closeAndJoin()

    assertTrue(order.indexOf("transition") >= 0)
    assertTrue(order.indexOf("persisted") >= 0)
    assertTrue(order.indexOf("store-closed") > order.indexOf("transition"))
    assertTrue(order.indexOf("on-close") > order.indexOf("persisted"))
    assertTrue(order.indexOf("on-close") > order.indexOf("store-closed"))
  }



  @Test
  fun `onStart hooks run in registration order after the store is constructed`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val starts = mutableListOf<String>()
    val store: StateStore<CounterState, CounterIntent, CounterEffect> =
      ekamStore<CounterState, CounterIntent, CounterEffect>(
        name = "startup-hooks",
        initialState = CounterState(),
        scope = this,
        runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      ) {
        on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
        onStart {
          starts += "first"
          dispatch(CounterIntent.Increment)
        }
        onStart { starts += "second" }
      }

    assertEquals(listOf("first", "second"), starts)
    runCurrent()
    assertEquals(1, store.state.value.value)
    store.closeAndJoin()
  }

}
