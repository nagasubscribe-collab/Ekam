package com.ekam.mvi.core

import com.ekam.mvi.inspector.EkamInspectorRegistry
import com.ekam.mvi.inspector.StrictModeValidator
import com.ekam.mvi.inspector.TimeTravelObserver

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, EkamExperimentalApi::class)
class EkamStoreCoreTest {

  private class TestDispatchers(private val d: TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = d
    override val io: CoroutineDispatcher = d
    override val default: CoroutineDispatcher = d
  }

  private class FixedClock(private var now: Long = 1_700_000_000_000L) : EkamClock {
    override fun nowEpochMillis(): Long = now
    fun tick(ms: Long) { now += ms }
  }

  private data class TestState(
    val log: List<String> = emptyList(),
    val childValue: Int = 0,
    val lastError: String? = null,
  ) : EkamState

  private sealed interface TestIntent : EkamIntent {
    data class RunLatest(val id: String) : TestIntent
    data class RunSequential(val id: String) : TestIntent
    data class RunDrop(val id: String) : TestIntent
    data object RunRetryable : TestIntent
    data object RunCrashing : TestIntent
    data object RunCallbackFailure : TestIntent
    data class Finished(val label: String) : TestIntent
    data class ChildUpdated(val value: Int) : TestIntent
    data class Recovered(val msg: String) : TestIntent
  }

  private sealed interface TestCommand : EkamCommand {
    data class LatestJob(val id: String) : TestCommand {
      override val concurrencyKey = "latest_key"
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
    }
    data class SeqJob(val id: String) : TestCommand {
      override val concurrencyKey = "seq_key"
      override val concurrencyPolicy = ConcurrencyPolicy.Sequential
    }
    data class DropJob(val id: String) : TestCommand {
      override val concurrencyKey = "drop_key"
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
    }
    data object FlakyJob : TestCommand {
      override val concurrencyKey = "flaky"
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val retryPolicy = RetryPolicy(
        maxAttempts = 3,
        initialDelayMs = 50L,
        backoffMultiplier = 2.0,
        shouldRetry = { it is IllegalStateException },
      )
    }
    data object BoomJob : TestCommand {
      override val concurrencyKey = "boom"
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
    }
    data object CallbackFailureJob : TestCommand {
      override val concurrencyKey = "callback_failure"
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val retryPolicy = RetryPolicy(
        maxAttempts = 2,
        shouldRetry = { throw IllegalArgumentException("retry predicate failed") },
      )
    }
  }

  private sealed interface TestEffect : EkamEffect {
    data class Toast(val message: String) : TestEffect
  }

  private data class CounterState(val n: Int = 0) : EkamState
  private sealed interface CounterIntent : EkamIntent {
    data object Inc : CounterIntent
  }

  private val reducer = Reducer<TestState, TestIntent, TestCommand, TestEffect> { state, intent ->
    when (intent) {
      is TestIntent.RunLatest -> state.withCommand(TestCommand.LatestJob(intent.id))
      is TestIntent.RunSequential -> state.withCommand(TestCommand.SeqJob(intent.id))
      is TestIntent.RunDrop -> state.withCommand(TestCommand.DropJob(intent.id))
      TestIntent.RunRetryable -> state.withCommand(TestCommand.FlakyJob)
      TestIntent.RunCrashing -> state.withCommand(TestCommand.BoomJob)
      TestIntent.RunCallbackFailure -> state.withCommand(TestCommand.CallbackFailureJob)
      is TestIntent.Finished -> state.copy(log = state.log + intent.label)
        .withEffect(TestEffect.Toast(intent.label))
      is TestIntent.ChildUpdated -> state.copy(childValue = intent.value).noChange()
      is TestIntent.Recovered -> state.copy(lastError = intent.msg).noChange()
    }
  }

