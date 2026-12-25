package com.ekam.mvi.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compile-and-behavior test for the canonical, consumer-visible unified 6-verb Ekam API. */
@OptIn(ExperimentalCoroutinesApi::class)
class EkamPublicApiTest {
  private data class State(val count: Int = 0)
  private sealed interface Action {
    data object Increment : Action
  }
  private sealed interface Event {
    data object ReachedLimit : Event
  }

  @Test
  fun canonicalStoreDslCompilesWithoutMarkerInterfacesAndCommitsStateAndEvents() = runTest {
    val store: EkamStore<State, Action, Event> = createStore(
      initialState = State(),
      scope = this,
      name = "public-api-contract",
    ) {
      on<Action.Increment> {
        update { copy(count = count + 1) }
        if (currentState.count == 1) emitEvent(Event.ReachedLimit)
      }
    }
    val events = mutableListOf<Event>()
    val collector = launch { store.events.collect { events += it } }

    store.send(Action.Increment)

    assertEquals(State(count = 1), store.state.value)
    runCurrent()
    assertEquals(listOf(Event.ReachedLimit), events)

    collector.cancel()
    store.closeAndJoin()
  }

  @Test
  fun eventFreeStoreDoesNotRequireAnEventMarkerType() = runTest {
    val store: StateStore<State, Action> = createStateStore(
      initialState = State(),
      scope = this,
      name = "event-free-public-api",
    ) {
      on<Action.Increment> {
        update { copy(count = count + 1) }
      }
    }

    store.send(Action.Increment)
    assertEquals(State(count = 1), store.state.value)
    store.closeAndJoin()
  }

  @Test
  fun dslScopesAreAnnotatedWithEkamDslMarker() {
    assertTrue(StoreBuilder::class.java.isAnnotationPresent(EkamDsl::class.java))
    assertTrue(HandlerScope::class.java.isAnnotationPresent(EkamDsl::class.java))
    assertTrue(TaskScope::class.java.isAnnotationPresent(EkamDsl::class.java))
  }
}
