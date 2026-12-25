package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class EkamStoreHardeningTest {
  private class TestDispatchers(private val dispatcher: TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
  }

  private data class State(val count: Int = 0)

  private sealed interface Action {
    data class Add(val amount: Int) : Action
    data object EmitEvent : Action
    data object ThrowInHandler : Action
    data object RunTaskFailingOnCommit : Action
  }

  private sealed interface Event {
    data object Ping : Event
  }

  @Test
  fun `dispatch preserves FIFO commits and observer traces match snapshots`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val snapshots = mutableListOf<Int>()
    val observer = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onTransition(entry: TraceEntry) {
        snapshots += (entry.stateSnapshot as State).count
      }
    }
    val store = createStateStore<State, Action>(
      initialState = State(),
      scope = this,
      name = "fifo-hardening",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
    ) {
      on<Action.Add> { action -> update { copy(count = count + action.amount) } }
    }

    var expected = 0
    val expectedSnapshots = mutableListOf<Int>()
    for (amount in 1..40) {
      expected += amount
      assertTrue(store.dispatch(Action.Add(amount)))
      expectedSnapshots += expected
    }
    advanceUntilIdle()

    assertEquals(expected, store.state.value.count)
    assertEquals(expectedSnapshots, snapshots)
    store.closeAndJoin()
  }

  @Test
  fun `bounded event channel counts drops and notifies observers on overflow`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val droppedEvents = mutableListOf<Any>()
    val observer = object : StoreObserver {
      override fun onEventDropped(storeName: String, event: Any) {
        droppedEvents += event
      }
    }
    val store = createStore<State, Action, Event>(
      initialState = State(),
      scope = this,
      name = "bounded-events",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
      config = EkamStoreConfig(eventBufferCapacity = 2),
    ) {
      on<Action.EmitEvent> { emitEvent(Event.Ping) }
    }

    repeat(5) { store.send(Action.EmitEvent) }
    advanceUntilIdle()

    assertEquals(3L, store.droppedEventCount.value)
    assertEquals(3, droppedEvents.size)
    store.closeAndJoin()
  }

  @Test
  fun `handler exceptions and observer exceptions are isolated from subsequent actions`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val seenByHealthyObserver = mutableListOf<Int>()
    val failingObserver = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onTransition(entry: TraceEntry) {
        throw IllegalStateException("observer crashed")
      }
    }
    val healthyObserver = object : StoreObserver {
      override val requiresTransitionTrace: Boolean = true
      override fun onTransition(entry: TraceEntry) {
        seenByHealthyObserver += (entry.stateSnapshot as State).count
      }
    }
    val store = createStateStore<State, Action>(
      initialState = State(),
      scope = this,
      name = "exception-isolation",
      runtime = EkamRuntime(
        dispatchers = TestDispatchers(dispatcher),
        observers = listOf(failingObserver, healthyObserver),
      ),
    ) {
      on<Action.ThrowInHandler> { throw IllegalStateException("bad handler") }
      on<Action.Add> { action -> update { copy(count = count + action.amount) } }
    }

    store.dispatch(Action.ThrowInHandler)
    store.send(Action.Add(7))
    advanceUntilIdle()

    assertEquals(7, store.state.value.count)
    assertEquals(listOf(7), seenByHealthyObserver)
    store.closeAndJoin()
  }

  @Test
  fun `task commit transform failure does not retry completed async I O`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var ioExecutions = 0
    val store = createStateStore<State, Action>(
      initialState = State(),
      scope = this,
      name = "no-replay-on-commit-failure",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<Action.RunTaskFailingOnCommit> {
        task(
          key = "write",
          mode = TaskMode.Latest,
          retry = TaskRetryPolicy(
            maxAttempts = 3,
            initialDelay = 10.milliseconds,
            shouldRetry = { true },
          ),
        ) {
          ioExecutions++
          update { error("transform bug after IO") }
        }
      }
    }

    store.send(Action.RunTaskFailingOnCommit)
    advanceUntilIdle()

    assertEquals(1, ioExecutions)
    store.closeAndJoin()
  }

  @Test
  fun `close is idempotent, send after close fails, and closeAndJoin runs onClose once`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var closedCount = 0
    var observerClosedCount = 0
    val observer = object : StoreObserver {
      override fun onStoreClosed(storeName: String, storeId: String) {
        observerClosedCount++
      }
    }
    val store = createStateStore<State, Action>(
      initialState = State(),
      scope = this,
      name = "idempotent-close",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
      onClose = { closedCount++ },
    ) {
      on<Action.Add> { action -> update { copy(count = count + action.amount) } }
    }

    store.closeAndJoin()
    store.close()
    store.closeAndJoin()

    assertEquals(1, closedCount)
    assertEquals(1, observerClosedCount)
    assertFalse(store.dispatch(Action.Add(1)))

    var sendFailed = false
    try {
      store.send(Action.Add(1))
    } catch (_: IllegalStateException) {
      sendFailed = true
    }
    assertTrue(sendFailed)
  }

  @Test
  fun `persistence failures are reported to observers without crashing the actor`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val persistenceErrors = mutableListOf<String>()
    val observer = object : StoreObserver {
      override fun onStatePersistenceError(storeName: String, throwable: Throwable) {
        persistenceErrors += throwable.message.orEmpty()
      }
    }
    val failingPersistence = object : StatePersistence<State> {
      override fun restore(defaultState: State): State = defaultState
      override suspend fun persist(state: State) {
        throw IllegalStateException("disk full")
      }
    }
    val store = createStateStore<State, Action>(
      initialState = State(),
      scope = this,
      name = "persistence-isolation",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher), observers = listOf(observer)),
      persistence = failingPersistence,
    ) {
      on<Action.Add> { action -> update { copy(count = count + action.amount) } }
    }

    store.send(Action.Add(3))
    advanceUntilIdle()
    runCurrent()

    assertEquals(3, store.state.value.count)
    assertEquals(listOf("disk full"), persistenceErrors)
    store.closeAndJoin()
  }
}
