package com.ekam.mvi.testing

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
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
 * Provides concise helpers to send intents, control virtual coroutine time, assert on state
 * snapshots, and verify one-shot [EkamEffect] emissions deterministically on the JVM.
 *
 * @param S Immutable state type of the store under test.
 * @param I Intent type accepted by the store under test.
 * @param C Command type executed by the store under test.
 * @param E One-shot effect type emitted by the store under test.
 * @property store The [EkamStore] instance being exercised.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StoreTestScope<S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect>(
  val store: EkamStore<S, I, C, E>,
  private val testScope: TestScope,
  private val capturedEffects: MutableList<E>,
) {
  /** Latest [EkamState] snapshot held by [store]. */
  val currentState: S
    get() = store.state.value

  /** Suspends while submitting [intent] to the store's intent channel. */
  suspend fun send(intent: I) {
    store.send(intent)
  }

  /** Non-suspending fire-and-forget wrapper delegating to [EkamStore.dispatch]. */
  fun dispatch(intent: I) {
    store.dispatch(intent)
  }

  /**
   * Advances the virtual coroutine scheduler by [delayTimeMillis] milliseconds.
   *
   * @param delayTimeMillis Virtual delay duration to advance.
   */
  fun advanceTimeBy(delayTimeMillis: Long) {
    testScope.advanceTimeBy(delayTimeMillis)
  }

  /** Drains all pending virtual-time tasks until the store and its effect handlers are idle. */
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
   * Asserts that the buffered one-shot effects match [expected] in exact order, then clears the
   * buffer so subsequent assertions only observe newly emitted effects.
   *
   * @param expected Ordered sequence of expected effects since the previous assertion.
   */
  fun assertEffects(vararg expected: E) {
    assertEquals(expected.toList(), capturedEffects.toList())
    capturedEffects.clear()
  }

  /** Asserts that no unconsumed one-shot effects have been emitted since the last check. */
  fun assertNoEffects() {
    assertTrue("Expected no effects, but received: $capturedEffects", capturedEffects.isEmpty())
  }
}

/**
 * Runs a deterministic virtual-time test block against this [EkamStore].
 *
 * Automatically starts a background collector for [EkamStore.effects], executes [block] inside a
 * [StoreTestScope], and guarantees cleanup by cancelling the collector and calling [EkamStore.close]
 * in a `finally` block.
 *
 * @param testScope The `runTest` [TestScope] driving virtual time.
 * @param block Test assertions and intent dispatches executed against the store.
 */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun <S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> EkamStore<S, I, C, E>.test(
  testScope: TestScope,
  block: suspend StoreTestScope<S, I, C, E>.() -> Unit,
) {
  val capturedEffects = mutableListOf<E>()
  val collectorJob = testScope.backgroundScope.launch(UnconfinedTestDispatcher(testScope.testScheduler)) {
    effects.collect { capturedEffects += it }
  }
  try {
    val harness = StoreTestScope(this, testScope, capturedEffects)
    harness.block()
  } finally {
    collectorJob.cancel()
    close()
  }
}
