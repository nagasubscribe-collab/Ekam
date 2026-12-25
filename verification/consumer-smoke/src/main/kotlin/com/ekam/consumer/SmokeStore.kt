package com.ekam.consumer

import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.createStore
import kotlinx.coroutines.CoroutineScope

private const val COUNTER_LIMIT = 10

data class CounterState(val count: Int = 0)

sealed interface CounterAction {
  data object Increment : CounterAction
  data object Refresh : CounterAction
}

sealed interface CounterEvent {
  data object ReachedLimit : CounterEvent
}

/** Compiles only against the Maven-published BOM and core artifact, not repository project dependencies. */
fun createExternalConsumerStore(scope: CoroutineScope): EkamStore<CounterState, CounterAction, CounterEvent> =
  createStore(
    name = "external-consumer",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterAction.Increment> {
      update { copy(count = count + 1) }
      if (currentState.count == COUNTER_LIMIT) emitEvent(CounterEvent.ReachedLimit)
    }
    on<CounterAction.Refresh> {
      val nextCount = currentState.count + 1
      task(key = "refresh", mode = TaskMode.Latest) {
        update { copy(count = nextCount) }
      }
    }
  }
