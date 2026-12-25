package com.ekam.mvi.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EkamStoreConformanceTest {

  private class TestDispatchers(private val d: TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = d
    override val io: CoroutineDispatcher = d
    override val default: CoroutineDispatcher = d
  }

  private data class State(
    val status: String = "idle",
    val log: List<String> = emptyList(),
  )

  private sealed interface Action {
    data class LatestRun(val id: String, val shouldFail: Boolean = false) : Action
    data class DropRun(val id: String, val shouldFail: Boolean = false, val scheduleRecoveryInOnError: Boolean = false) : Action
    data class SeqRun(val id: Int) : Action
    data class BlockActor(val tag: String) : Action
  }

  private abstract class AbstractBaseAction {
    data object Concrete : AbstractBaseAction()
  }

  @Test
  fun `TaskMode Latest cancels failing task before queued onError can ghost-write over newer task`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val taskAStarted = CompletableDeferred<Unit>()
    val allowTaskAFail = CompletableDeferred<Unit>()
    val taskBStarted = CompletableDeferred<Unit>()
    val allowTaskBFinish = CompletableDeferred<Unit>()
    var staleOnErrorRan = false

    val store = createStateStore<State, Action>(
      name = "LatestOnErrorRaceStore",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<Action.LatestRun> { action ->
        update { copy(status = "running:${action.id}") }
        task(
          key = "search",
          mode = TaskMode.Latest,
          onError = { failure ->
            if (action.id == "A") staleOnErrorRan = true
            update { copy(status = "error:${action.id}:${failure.message}", log = log + "err:${action.id}") }
          },
        ) {
          if (action.id == "A") {
            taskAStarted.complete(Unit)
            allowTaskAFail.await()
            throw IllegalStateException("stale-A-boom")
          } else {
            taskBStarted.complete(Unit)
            allowTaskBFinish.await()
            update { copy(status = "ok:${action.id}", log = log + "ok:${action.id}") }
          }
        }
      }
    }

    // Start Task A
    store.send(Action.LatestRun("A", shouldFail = true))
    runCurrent()
    taskAStarted.await()

    // Let Task A fail AND simultaneously enqueue Task B BEFORE the actor processes Task A's TaskError.
    // Because admission is still held by Task A until actor runs processTaskError, Task B MUST cancel Task A.
    allowTaskAFail.complete(Unit)
    store.dispatch(Action.LatestRun("B", shouldFail = false))
    runCurrent()
    taskBStarted.await()

    allowTaskBFinish.complete(Unit)
    advanceUntilIdle()

    assertFalse("Superseded Task A's onError must never ghost-write state", staleOnErrorRan)
    assertEquals("ok:B", store.state.value.status)
    assertEquals(listOf("ok:B"), store.state.value.log)
    store.closeAndJoin()
  }

  @Test
  fun `TaskMode Drop keeps admission until onError runs and preserves recovery task lock`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val taskAStarted = CompletableDeferred<Unit>()
    val allowTaskAFail = CompletableDeferred<Unit>()
    val recoveryStarted = CompletableDeferred<Unit>()
    val allowRecoveryFinish = CompletableDeferred<Unit>()
    var duplicateRan = false
    var thirdTapRan = false

    val store = createStateStore<State, Action>(
      name = "DropOnErrorStore",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<Action.DropRun> { action ->
        task(
          key = "submit",
          mode = TaskMode.Drop,
          onError = { _ ->
            update { copy(log = log + "onError:${action.id}") }
            if (action.scheduleRecoveryInOnError) {
              task(key = "submit", mode = TaskMode.Drop) {
                recoveryStarted.complete(Unit)
                allowRecoveryFinish.await()
                update { copy(status = "recovered", log = log + "recovered") }
              }
            }
          },
        ) {
          when (action.id) {
            "A" -> {
              taskAStarted.complete(Unit)
              allowTaskAFail.await()
              throw IllegalStateException("submit-failed")
            }
            "dup-while-failing" -> duplicateRan = true
            "third-during-recovery" -> thirdTapRan = true
          }
        }
      }
    }

    store.send(Action.DropRun("A", shouldFail = true, scheduleRecoveryInOnError = true))
    runCurrent()
    taskAStarted.await()

    // Unblock Task A's failure and immediately enqueue a duplicate tap before Task A's TaskError runs.
    allowTaskAFail.complete(Unit)
    store.dispatch(Action.DropRun("dup-while-failing"))
    runCurrent()
    recoveryStarted.await()

    // Recovery task launched from onError must hold its own Drop lock even after Task A's finally finishes.
    store.send(Action.DropRun("third-during-recovery"))
    runCurrent()

    allowRecoveryFinish.complete(Unit)
    advanceUntilIdle()

    assertFalse("Duplicate tap before onError must be dropped", duplicateRan)
    assertFalse("Duplicate tap during recovery task must be dropped", thirdTapRan)
    assertEquals("recovered", store.state.value.status)
    assertEquals(listOf("onError:A", "recovered"), store.state.value.log)
    store.closeAndJoin()
  }

  @Test
  fun `observe onError suspends under full actor queue instead of silently dropping`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val failNow = CompletableDeferred<Unit>()
    val streamStarted = CompletableDeferred<Unit>()

    val store = createStateStore<State, Action>(
      name = "ObserveBackpressureStore",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(actionBufferCapacity = 1),
    ) {
      observe(
        flow = flow<Int> {
          streamStarted.complete(Unit)
          failNow.await()
          throw IllegalStateException("stream-disconnected")
        },
        name = "live-feed",
        onError = { failure ->
          update { copy(status = "observed-error:${failure.message}", log = log + "obs-err") }
        },
      ) {
        update { copy(log = log + "item:$it") }
      }

      on<Action.BlockActor> { action ->
        update { copy(log = log + "blk:${action.tag}") }
      }
    }

    runCurrent()
    streamStarted.await()

    // Saturate the 1-slot actor buffer before triggering the stream failure.
    assertTrue(store.dispatch(Action.BlockActor("1")))
    failNow.complete(Unit)
    advanceUntilIdle()

    assertEquals("observed-error:stream-disconnected", store.state.value.status)
    assertEquals(listOf("blk:1", "obs-err"), store.state.value.log)
    store.closeAndJoin()
  }

  @Test
  fun `on rejects abstract and interface action types and includes store name in errors`() = runTest {
    val interfaceError = assertThrows(IllegalArgumentException::class.java) {
      createStateStore<State, Action>(
        name = "CheckoutStore",
        initialState = State(),
        scope = this,
      ) {
        on<Action> { update { copy(status = "never") } }
      }
    }
    assertTrue(interfaceError.message.orEmpty().contains("CheckoutStore"))
    assertTrue(interfaceError.message.orEmpty().contains("concrete"))

    val abstractError = assertThrows(IllegalArgumentException::class.java) {
      createStateStore<State, AbstractBaseAction>(
        name = "ProfileStore",
        initialState = State(),
        scope = this,
      ) {
        on<AbstractBaseAction> { update { copy(status = "never") } }
      }
    }
    assertTrue(abstractError.message.orEmpty().contains("ProfileStore"))
    assertTrue(abstractError.message.orEmpty().contains("concrete"))

    val duplicateError = assertThrows(IllegalArgumentException::class.java) {
      createStateStore<State, Action>(
        name = "CartStore",
        initialState = State(),
        scope = this,
      ) {
        on<Action.SeqRun> { }
        on<Action.SeqRun> { }
      }
    }
    assertTrue(duplicateError.message.orEmpty().contains("CartStore"))
    assertTrue(duplicateError.message.orEmpty().contains("SeqRun"))
  }

  @Test
  fun `TaskMode Sequential preserves strict FIFO order and shuts down cleanly without orphaned work`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val order = mutableListOf<Int>()
    val store = createStateStore<State, Action>(
      name = "SequentialConformanceStore",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
    ) {
      on<Action.SeqRun> { action ->
        task(key = "ordered", mode = TaskMode.Sequential) {
          order += action.id
          update { copy(log = log + "seq:${action.id}") }
        }
      }
    }

    repeat(10) { idx -> store.send(Action.SeqRun(idx + 1)) }
    advanceUntilIdle()

    assertEquals((1..10).toList(), order)
    assertEquals((1..10).map { "seq:$it" }, store.state.value.log)
    store.closeAndJoin()
  }
}
