package com.ekam.mvi.testing

import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.TaskRetryPolicy
import com.ekam.mvi.core.createStateStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration

/** Executable documentation examples for retry, cancellation, composition, and persistence. */
@OptIn(ExperimentalCoroutinesApi::class)
class DocumentationLifecycleCookbookTest {
  private data class State(val count: Int = 0)

  private sealed interface Action {
    data object Refresh : Action
    data class StartLatest(val id: String) : Action
    data object Increment : Action
  }

  @Test
  fun retryPolicyRetriesRecoverableTaskWithinAttemptLimit() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var attempts = 0
    val store = createStateStore<State, Action>(
      name = "docs-retry",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      on<Action.Refresh> {
        task(
          key = "refresh",
          retry = TaskRetryPolicy(maxAttempts = 3, initialDelay = Duration.ZERO, shouldRetry = { true }),
        ) {
          attempts += 1
          if (attempts == 1) error("temporary failure")
          update { copy(count = 7) }
        }
      }
    }

    store.send(Action.Refresh)
    advanceUntilIdle()

    assertEquals(2, attempts)
    assertEquals(7, store.state.value.count)
    store.closeAndJoin()
  }

  @Test
  fun latestPolicyCancelsSupersededTaskAndKeepsNewestResult() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val firstStarted = CompletableDeferred<Unit>()
    var firstCancelled = false
    val store = createStateStore<State, Action>(
      name = "docs-latest",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      on<Action.StartLatest> { request ->
        task(key = "latest", mode = TaskMode.Latest) {
          if (request.id == "first") {
            try {
              firstStarted.complete(Unit)
              awaitCancellation()
            } finally {
              firstCancelled = true
            }
          } else {
            update { copy(count = 2) }
          }
        }
      }
    }

    store.send(Action.StartLatest("first"))
    runCurrent()
    firstStarted.await()
    store.send(Action.StartLatest("second"))
    advanceUntilIdle()

    assertTrue(firstCancelled)
    assertEquals(2, store.state.value.count)
    store.closeAndJoin()
  }

  @Test
  fun ownedChildStoreComposesViaObserveAndClosesWithParent() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = createStateStore<State, Action>(
      name = "docs-owned-child",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      on<Action.Increment> { update { copy(count = count + 1) } }
    }
    val parent = createStateStore<State, Action>(
      name = "docs-parent",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
      onClose = { child.close() },
    ) {
      observe(child.state, name = "child-state") { childState ->
        update { copy(count = childState.count) }
      }
    }

    child.send(Action.Increment)
    advanceUntilIdle()
    assertEquals(1, parent.state.value.count)

    parent.closeAndJoin()
    assertFalse(child.dispatch(Action.Increment))
  }

  @Test
  fun persistenceRestoresBeforeExposureAndWritesCommittedSnapshot() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val writes = mutableListOf<State>()
    val persistence = object : StatePersistence<State> {
      override fun restore(defaultState: State): State = defaultState.copy(count = 10)
      override suspend fun persist(state: State) {
        writes += state
      }
    }
    val store = createStateStore<State, Action>(
      name = "docs-persistence",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
      persistence = persistence,
    ) {
      on<Action.Increment> { update { copy(count = count + 1) } }
    }

    assertEquals(10, store.state.value.count)
    store.send(Action.Increment)
    advanceUntilIdle()

    assertEquals(11, store.state.value.count)
    assertEquals(listOf(State(count = 11)), writes)
    store.closeAndJoin()
  }
}
