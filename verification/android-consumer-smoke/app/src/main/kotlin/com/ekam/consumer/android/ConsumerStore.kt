package com.ekam.consumer.android

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.collectState
import com.ekam.mvi.android.persist
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.ekamStore
import kotlinx.coroutines.CoroutineScope

private data class CounterState(val count: Int = 0) : EkamState

private sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
}

private object CounterStateSaver : StateSaver<CounterState> {
  override fun save(state: CounterState): Map<String, Any?> = mapOf("count" to state.count)

  override fun restore(saved: Map<String, Any?>, fallback: CounterState): CounterState =
    CounterState(count = saved["count"] as? Int ?: fallback.count)
}

private fun createPersistedCounterStore(
  scope: CoroutineScope,
  savedStateHandle: SavedStateHandle,
): EkamStore<CounterState, CounterIntent, EkamEffect> {
  val persistence = savedStateHandle.persist(CounterStateSaver)
  return ekamStore<CounterState, CounterIntent, EkamEffect>(
    name = "android-consumer-counter",
    initialState = CounterState(),
    scope = scope,
    persistence = persistence,
  ) {
    on<CounterIntent.Increment> {
      reduce { copy(count = count + 1) }
    }
  }
}

@Composable
private fun CounterContent(store: EkamStore<CounterState, CounterIntent, EkamEffect>) {
  val state by store.collectState()
  Text("Count: ${state.count}")
}

@Composable
private fun InvalidStoreCreationDuringComposition() {
  val scope = rememberCoroutineScope()
  ekamStore<CounterState, CounterIntent, EkamEffect>(
    name = "invalid-composable-store",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterIntent.Increment> {
      reduce { copy(count = count + 1) }
    }
  }
}
