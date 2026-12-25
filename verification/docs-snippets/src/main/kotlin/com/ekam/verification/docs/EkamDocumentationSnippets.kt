package com.ekam.verification.docs

import com.ekam.mvi.core.Ekam
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.StateStore
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.createStateStore
import com.ekam.mvi.core.createStore
import com.ekam.mvi.inspector.installTooling
import kotlinx.coroutines.CoroutineScope
import kotlin.time.Duration.Companion.milliseconds

data class CounterState(val count: Int = 0)

sealed interface CounterAction {
  data object Increment : CounterAction
  data object Reset : CounterAction
  data object Refresh : CounterAction
}

// README quick-start: event-free store factory.
fun createQuickStartCounterStore(scope: CoroutineScope): StateStore<CounterState, CounterAction> =
  createStateStore(
    name = "CounterStore",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterAction.Increment> { update { copy(count = count + 1) } }
    on<CounterAction.Reset> { update { copy(count = 0) } }
  }

sealed interface CounterEvent {
  data object ReachedLimit : CounterEvent
}

fun interface CounterRepository {
  suspend fun loadCount(): Int
}

// Guide: typed events and actor-routed asynchronous task flow.
fun createEventfulCounterStore(
  scope: CoroutineScope,
  repository: CounterRepository,
): EkamStore<CounterState, CounterAction, CounterEvent> =
  createStore(
    name = "CounterStore",
    initialState = CounterState(),
    scope = scope,
  ) {
    on<CounterAction.Increment> {
      update { copy(count = count + 1) }
      if (currentState.count == 10) emitEvent(CounterEvent.ReachedLimit)
    }
    on<CounterAction.Refresh> {
      task(key = "counter-refresh", mode = TaskMode.Latest, debounce = 50.milliseconds) {
        val loaded = repository.loadCount()
        update { copy(count = loaded) }
      }
    }
  }

// Guide: platform-neutral persistence boundary.
fun createCounterPersistence(): StatePersistence<CounterState> =
  object : StatePersistence<CounterState> {
    override fun restore(defaultState: CounterState): CounterState = defaultState
    override suspend fun persist(state: CounterState) = Unit
  }

fun createPersistentCounterStore(scope: CoroutineScope): StateStore<CounterState, CounterAction> =
  createStateStore(
    name = "PersistentCounterStore",
    initialState = CounterState(),
    scope = scope,
    persistence = createCounterPersistence(),
  ) {
    on<CounterAction.Increment> { update { copy(count = count + 1) } }
  }

data class ChildCounterState(val value: Int = 0)
sealed interface ChildCounterAction {
  data object Increment : ChildCounterAction
}
data class ParentCounterState(val childValue: Int = 0)
sealed interface ParentCounterAction {
  data object NoOp : ParentCounterAction
}

// Guide: native child store composition via observe + onClose.
fun createParentWithOwnedChild(scope: CoroutineScope): StateStore<ParentCounterState, ParentCounterAction> {
  val child = createStateStore<ChildCounterState, ChildCounterAction>(
    name = "ChildCounter",
    initialState = ChildCounterState(),
    scope = scope,
  ) {
    on<ChildCounterAction.Increment> { update { copy(value = value + 1) } }
  }
  return createStateStore(
    name = "ParentCounter",
    initialState = ParentCounterState(),
    scope = scope,
    onClose = { child.close() },
  ) {
    observe(child.state, name = "child-counter") { childState ->
      update { copy(childValue = childState.value) }
    }
  }
}

@OptIn(EkamExperimentalApi::class)
fun createInspectableRuntime() = Ekam.configure { installTooling() }
