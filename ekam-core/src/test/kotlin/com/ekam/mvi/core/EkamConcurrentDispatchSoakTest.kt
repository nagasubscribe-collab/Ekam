package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Deterministic high-contention coverage for the serialized action actor.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EkamConcurrentDispatchSoakTest {
  private data class State(val received: Map<Int, List<Int>> = emptyMap())

  private sealed interface Action {
    data class Increment(val producer: Int, val sequence: Int) : Action
  }

  private class TestDispatchers(private val dispatcher: CoroutineDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
  }

  @Test
  fun concurrentSendersCommitEveryActionInProducerOrderUnderBackpressure() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val producers = 8
    val actionsPerProducer = 250
    val store = createStateStore<State, Action>(
      initialState = State(),
      scope = this,
      name = "concurrent-dispatch-soak",
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(actionBufferCapacity = 1),
    ) {
      on<Action.Increment> { increment ->
        update {
          val previous = received[increment.producer].orEmpty()
          copy(received = received + (increment.producer to (previous + increment.sequence)))
        }
      }
    }

    (0 until producers).map { producer ->
      launch(dispatcher) {
        repeat(actionsPerProducer) { sequence ->
          store.send(Action.Increment(producer, sequence))
        }
      }
    }.joinAll()

    val committed = store.state.value.received
    assertEquals(producers, committed.size)
    repeat(producers) { producer ->
      assertEquals((0 until actionsPerProducer).toList(), committed[producer])
    }

    store.closeAndJoin()
  }
}
