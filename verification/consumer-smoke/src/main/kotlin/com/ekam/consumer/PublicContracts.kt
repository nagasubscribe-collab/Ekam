package com.ekam.consumer

import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.Ekam
import com.ekam.mvi.core.EkamChildConnection
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamStoreConfig
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.inspector.installTooling
import kotlinx.coroutines.CoroutineScope

private object ConsumerCounterPersistence : StatePersistence<CounterState> {
  override fun restore(defaultState: CounterState): CounterState = defaultState
  override suspend fun persist(state: CounterState) = Unit
}

/** Compile-only external consumer coverage for the optional tooling extension boundary. */
@OptIn(EkamExperimentalApi::class)
fun createConsumerRuntimeWithOptionalTooling(): EkamRuntime = Ekam.configure {
  defaultStoreConfig = EkamStoreConfig(intentBufferCapacity = 64)
  installTooling()
}

/** Compile-only external consumer coverage for the core persistence port. */
fun createConsumerStoreWithPersistence(
  scope: CoroutineScope,
  runtime: EkamRuntime,
): EkamStore<CounterState, CounterIntent, CounterEffect> =
  ekamStore<CounterState, CounterIntent, CounterEffect>(
    name = "consumer-persistence-contract",
    initialState = CounterState(),
    scope = scope,
    runtime = runtime,
    persistence = ConsumerCounterPersistence,
  ) {
    on<CounterIntent.Increment> {
      reduce { copy(count = count + 1) }
    }
  }

/** Compile-only external consumer coverage for explicit child composition and ownership. */
fun connectConsumerChild(
  parent: EkamStore<CounterState, CounterIntent, CounterEffect>,
  child: EkamStore<CounterState, CounterIntent, CounterEffect>,
): EkamChildConnection = parent.connectChildStore(
  child = child,
  ownership = ChildStoreOwnership.BORROWED,
  mapStateToParentIntent = { childState -> CounterIntent.Refreshed(childState.count) },
  mapEffectToParentIntent = { null },
)
