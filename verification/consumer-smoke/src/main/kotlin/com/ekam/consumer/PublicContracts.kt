package com.ekam.consumer

import com.ekam.mvi.core.Ekam
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamStoreConfig
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.createStore
import com.ekam.mvi.inspector.installTooling
import kotlinx.coroutines.CoroutineScope

private object ConsumerCounterPersistence : StatePersistence<CounterState> {
  override fun restore(defaultState: CounterState): CounterState = defaultState
  override suspend fun persist(state: CounterState) = Unit
}

/** Compile-only external consumer coverage for the optional tooling extension boundary. */
@OptIn(EkamExperimentalApi::class)
fun createConsumerRuntimeWithOptionalTooling(): EkamRuntime = Ekam.configure {
  defaultStoreConfig = EkamStoreConfig(actionBufferCapacity = 64)
  installTooling()
}

/** Compile-only external consumer coverage for the core persistence port. */
fun createConsumerStoreWithPersistence(
  scope: CoroutineScope,
  runtime: EkamRuntime,
): EkamStore<CounterState, CounterAction, CounterEvent> =
  createStore(
    name = "consumer-persistence-contract",
    initialState = CounterState(),
    scope = scope,
    runtime = runtime,
    persistence = ConsumerCounterPersistence,
  ) {
    on<CounterAction.Increment> {
      update { copy(count = count + 1) }
    }
  }

/** Compile-only external consumer coverage for native observe-based child composition. */
fun createParentObservingChild(
  scope: CoroutineScope,
  child: EkamStore<CounterState, CounterAction, CounterEvent>,
): EkamStore<CounterState, CounterAction, CounterEvent> =
  createStore(
    name = "consumer-parent",
    initialState = CounterState(),
    scope = scope,
    onClose = { child.close() },
  ) {
    observe(child.state, name = "child-state") { childState ->
      update { copy(count = childState.count) }
    }
  }
