package com.ekam.mvi.testing

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.time.Duration

/**
 * Deterministic mutable [EkamClock] for unit tests.
 *
 * Allows tests to verify time-dependent behavior such as review cooldowns, trace timestamps,
 * retry windows, and cache TTLs without relying on wall-clock time or `Thread.sleep`.
 *
 * @param epochMs Initial epoch timestamp in milliseconds.
 */
class TestClock(private var epochMs: Long = 1_700_000_000_000L) : EkamClock {
  override fun nowEpochMillis(): Long = epochMs

  /**
   * Advances the virtual clock forward by [millis] milliseconds.
   *
   * @param millis Number of milliseconds to add to the current clock value.
   */
  fun advanceBy(millis: Long) {
    epochMs += millis
  }

  /**
   * Sets the virtual clock to an exact epoch timestamp in milliseconds.
   *
   * @param epochMs New epoch timestamp in milliseconds.
   */
  fun set(epochMs: Long) {
    this.epochMs = epochMs
  }
}

/**
 * Deterministic [EkamDispatchers] bundle that routes [main], [io], and [default] work onto a
 * single [TestDispatcher] so coroutine execution is fully controlled by virtual test time.
 *
 * @param dispatcher The [TestDispatcher] shared across all dispatcher roles.
 */
class TestEkamDispatchers(
  private val dispatcher: TestDispatcher,
) : EkamDispatchers {
  override val main: CoroutineDispatcher = dispatcher
  override val io: CoroutineDispatcher = dispatcher
  override val default: CoroutineDispatcher = dispatcher
}

/**
 * Layer 1 virtual-time test harness DSL for [EkamStore] (ADR-006 & ADR-011).
 *
 * Provides concise helpers to send actions, control virtual coroutine time, assert on state
 * snapshots, and verify one-shot [E] event emissions deterministically on the JVM.
 *
 * @param S Immutable state type of the store under test.
 * @param A Action type accepted by the store under test.
 * @param E One-shot event type emitted by the store under test.
 * @property store The [EkamStore] instance being exercised.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StoreTestScope<S : Any, A : Any, E : Any>(
  val store: EkamStore<S, A, E>,
  private val testScope: TestScope,
  private val capturedEvents: MutableList<E>,
) {
  /** Latest state snapshot held by [store]. */
  val currentState: S
    get() = store.state.value

  /** Suspends until [action]'s synchronous handler has committed. */
  suspend fun send(action: A) {
    store.send(action)
  }

  /** Non-blocking enqueue delegating to [EkamStore.dispatch]. */
  fun dispatch(action: A): Boolean = store.dispatch(action)

  /**
   * Advances the virtual coroutine scheduler by [delayTimeMillis] milliseconds.
   *
   * @param delayTimeMillis Virtual delay duration to advance.
   */
  fun advanceTimeBy(delayTimeMillis: Long) {
    testScope.advanceTimeBy(delayTimeMillis)
  }

  /** Advances the virtual coroutine scheduler by [duration]. */
  fun advanceTimeBy(duration: Duration) {
    testScope.advanceTimeBy(duration)
  }

  /** Drains all pending virtual-time tasks until the store and its tasks are idle. */
  fun advanceUntilIdle() {
    testScope.advanceUntilIdle()
  }

  /**
   * Asserts that [currentState] satisfies [predicate].
   *
   * @param message Failure message prefix included if [predicate] returns `false`.
   * @param predicate Condition that must hold for [currentState].
   */
  fun assertState(message: String = "State assertion failed", predicate: (S) -> Boolean) {
    assertTrue("$message. Actual state: $currentState", predicate(currentState))
  }

  /**
   * Asserts exact structural equality between [expected] and [currentState].
   *
   * @param expected Expected state snapshot.
   */
  fun assertStateEquals(expected: S) {
    assertEquals(expected, currentState)
  }

  /**
   * Asserts that the buffered one-shot events match [expected] in exact order, then clears the
   * buffer so subsequent assertions only observe newly emitted events.
   *
   * @param expected Ordered sequence of expected events since the previous assertion.
   */
  fun assertEvents(vararg expected: E) {
    assertEquals(expected.toList(), capturedEvents.toList())
    capturedEvents.clear()
  }

  /** Asserts that no unconsumed one-shot events have been emitted since the last check. */
  fun assertNoEvents() {
    assertTrue("Expected no events, but received: $capturedEvents", capturedEvents.isEmpty())
  }
}

/**
 * Runs a deterministic virtual-time test block against this [EkamStore].
 *
 * Automatically starts a background collector for [EkamStore.events], executes [block] inside a
 * [StoreTestScope], and guarantees cleanup by cancelling the collector and calling [EkamStore.closeAndJoin]
 * in a `finally` block.
 *
 * @param testScope The `runTest` [TestScope] driving virtual time.
 * @param block Test assertions and action dispatches executed against the store.
 */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun <S : Any, A : Any, E : Any> EkamStore<S, A, E>.test(
  testScope: TestScope,
  block: suspend StoreTestScope<S, A, E>.() -> Unit,
) {
  val capturedEvents = mutableListOf<E>()
  val collectorJob = testScope.backgroundScope.launch(UnconfinedTestDispatcher(testScope.testScheduler)) {
    events.collect { capturedEvents += it }
  }
  try {
    val harness = StoreTestScope(this, testScope, capturedEvents)
    harness.block()
  } finally {
    collectorJob.cancel()
    closeAndJoin()
  }
}
