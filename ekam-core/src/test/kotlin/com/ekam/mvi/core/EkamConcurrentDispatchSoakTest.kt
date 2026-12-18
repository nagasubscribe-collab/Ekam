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
 * Deterministic high-contention coverage for the serialized intent actor.
 *
 * This deliberately uses a small queue so concurrent senders exercise backpressure instead of
 * relying on a large buffer to hide scheduling or acknowledgement defects.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EkamConcurrentDispatchSoakTest {
  private data class State(val received: Map<Int, List<Int>> = emptyMap()) : EkamState

  private sealed interface Intent : EkamIntent {
    data class Increment(val producer: Int, val sequence: Int) : Intent
  }

  private class TestDispatchers(private val dispatcher: CoroutineDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
  }

  @Test
  fun concurrentSendersCommitEveryIntentInProducerOrderUnderBackpressure() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val producers = 8
    val intentsPerProducer = 250
    val store = ekamStore<State, Intent>(
      name = "concurrent-dispatch-soak",
      initialState = State(),
      scope = this,
      runtime = EkamRuntime(dispatchers = TestDispatchers(dispatcher)),
      config = EkamStoreConfig(intentBufferCapacity = 1),
    ) {
      on<Intent.Increment> { increment ->
        reduce {
          val previous = received[increment.producer].orEmpty()
          copy(received = received + (increment.producer to (previous + increment.sequence)))
        }
      }
    }

    (0 until producers).map { producer ->
      launch(dispatcher) {
        repeat(intentsPerProducer) { sequence ->
          store.send(Intent.Increment(producer, sequence))
        }
      }
    }.joinAll()

    val committed = store.state.value.received
    assertEquals(producers, committed.size)
    repeat(producers) { producer ->
      assertEquals((0 until intentsPerProducer).toList(), committed[producer])
    }

    store.closeAndJoin()
  }
}