  @Test
  fun `ConcurrencyPolicy Latest cancels stale work and completes only newest`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      val handler = object : EffectHandler<TestCommand, TestIntent> {
        override suspend fun handle(command: TestCommand, emit: suspend (TestIntent) -> Unit) {
          if (command is TestCommand.LatestJob) {
            delay(200)
            emit(TestIntent.Finished("latest:${command.id}"))
          }
        }
      }

      val store = LegacyEkamStore(
        name = "LatestTestStore",
        initialState = TestState(),
        reducer = reducer,
        effectHandler = handler,
        parentScope = this,
        dispatchers = TestDispatchers(dispatcher),
        clock = FixedClock(),
        enableInspector = false,
      )

      store.dispatch(TestIntent.RunLatest("1"))
      runCurrent()
      advanceTimeBy(50)
      store.dispatch(TestIntent.RunLatest("2"))
      runCurrent()
      advanceTimeBy(50)
      store.dispatch(TestIntent.RunLatest("3"))
      runCurrent()
      advanceUntilIdle()

      assertEquals(listOf("latest:3"), store.state.value.log)
      store.close()
    }
  }

  @Test
  fun `ConcurrencyPolicy Sequential executes in strict FIFO order and Drop ignores busy calls`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      val handler = object : EffectHandler<TestCommand, TestIntent> {
        override suspend fun handle(command: TestCommand, emit: suspend (TestIntent) -> Unit) {
          when (command) {
            is TestCommand.SeqJob -> {
              delay(100)
              emit(TestIntent.Finished("seq:${command.id}"))
            }
            is TestCommand.DropJob -> {
              delay(150)
              emit(TestIntent.Finished("drop:${command.id}"))
            }
            else -> Unit
          }
        }
      }

      val store = LegacyEkamStore(
        name = "SeqDropStore",
        initialState = TestState(),
        reducer = reducer,
        effectHandler = handler,
        parentScope = this,
        dispatchers = TestDispatchers(dispatcher),
        clock = FixedClock(),
        enableInspector = false,
      )

      store.dispatch(TestIntent.RunSequential("A"))
      store.dispatch(TestIntent.RunSequential("B"))
      store.dispatch(TestIntent.RunDrop("first"))
      runCurrent()
      advanceTimeBy(20)
      store.dispatch(TestIntent.RunDrop("double_tap_ignored"))
      runCurrent()
      advanceUntilIdle()

      assertTrue("Actual log: ${store.state.value.log}", store.state.value.log.contains("seq:A"))
      assertTrue("Actual log: ${store.state.value.log}", store.state.value.log.contains("seq:B"))
      assertTrue(store.state.value.log.indexOf("seq:A") < store.state.value.log.indexOf("seq:B"))
      assertTrue("Actual log: ${store.state.value.log}", store.state.value.log.contains("drop:first"))
      assertFalse(store.state.value.log.contains("drop:double_tap_ignored"))
      store.close()
    }
  }

  @Test
  fun `RetryPolicy retries transient failures and onError shields crashes`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
      var attempts = 0
      val handler = object : EffectHandler<TestCommand, TestIntent> {
        override suspend fun handle(command: TestCommand, emit: suspend (TestIntent) -> Unit) {
          when (command) {
            TestCommand.FlakyJob -> {
              attempts++
              if (attempts < 3) error("transient-$attempts")
              emit(TestIntent.Finished("recovered-on-$attempts"))
            }
            TestCommand.BoomJob -> throw IllegalStateException("fatal boom")
            else -> Unit
          }
        }

        override fun onError(command: TestCommand, throwable: Throwable): TestIntent =
          TestIntent.Recovered(throwable.message ?: "unknown")
      }

      val store = LegacyEkamStore(
        name = "RetryCrashStore",
        initialState = TestState(),
        reducer = reducer,
        effectHandler = handler,
        parentScope = this,
        dispatchers = TestDispatchers(dispatcher),
        clock = FixedClock(),
        enableInspector = false,
      )

      val effects = mutableListOf<TestEffect>()
      val effectJob = launch(dispatcher) { store.effects.collect { effects += it } }

      store.dispatch(TestIntent.RunRetryable)
      store.dispatch(TestIntent.RunCrashing)
      runCurrent()
      advanceUntilIdle()

      assertEquals("State=${store.state.value}", 3, attempts)
      assertEquals(listOf("recovered-on-3"), store.state.value.log)
      assertEquals("fatal boom", store.state.value.lastError)
      assertEquals(listOf(TestEffect.Toast("recovered-on-3")), effects)

      effectJob.cancel()
      store.close()
  }

  @Test
  fun `bounded effect queue reports overflow and delivers accepted effects once`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val droppedEffects = mutableListOf<TestEffect>()
    val deliveredEffects = mutableListOf<TestEffect>()
    val totalEffects = 1_000
    val store = LegacyEkamStore(
      name = "EffectOverflowStore",
      initialState = TestState(),
      reducer = reducer,
      parentScope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      clock = FixedClock(),
      observers = listOf(object : StoreObserver {
        override fun onEffectDropped(storeName: String, effect: EkamEffect) {
          droppedEffects += effect as TestEffect
        }
      }),
      enableInspector = false,
    )

    repeat(totalEffects) { index ->
      store.dispatch(TestIntent.Finished("effect-$index"))
    }
    runCurrent()

    val collector = launch(dispatcher) {
      store.effects.collect { deliveredEffects += it }
    }
    runCurrent()
    store.close()
    runCurrent()
    collector.join()

    assertTrue("Expected bounded buffer overflow to be observable", droppedEffects.isNotEmpty())
    assertEquals(totalEffects, deliveredEffects.size + droppedEffects.size)
    assertEquals(totalEffects, (deliveredEffects + droppedEffects).map { (it as TestEffect.Toast).message }.toSet().size)
  }

  @Test
  fun `observer CancellationException fails one intent without killing the actor`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var receivedIntents = 0
    val store = LegacyEkamStore(
      name = "ObserverCancellationStore",
      initialState = TestState(),
      reducer = reducer,
      parentScope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      clock = FixedClock(),
      observers = listOf(object : StoreObserver {
        override fun onIntentReceived(storeName: String, intent: EkamIntent) {
          receivedIntents++
          if (receivedIntents == 1) {
            throw kotlinx.coroutines.CancellationException("observer callback cancellation")
          }
        }
      }),
      enableInspector = false,
    )

    val firstFailure = runCatching { store.send(TestIntent.Finished("first")) }.exceptionOrNull()
    assertTrue(firstFailure is kotlinx.coroutines.CancellationException)
    assertEquals(emptyList<String>(), store.state.value.log)

    store.send(TestIntent.Finished("second"))
    assertEquals(listOf("second"), store.state.value.log)
    assertEquals(2, receivedIntents)
    store.close()
  }

  @Test
  fun `retry predicate and error callback failures are reported without escaping command job`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var observedFailure: Throwable? = null
    val observer = object : StoreObserver {
      override fun onTaskFailure(storeName: String, taskId: String, taskType: String, throwable: Throwable) {
        observedFailure = throwable
      }
    }
    val handler = object : EffectHandler<TestCommand, TestIntent> {
      override suspend fun handle(command: TestCommand, emit: suspend (TestIntent) -> Unit) {
        if (command == TestCommand.CallbackFailureJob) error("original command failure")
      }

      override fun onError(command: TestCommand, throwable: Throwable): TestIntent? {
        if (command == TestCommand.CallbackFailureJob) {
          throw IllegalStateException("error callback failed")
        }
        return null
      }
    }
    val store = LegacyEkamStore(
      name = "CallbackFailureStore",
      initialState = TestState(),
      reducer = reducer,
      effectHandler = handler,
      parentScope = this,
      dispatchers = TestDispatchers(dispatcher),
      clock = FixedClock(),
      observers = listOf(observer),
      enableInspector = false,
    )

    store.dispatch(TestIntent.RunCallbackFailure)
    advanceUntilIdle()

    val failure = requireNotNull(observedFailure)
    assertEquals("original command failure", failure.message)
    assertEquals(2, failure.suppressed.size)
    assertEquals("retry predicate failed", failure.suppressed[0].message)
    assertEquals("error callback failed", failure.suppressed[1].message)
    assertTrue(store.state.value.log.isEmpty())
    store.close()
  }

  @Test
  fun `event source provider and recovery callback failures are reported without stopping the store`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var observedFailure: Throwable? = null
    val observer = object : StoreObserver {
      override fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) {
        observedFailure = throwable
      }
    }
    val source = eventSource<TestIntent>(
      name = "synchronous-provider-failure",
      mode = SubscriptionMode.AlwaysActive,
      onError = { throw IllegalStateException("recovery mapper failed") },
      provider = { throw IllegalArgumentException("provider failed before returning a Flow") },
    )
    val store = LegacyEkamStore(
      name = "EventSourceFailureStore",
      initialState = TestState(),
      reducer = reducer,
      parentScope = this,
      dispatchers = TestDispatchers(dispatcher),
      clock = FixedClock(),
      eventSources = listOf(source),
      observers = listOf(observer),
      enableInspector = false,
    )

    runCurrent()

    val failure = requireNotNull(observedFailure)
    assertEquals("provider failed before returning a Flow", failure.message)
    assertEquals(1, failure.suppressed.size)
    assertEquals("recovery mapper failed", failure.suppressed.single().message)

    store.send(TestIntent.Finished("intent-actor-alive"))
    assertEquals(listOf("intent-actor-alive"), store.state.value.log)
    store.close()
  }


  @Test
  fun `WhileSubscribed event source stops after timeout and restarts for a new collector`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var starts = 0
    var stops = 0
    val source = eventSource<TestIntent>(
      name = "lifecycle-source",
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
    val store = LegacyEkamStore(
      name = "EventSourceLifecycleStore",
      initialState = TestState(),
      reducer = reducer,
      parentScope = this,
      dispatchers = TestDispatchers(dispatcher),
      clock = FixedClock(),
      eventSources = listOf(source),
      enableInspector = false,
    )

    val firstCollector = launch(dispatcher) { store.state.collect {} }
    runCurrent()
    assertEquals(1, starts)
    assertEquals(0, stops)

    firstCollector.cancel()
    runCurrent()
    advanceTimeBy(99L)
    runCurrent()
    assertEquals(0, stops)
    advanceTimeBy(1L)
    runCurrent()
    assertEquals(1, stops)

    val secondCollector = launch(dispatcher) { store.state.collect {} }
    runCurrent()
    assertEquals(2, starts)
    assertEquals(1, stops)

    secondCollector.cancel()
    runCurrent()
    advanceTimeBy(100L)
    runCurrent()
    assertEquals(2, stops)
    store.close()
  }


  @Test
  fun `Tier-1 SimpleEkamStore connects cleanly to parent and TimeTravel exports AI JSON`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val clock = FixedClock()

    val child = legacyEkamStore<CounterState, CounterIntent, NoEffect>(
      name = "ChildCounter",
      initialState = CounterState(1),
      scope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      clock = clock,
      enableInspector = false,
    ) {
      on<CounterIntent.Inc> { reduce { copy(n = n + 1) } }
    }

    val parent = LegacyEkamStore(
      name = "ParentTraceStore",
      initialState = TestState(),
      reducer = reducer,
      effectHandler = object : EffectHandler<TestCommand, TestIntent> {
        override suspend fun handle(command: TestCommand, emit: suspend (TestIntent) -> Unit) = Unit
      },
      parentScope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      clock = clock,
      enableInspector = true,
    )
    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.OWNED,
      mapStateToParentIntent = { TestIntent.ChildUpdated(it.n) },
      mapEffectToParentIntent = { null },
    )

    child.dispatch(CounterIntent.Inc)
    runCurrent()
    advanceUntilIdle()

    assertEquals(2, parent.state.value.childValue)
    val json = EkamInspectorRegistry.stores.value["ParentTraceStore"]!!.observer.exportTraceJson()
    assertTrue(json.contains("ParentTraceStore"))
    assertTrue(json.contains("ChildUpdated"))

    parent.close()
  }

  @Test
  fun `BORROWED child remains usable after connection close`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = legacyEkamStore<CounterState, CounterIntent, NoEffect>(
      name = "BorrowedChild",
      initialState = CounterState(1),
      scope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      enableInspector = false,
    ) {
      on<CounterIntent.Inc> { reduce { copy(n = n + 1) } }
    }
    val parent = LegacyEkamStore(
      name = "BorrowedParent",
      initialState = TestState(),
      reducer = reducer,
      parentScope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      enableInspector = false,
    )
    val connection = parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { TestIntent.ChildUpdated(it.n) },
      mapEffectToParentIntent = { null },
    )

    connection.closeAndJoin()
    assertTrue(connection.isClosed)
    child.dispatch(CounterIntent.Inc)
    runCurrent()
    assertEquals(2, child.state.value.n)

    parent.close()
    child.close()
  }

  @Test
  fun `OWNED child closes with connection and repeated close is safe`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = legacyEkamStore<CounterState, CounterIntent, NoEffect>(
      name = "OwnedChild",
      initialState = CounterState(1),
      scope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      enableInspector = false,
    ) {
      on<CounterIntent.Inc> { reduce { copy(n = n + 1) } }
    }
    val parent = LegacyEkamStore(
      name = "OwnedParent",
      initialState = TestState(),
      reducer = reducer,
      parentScope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      enableInspector = false,
    )
    val connection = parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.OWNED,
      mapStateToParentIntent = { TestIntent.ChildUpdated(it.n) },
      mapEffectToParentIntent = { null },
    )

    connection.close()
    connection.close()
    connection.closeAndJoin()
    child.dispatch(CounterIntent.Inc)
    runCurrent()
    assertEquals(1, child.state.value.n)
    assertTrue(connection.isClosed)
    parent.close()
  }

  @Test
  fun `child projection failures are reported without cancelling parent store`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val failures = mutableListOf<Throwable>()
    val child = legacyEkamStore<CounterState, CounterIntent, NoEffect>(
      name = "FailingProjectionChild",
      initialState = CounterState(1),
      scope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      enableInspector = false,
    ) {
      on<CounterIntent.Inc> { reduce { copy(n = n + 1) } }
    }
    val parent = LegacyEkamStore(
      name = "ProjectionFailureParent",
      initialState = TestState(),
      reducer = reducer,
      parentScope = backgroundScope,
      dispatchers = TestDispatchers(dispatcher),
      enableInspector = false,
    )
    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { error("projection failed") },
      mapEffectToParentIntent = { null },
      onFailure = {
        failures += it
        throw IllegalStateException("diagnostic callback failed")
      },
    )
    runCurrent()
    assertEquals(1, failures.size)

    parent.dispatch(TestIntent.Finished("parent-still-active"))
    runCurrent()
    assertEquals(listOf("parent-still-active"), parent.state.value.log)
    parent.close()
    child.close()
  }

  @Test
  fun `PagedState and Loadable helpers compute pagination transitions cleanly`() {
    val initial = PagedState<String>().beginInitial()
    assertTrue(initial.initialLoad.isLoading)
    val page1 = initial.onInitialLoaded(listOf("A", "B"), cursor = "2")
    assertEquals(listOf("A", "B"), page1.items)
    assertTrue(page1.canLoadMore)
    val page2 = page1.beginAppend().onAppendLoaded(listOf("C"), cursor = null)
    assertEquals(listOf("A", "B", "C"), page2.items)
    assertFalse(page2.canLoadMore)

    val loadable: Loadable<Int> = Loadable.Success(10)
    assertEquals(10, loadable.dataOrNull())
    val refreshing = loadable.toLoading()
    assertEquals(10, refreshing.dataOrNull())
  }
}
