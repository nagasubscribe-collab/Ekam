package com.ekam.verification.docs

import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.Ekam
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.inspector.installTooling
import kotlinx.coroutines.CoroutineScope

data class CounterState(val count: Int = 0) : EkamState

sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
  data object Reset : CounterIntent
  data object Refresh : CounterIntent
  data class Refreshed(val value: Int) : CounterIntent
}

// README quick-start: effect-free, two-type-parameter factory.
fun createQuickStartCounterStore(scope: CoroutineScope): EkamStore<CounterState, CounterIntent, Nothing> =
  ekamStore<CounterState, CounterIntent>(
    name = "CounterStore",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterIntent.Increment> { reduce { copy(count = count + 1) } }
    on<CounterIntent.Reset> { reduce { copy(count = 0) } }
  }

sealed interface CounterEffect : EkamEffect {
  data object ReachedLimit : CounterEffect
}

fun interface CounterRepository {
  suspend fun loadCount(): Int
}

// Guide: typed effect and asynchronous task flow.
fun createEffectfulCounterStore(
  scope: CoroutineScope,
  repository: CounterRepository,
): EkamStore<CounterState, CounterIntent, CounterEffect> =
  ekamStore<CounterState, CounterIntent, CounterEffect>(
    name = "CounterStore",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterIntent.Increment> {
      reduce { copy(count = count + 1) }
      if (state.count == 10) effect(CounterEffect.ReachedLimit)
    }
    on<CounterIntent.Refresh> {
      runAsync(key = "counter-refresh", policy = ConcurrencyPolicy.Latest) {
        send(CounterIntent.Refreshed(repository.loadCount()))
      }
    }
    on<CounterIntent.Refreshed> { result -> reduce { copy(count = result.value) } }
  }

// Guide: platform-neutral persistence boundary.
fun createCounterPersistence(): StatePersistence<CounterState> =
  object : StatePersistence<CounterState> {
    override fun restore(defaultState: CounterState): CounterState = defaultState
    override suspend fun persist(state: CounterState) = Unit
  }

fun createPersistentCounterStore(scope: CoroutineScope): EkamStore<CounterState, CounterIntent, Nothing> =
  ekamStore(
    name = "PersistentCounterStore",
    initialState = CounterState(),
    scope = scope,
  ) {
    persist(createCounterPersistence())
    on<CounterIntent.Increment> { reduce { copy(count = count + 1) } }
  }

data class ChildCounterState(val value: Int = 0) : EkamState
sealed interface ChildCounterIntent : EkamIntent {
  data object Increment : ChildCounterIntent
}
data class ParentCounterState(val childValue: Int = 0) : EkamState
sealed interface ParentCounterIntent : EkamIntent {
  data class ChildChanged(val value: Int) : ParentCounterIntent
}

// Guide: explicit child ownership and state/effect mappings.
fun createParentWithBorrowedChild(scope: CoroutineScope): EkamStore<ParentCounterState, ParentCounterIntent, Nothing> {
  val child = ekamStore<ChildCounterState, ChildCounterIntent>(
    name = "ChildCounter",
    initialState = ChildCounterState(),
    scope = scope,
  ) {
    on<ChildCounterIntent.Increment> { reduce { copy(value = value + 1) } }
  }
  return ekamStore(
    name = "ParentCounter",
    initialState = ParentCounterState(),
    scope = scope,
  ) {
    on<ParentCounterIntent.ChildChanged> { changed ->
      reduce { copy(childValue = changed.value) }
    }
    child(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { ParentCounterIntent.ChildChanged(it.value) },
      mapEffectToParentIntent = { null },
    )
  }
}

@OptIn(EkamExperimentalApi::class)
fun createInspectableRuntime() = Ekam.configure { installTooling() }
