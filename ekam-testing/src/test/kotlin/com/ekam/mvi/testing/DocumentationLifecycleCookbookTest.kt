package com.ekam.mvi.testing

import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.RetryPolicy
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.ekamStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Executable documentation examples for retry, cancellation, child ownership, and persistence. */
class DocumentationLifecycleCookbookTest {
  private data class State(val count: Int = 0) : EkamState

  private sealed interface Intent : EkamIntent {
    data object Refresh : Intent
    data class Refreshed(val count: Int) : Intent
    data class StartLatest(val id: String) : Intent
    data object Increment : Intent
  }

  @Test
  fun retryPolicyRetriesRecoverableTaskWithinAttemptLimit() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    var attempts = 0
    val store = ekamStore<State, Intent>(
      name = "docs-retry",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      on<Intent.Refresh> {
        runAsync(
          key = "refresh",
          retryPolicy = RetryPolicy(initialDelayMs = 0L, shouldRetry = { true }),
        ) {
          attempts += 1
          if (attempts == 1) error("temporary failure")
          send(Intent.Refreshed(7))
        }
      }
      on<Intent.Refreshed> { result -> reduce { copy(count = result.count) } }
    }

    store.send(Intent.Refresh)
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
    val store = ekamStore<State, Intent>(
      name = "docs-latest",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      on<Intent.StartLatest> { request ->
        runAsync(key = "latest", policy = ConcurrencyPolicy.Latest) {
          if (request.id == "first") {
            try {
              firstStarted.complete(Unit)
              awaitCancellation()
            } finally {
              firstCancelled = true
            }
          } else {
            send(Intent.Refreshed(2))
          }
        }
      }
      on<Intent.Refreshed> { result -> reduce { copy(count = result.count) } }
    }

    store.send(Intent.StartLatest("first"))
    runCurrent()
    firstStarted.await()
    store.send(Intent.StartLatest("second"))
    advanceUntilIdle()

    assertTrue(firstCancelled)
    assertEquals(2, store.state.value.count)
    store.closeAndJoin()
  }

  @Test
  fun ownedChildProjectsStateAndClosesWithParent() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = ekamStore<State, Intent>(
      name = "docs-owned-child",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      on<Intent.Increment> { reduce { copy(count = count + 1) } }
    }
    val parent = ekamStore<State, Intent>(
      name = "docs-parent",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      on<Intent.Refreshed> { result -> reduce { copy(count = result.count) } }
      child(
        child = child,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { Intent.Refreshed(it.count) },
        mapEffectToParentIntent = { null },
      )
    }

    child.send(Intent.Increment)
    advanceUntilIdle()
    assertEquals(1, parent.state.value.count)

    parent.closeAndJoin()
    assertFalse(child.dispatch(Intent.Increment))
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
    val store = ekamStore<State, Intent>(
      name = "docs-persistence",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ) {
      persist(persistence)
      on<Intent.Increment> { reduce { copy(count = count + 1) } }
    }

    assertEquals(10, store.state.value.count)
    store.send(Intent.Increment)
    advanceUntilIdle()

    assertEquals(11, store.state.value.count)
    assertEquals(listOf(State(count = 11)), writes)
    store.closeAndJoin()
  }
}
