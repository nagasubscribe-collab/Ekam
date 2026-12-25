package com.ekam.consumer.android

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.CollectEvents
import com.ekam.mvi.android.collectState
import com.ekam.mvi.android.persist
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.createStore
import kotlinx.coroutines.CoroutineScope

private data class CounterState(val count: Int = 0)

private sealed interface CounterAction {
  data object Increment : CounterAction
}

private sealed interface CounterEvent {
  data object ReachedTen : CounterEvent
}

private object CounterStateSaver : StateSaver<CounterState> {
  override fun save(state: CounterState): Map<String, Any?> = mapOf("count" to state.count)

  override fun restore(saved: Map<String, Any?>, fallback: CounterState): CounterState =
    CounterState(count = saved["count"] as? Int ?: fallback.count)
}

private fun createPersistedCounterStore(
  scope: CoroutineScope,
  savedStateHandle: SavedStateHandle,
): EkamStore<CounterState, CounterAction, CounterEvent> {
  val persistence = savedStateHandle.persist(CounterStateSaver)
  return createStore(
    name = "android-consumer-counter",
    initialState = CounterState(),
    scope = scope,
    persistence = persistence,
  ) {
    on<CounterAction.Increment> {
      update { copy(count = count + 1) }
      if (currentState.count == 10) emitEvent(CounterEvent.ReachedTen)
    }
  }
}

@Composable
private fun CounterContent(store: EkamStore<CounterState, CounterAction, CounterEvent>) {
  val state by store.collectState()
  CollectEvents(store.events) { _ -> }
  Text("Count: ${state.count}")
}

@Composable
private fun InvalidStoreCreationDuringComposition() {
  val scope = rememberCoroutineScope()
  createStore<CounterState, CounterAction, CounterEvent>(
    name = "invalid-composable-store",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterAction.Increment> {
      update { copy(count = count + 1) }
    }
  }
}
