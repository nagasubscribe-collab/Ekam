package com.ekam.consumer

import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.ekamStore
import kotlinx.coroutines.CoroutineScope

private const val COUNTER_LIMIT = 10

data class CounterState(val count: Int = 0) : EkamState

sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
  data object Refresh : CounterIntent
  data class Refreshed(val count: Int) : CounterIntent
}

sealed interface CounterEffect : EkamEffect {
  data object ReachedLimit : CounterEffect
}

/** Compiles only against the Maven-published BOM and core artifact, not repository project dependencies. */
fun createExternalConsumerStore(scope: CoroutineScope): EkamStore<CounterState, CounterIntent, CounterEffect> =
  ekamStore<CounterState, CounterIntent, CounterEffect>(
    name = "external-consumer",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterIntent.Increment> {
      reduce { copy(count = count + 1) }
      if (state.count == COUNTER_LIMIT) effect(CounterEffect.ReachedLimit)
    }
    on<CounterIntent.Refreshed> { result ->
      reduce { copy(count = result.count) }
    }
    on<CounterIntent.Refresh> {
      val nextCount = state.count + 1
      runAsync(key = "refresh", policy = ConcurrencyPolicy.Latest) {
        send(CounterIntent.Refreshed(nextCount))
      }
    }
  }
