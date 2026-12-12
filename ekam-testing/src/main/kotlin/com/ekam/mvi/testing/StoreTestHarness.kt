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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Deterministic mutable clock for unit tests (cooldowns, trace timestamps, TTLs). */
class TestClock(private var epochMs: Long = 1_700_000_000_000L) : EkamClock {
  override fun nowEpochMillis(): Long = epochMs

  fun advanceBy(millis: Long) {
    epochMs += millis
  }

  fun set(epochMs: Long) {
    this.epochMs = epochMs
  }
}

/** Deterministic coroutine dispatcher bundle routing all work onto a [TestDispatcher]. */
class TestEkamDispatchers(
  private val dispatcher: TestDispatcher,
) : EkamDispatchers {
  override val main: CoroutineDispatcher = dispatcher
  override val io: CoroutineDispatcher = dispatcher
  override val default: CoroutineDispatcher = dispatcher
}

/**
 * Layer 1 Virtual-Time Store Test Harness DSL (ADR-006 & ADR-011).
 * Deterministically tests pure reducers, concurrency policies, RetryPolicy, and one-shot effects.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StoreTestScope<S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect>(
  val store: EkamStore<S, I, C, E>,
  private val testScope: TestScope,
  private val capturedEffects: MutableList<E>,
) {
  val currentState: S
    get() = store.state.value

  suspend fun send(intent: I) {
    store.send(intent)
  }

  fun dispatch(intent: I) {
    store.dispatch(intent)
  }

  fun advanceTimeBy(delayTimeMillis: Long) {
    testScope.advanceTimeBy(delayTimeMillis)
  }

  fun advanceUntilIdle() {
    testScope.advanceUntilIdle()
  }

  fun assertState(message: String = "State assertion failed", predicate: (S) -> Boolean) {
    assertTrue("$message. Actual state: $currentState", predicate(currentState))
  }

  fun assertStateEquals(expected: S) {
    assertEquals(expected, currentState)
  }

  fun assertEffects(vararg expected: E) {
    assertEquals(expected.toList(), capturedEffects.toList())
    capturedEffects.clear()
  }

  fun assertNoEffects() {
    assertTrue("Expected no effects, but received: $capturedEffects", capturedEffects.isEmpty())
  }
}

@OptIn(ExperimentalCoroutinesApi::class)
suspend fun <S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> EkamStore<S, I, C, E>.test(
  testScope: TestScope,
  block: suspend StoreTestScope<S, I, C, E>.() -> Unit,
) {
  val capturedEffects = mutableListOf<E>()
  val collectorJob = testScope.backgroundScope.launch {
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
