package com.ekam.mvi.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EkamStoreHardeningTest {
  private class TestDispatchers(private val dispatcher: kotlinx.coroutines.test.TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
  }

  private data class State(val count: Int = 0) : EkamState

  private sealed interface Intent : EkamIntent {
    data object Increment : Intent
    data object NoOp : Intent
    data class Add(val amount: Int) : Intent
    data class RunDynamic(val key: String) : Intent
    data class StartSequential(val id: String) : Intent
    data object StartFailureThenSuccess : Intent
    data object StartFailingTask : Intent
    data class StartChained(val policy: ConcurrencyPolicy) : Intent
    data class TaskResult(val policy: ConcurrencyPolicy, val stage: Int) : Intent
  }

  private sealed interface Effect : EkamEffect {
    data object Signal : Effect
  }

  private data class ChildState(val value: Int = 0) : EkamState
  private sealed interface ChildIntent : EkamIntent {
    data object Emit : ChildIntent
  }
  private sealed interface ChildEffect : EkamEffect {
    data object SignalParent : ChildEffect
  }

  @Test
  fun `dispatch preserves FIFO commits and unchanged state keeps the same snapshot`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val snapshots = mutableListOf<Int>()
    val observer = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onTransition(entry: TraceEntry) {
        snapshots += (entry.stateSnapshot as State).count
      }
    }
    val store = ekamStore<State, Intent, Effect>(
      name = "fifo-hardening",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
    ) {
      on<Intent.Add> { request -> reduce { copy(count = count + request.amount) } }
      on<Intent.NoOp> { reduce { copy(count = count) } }
    }

    var expected = 0
    val expectedSnapshots = mutableListOf<Int>()
    for (amount in 1..40) {
      expected += amount
      store.dispatch(Intent.Add(amount))
      expectedSnapshots += expected
      if (amount % 10 == 0) {
        store.dispatch(Intent.NoOp)
        expectedSnapshots += expected
      }
    }
    advanceUntilIdle()

    assertEquals(expected, store.state.value.count)
    assertEquals(expectedSnapshots, snapshots)
    store.closeAndJoin()
  }

  @Test
  fun `event source reconnects after a transient failure and emits typed intent`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var attempts = 0
    val source = eventSource<Intent>(
      name = "transient-source",
      mode = SubscriptionMode.AlwaysActive,
      retryPolicy = EventSourceRetryPolicy(maxAttempts = 2, initialDelayMs = 0L),
      provider = {
        attempts++
        if (attempts == 1) flow { throw IllegalStateException("temporary disconnect") }
        else flowOf(Intent.Increment)
      },
    )
    val store = ekamStore<State, Intent, Effect>(
      name = "source-retry",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      source(source)
      on<Intent.Increment> { reduce { copy(count = count + 1) } }
    }

    advanceUntilIdle()

    assertEquals(2, attempts)
    assertEquals(1, store.state.value.count)
    store.closeAndJoin()
  }

  @Test
  fun `event source recovery mapper feeds a typed intent back to the actor`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val source = eventSource<Intent>(
      name = "recovering-source",
      mode = SubscriptionMode.AlwaysActive,
      onError = { Intent.Increment },
      provider = { flow { throw IllegalStateException("source failed") } },
    )
    val store = ekamStore<State, Intent, Effect>(
      name = "source-recovery",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      source(source)
      on<Intent.Increment> { reduce { copy(count = count + 1) } }
    }

    advanceUntilIdle()

    assertEquals(1, store.state.value.count)
    store.closeAndJoin()
  }

  @Test
  fun `send after close fails instead of acknowledging an unprocessed intent`() = runTest {
    val store = ekamStore<State, Intent, Effect>(
      name = "send-after-close",
      initialState = State(),
      scope = this,
    ) { on<Intent.Increment> { reduce { copy(count = count + 1) } } }
    store.closeAndJoin()

    val failure = runCatching { store.send(Intent.Increment) }.exceptionOrNull()
    assertTrue(failure is IllegalStateException)
    assertEquals(0, store.state.value.count)
  }

  @Test
  fun `throwing observer cannot block later observers or committed transitions`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var laterObserverCalls = 0
    val throwing = object : StoreObserver {
      override fun onIntentReceived(storeName: String, storeId: String, intent: EkamIntent) {
        error("diagnostic observer failed")
      }
    }
    val later = object : StoreObserver {
      override fun onIntentReceived(storeName: String, storeId: String, intent: EkamIntent) {
        laterObserverCalls++
      }
    }
    val store = ekamStore<State, Intent, Effect>(
      name = "observer-isolation",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(throwing, later)),
    ) { on<Intent.Increment> { reduce { copy(count = count + 1) } } }

    store.send(Intent.Increment)
    advanceUntilIdle()

    assertEquals(1, store.state.value.count)
    assertEquals(1, laterObserverCalls)
    store.closeAndJoin()
  }

  @Test
  fun `default retry policy does not retry programming exceptions`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var attempts = 0
    var terminalFailure: Throwable? = null
    val observer = object : StoreObserver {
      override fun onTaskFailure(storeName: String, taskId: String, taskType: String, throwable: Throwable) {
        terminalFailure = throwable
      }
    }
    val store = ekamStore<State, Intent, Effect>(
      name = "no-programming-retry",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
    ) {
      on<Intent.StartFailingTask> {
        runAsync(key = "programming-error", retryPolicy = RetryPolicy(maxAttempts = 4, initialDelayMs = 0L)) {
          attempts++
          error("programming defect")
        }
      }
    }

    store.send(Intent.StartFailingTask)
    advanceUntilIdle()

    assertEquals(1, attempts)
    assertEquals("programming defect", terminalFailure?.message)
    store.closeAndJoin()
  }

  @Test
  fun `persistence failure is reported without undoing committed state`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var persistenceFailure: Throwable? = null
    val observer = object : StoreObserver {
      override fun onStatePersistenceError(storeName: String, throwable: Throwable) {
        persistenceFailure = throwable
      }
    }
    val persistence = object : StatePersistence<State> {
      override fun restore(defaultState: State): State = defaultState
      override suspend fun persist(state: State) {
        error("disk unavailable")
      }
    }
    val store = ekamStore<State, Intent, Effect>(
      name = "persistence-failure",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
    ) {
      persist(persistence)
      on<Intent.Increment> { reduce { copy(count = count + 1) } }
    }

    store.send(Intent.Increment)
    advanceUntilIdle()

    assertEquals(1, store.state.value.count)
    assertEquals("disk unavailable", persistenceFailure?.message)
    store.closeAndJoin()
  }

  @Test
  fun `child effect mapper can filter or explicitly forward child effects`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = ekamStore<ChildState, ChildIntent, ChildEffect>(
      name = "effect-child",
      initialState = ChildState(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<ChildIntent.Emit> { effect(ChildEffect.SignalParent) }
    }
    val parent = ekamStore<State, Intent, Effect>(
      name = "effect-parent",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { on<Intent.Increment> { reduce { copy(count = count + 1) } } }

    val filtering = parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { null },
    )
    child.send(ChildIntent.Emit)
    advanceUntilIdle()
    assertEquals(0, parent.state.value.count)
    filtering.closeAndJoin()

    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { Intent.Increment },
    )
    child.send(ChildIntent.Emit)
    advanceUntilIdle()
    assertEquals(1, parent.state.value.count)

    parent.closeAndJoin()
    child.closeAndJoin()
  }

  @Test
  fun `connecting a child after parent close is rejected without taking ownership`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val parent = ekamStore<State, Intent, Effect>(
      name = "closed-parent",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { }
    val child = ekamStore<State, Intent, Effect>(
      name = "unattached-child",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { on<Intent.Increment> { reduce { copy(count = count + 1) } } }
    parent.closeAndJoin()

    val failure = runCatching {
      parent.connectChildStore(child, ChildStoreOwnership.OWNED, { null }, { null })
    }.exceptionOrNull()

    assertTrue(failure is IllegalStateException)
    assertTrue(child.lifecycleJob.isActive)
    child.send(Intent.Increment)
    assertEquals(1, child.state.value.count)
    child.closeAndJoin()
  }

  @Test
  fun `WhileSubscribed source remains active when a collector returns before timeout`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var starts = 0
    var stops = 0
    val source = eventSource<Intent>(
      name = "returning-subscriber",
      mode = SubscriptionMode.WhileSubscribed(stopTimeoutMs = 100L),
      provider = {
        flow {
          starts++
          try {
            awaitCancellation()
          } finally {
            stops++
          }
        }
      },
    )
    val store = ekamStore<State, Intent, Effect>(
      name = "returning-subscriber-store",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { source(source) }

    val first = launch(dispatcher) { store.state.collect {} }
    runCurrent()
    assertEquals(1, starts)
    first.cancelAndJoin()
    advanceTimeBy(50L)
    val second = launch(dispatcher) { store.state.collect {} }
    runCurrent()
    advanceTimeBy(100L)
    runCurrent()
    assertEquals(0, stops)

    second.cancelAndJoin()
    advanceTimeBy(100L)
    runCurrent()
    assertEquals(1, stops)
    store.closeAndJoin()
  }

  @Test
  fun `dynamic task keys complete repeatedly without retaining active lanes`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<State, Intent, Effect>(
      name = "dynamic-keys",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<Intent.Increment> { reduce { copy(count = count + 1) } }
      on<Intent.RunDynamic> { request ->
        runAsync(key = request.key, policy = ConcurrencyPolicy.Latest) {
          delay(1L)
          send(Intent.Increment)
        }
      }
    }

    repeat(40) { store.dispatch(Intent.RunDynamic("dynamic-$it")) }
    advanceUntilIdle()
    assertEquals(40, store.state.value.count)
    repeat(40) { store.dispatch(Intent.RunDynamic("dynamic-$it")) }
    advanceUntilIdle()
    assertEquals(80, store.state.value.count)
    store.closeAndJoin()
  }

  @Test
  fun `Drop and Latest release keyed admission before result handler schedules same key`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val outcomes = mutableListOf<CommandOutcome>()
    val observer = object : StoreObserver {
      override fun onCommandEvent(event: CommandTraceEvent) {
        if (event.key == "chained") outcomes += event.outcome
      }
    }
    val store = ekamStore<State, Intent, Effect>(
      name = "result-chaining",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
    ) {
      on<Intent.StartChained> { request ->
        runAsync(key = "chained", policy = request.policy) {
          send(Intent.TaskResult(request.policy, 1))
        }
      }
      on<Intent.TaskResult> { result ->
        if (result.stage == 1) {
          runAsync(key = "chained", policy = result.policy) {
            send(Intent.TaskResult(result.policy, 2))
          }
        } else {
          reduce { copy(count = count + 1) }
        }
      }
    }

    store.send(Intent.StartChained(ConcurrencyPolicy.Drop))
    advanceUntilIdle()
    assertEquals(1, store.state.value.count)
    assertEquals(2, outcomes.count { it == CommandOutcome.Executed })

    store.send(Intent.StartChained(ConcurrencyPolicy.Latest))
    advanceUntilIdle()
    assertEquals(2, store.state.value.count)
    assertEquals(4, outcomes.count { it == CommandOutcome.Executed })
    assertEquals(0, outcomes.count { it == CommandOutcome.Cancelled })
    store.closeAndJoin()
  }

  @Test
  fun `closing sequential store cancels active work and discards queued tasks`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val firstStarted = CompletableDeferred<Unit>()
    val cleanupFinished = CompletableDeferred<Unit>()
    val store = ekamStore<State, Intent, Effect>(
      name = "sequential-close",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<Intent.StartSequential> { request ->
        runAsync(key = "serial", policy = ConcurrencyPolicy.Sequential) {
          if (request.id == "first") {
            firstStarted.complete(Unit)
            try {
              awaitCancellation()
            } finally {
              withContext(NonCancellable) { cleanupFinished.complete(Unit) }
            }
          } else {
            send(Intent.Increment)
          }
        }
      }
    }

    store.send(Intent.StartSequential("first"))
    runCurrent()
    assertTrue(firstStarted.isCompleted)
    store.send(Intent.StartSequential("second"))
    runCurrent()
    store.closeAndJoin()

    assertTrue(cleanupFinished.isCompleted)
    assertEquals(0, store.state.value.count)
  }

  @Test
  fun `sequential worker continues after a terminal failure mapper throws`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = ekamStore<State, Intent, Effect>(
      name = "sequential-failure-isolation",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<Intent.Increment> { reduce { copy(count = count + 1) } }
      on<Intent.StartFailureThenSuccess> {
        runAsync(
          key = "serial-errors",
          policy = ConcurrencyPolicy.Sequential,
          onFailure = { throw IllegalStateException("failure mapper crashed") },
        ) {
          error("first task failed")
        }
        runAsync(key = "serial-errors", policy = ConcurrencyPolicy.Sequential) {
          send(Intent.Increment)
        }
      }
    }

    store.send(Intent.StartFailureThenSuccess)
    advanceUntilIdle()

    assertEquals(1, store.state.value.count)
    store.closeAndJoin()
  }

  @Test
  fun `parent scope cancellation terminates the store and pending send`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val parentJob = SupervisorJob()
    val parentScope = CoroutineScope(parentJob + dispatcher)
    val store = ekamStore<State, Intent, Effect>(
      name = "parent-cancel",
      initialState = State(),
      scope = parentScope,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) { on<Intent.Increment> { reduce { copy(count = count + 1) } } }
    val pending = parentScope.async { store.send(Intent.Increment) }

    parentJob.cancel()
    runCurrent()

    assertTrue(pending.isCancelled)
    assertFalse(store.lifecycleJob.isActive)
  }

  @Test
  fun `retry delay caps exponential backoff and applies deterministic jitter`() {
    val policy = RetryPolicy(
      maxAttempts = 5,
      initialDelayMs = 100L,
      backoffMultiplier = 3.0,
      maxDelayMs = 200L,
      jitterFactor = 0.25,
    )
    assertEquals(150L, policy.computeDelayMs(baseDelayMs = 200L, randomUnit = 0.0))
    assertEquals(200L, policy.computeDelayMs(baseDelayMs = 1_000L, randomUnit = 1.0))
  }

  @Test
  fun `state diff reads public getters and treats delimiters as ordinary values`() {
    data class DiffState(val title: String, private val hidden: String) : EkamState {
      val redacted: String get() = "safe"
    }
    val before = DiffState(title = "a,b=c", hidden = "secret")
    val after = DiffState(title = "next=x,y", hidden = "different")

    val fields = StateDiffCalculator.parseFields(before)
    assertEquals("a,b=c", fields["title"])
    assertEquals("safe", fields["redacted"])
    assertNull(fields["hidden"])
    val diff = StateDiffCalculator.diff(before, after)
    assertEquals(listOf("title"), diff.map { it.field })
    assertEquals("a,b=c", diff.single().before)
    assertEquals("next=x,y", diff.single().after)
  }

}
