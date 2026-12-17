package com.ekam.mvi.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Compile-and-behavior test for the canonical, consumer-visible Ekam 1.0 API. */
@OptIn(ExperimentalCoroutinesApi::class)
class EkamPublicApiTest {
  private data class State(val count: Int = 0) : EkamState
  private sealed interface Intent : EkamIntent {
    data object Increment : Intent
    data object DoubleReduce : Intent
  }
  private sealed interface Effect : EkamEffect {
    data object ReachedLimit : Effect
  }

  @Test
  fun canonicalStoreDslCompilesAndCommitsStateAndEffects() = runTest {
    val store = ekamStore<State, Intent, Effect>(
      name = "public-api-contract",
      initialState = State(),
      scope = this,
    ) {
      on<Intent.Increment> {
        reduce { copy(count = count + 1) }
        if (state.count == 1) effect(Effect.ReachedLimit)
      }
    }
    val effects = mutableListOf<Effect>()
    val collector = launch { store.effects.collect { effects += it } }

    store.send(Intent.Increment)

    assertEquals(State(count = 1), store.state.value)
    runCurrent()
    assertEquals(listOf(Effect.ReachedLimit), effects)

    collector.cancel()
    store.closeAndJoin()
  }
  @Test
  fun effectFreeStoreDoesNotRequireAnEffectMarkerType() = runTest {
    val store: EkamStore<State, Intent, Nothing> = ekamStore<State, Intent>(
      name = "effect-free-public-api",
      initialState = State(),
      scope = this,
    ) {
      on<Intent.Increment> {
        reduce { copy(count = count + 1) }
      }
    }

    store.send(Intent.Increment)
    assertEquals(State(count = 1), store.state.value)
    store.closeAndJoin()
  }

}
