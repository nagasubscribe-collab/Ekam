package com.ekam.mvi.core

import com.ekam.mvi.inspector.EkamInspectorRegistry
import com.ekam.mvi.inspector.StrictModeValidator
import com.ekam.mvi.inspector.TimeTravelObserver

import com.squareup.moshi.Moshi

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job

@OptIn(ExperimentalCoroutinesApi::class, EkamExperimentalApi::class)
class EkamHardeningRegressionTest {

  private data class HardeningEffect(val sequence: Int) : EkamEffect

  private data class MutableHistoryState(val values: MutableList<Int> = mutableListOf()) : EkamState
  private data object AppendMutableHistory : EkamIntent
  private data object SnapshotNoCommand : EkamCommand

  private data class HardeningState(
    val log: List<Int> = emptyList(),
    val status: String = "idle",
    val completedDynamicKeys: Int = 0,
  ) : EkamState

  private sealed interface HardeningIntent : EkamIntent {
    data class Append(val n: Int) : HardeningIntent
    data object NoOp : HardeningIntent
    data class RunDynamic(val key: String, val policy: ConcurrencyPolicy) : HardeningIntent
    data object DynamicDone : HardeningIntent
    data class RunRecoverableCall(val recoverable: Boolean) : HardeningIntent
    data object RunProgrammingFailure : HardeningIntent
    data class SetStatus(val value: String) : HardeningIntent
  }

  private sealed interface HardeningCommand : EkamCommand {
    data class DynamicJob(
      override val concurrencyKey: String,
      override val concurrencyPolicy: ConcurrencyPolicy,
    ) : HardeningCommand

    data object ProgrammingFailure : HardeningCommand {
      override val concurrencyKey = "programming-failure"
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
    }

    data class NetworkCall(val recoverable: Boolean) : HardeningCommand {
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val retryPolicy = RetryPolicy(
        maxAttempts = 3,
        initialDelayMs = 50L,
        backoffMultiplier = 2.0,
        maxDelayMs = 150L,
      )
    }
  }

  private fun testDispatchers(dispatcher: CoroutineDispatcher) = object : EkamDispatchers {
    override val main = dispatcher
    override val io = dispatcher
    override val default = dispatcher
  }

  @Test
  fun `burst dispatches preserve strict FIFO order and skip unchanged state persistence`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val persistedLogs = mutableListOf<List<Int>>()

    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "FifoStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          HardeningIntent.NoOp -> state.noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      onStatePersisted = { persistedLogs += it.log },
    )

    for (i in 1..40) {
      store.dispatch(HardeningIntent.Append(i))
      if (i % 10 == 0) store.dispatch(HardeningIntent.NoOp)
    }
    advanceUntilIdle()

    assertEquals((1..40).toList(), store.state.value.log)
    assertEquals(40, persistedLogs.size)
    assertEquals(listOf(1), persistedLogs.first())
    assertEquals((1..40).toList(), persistedLogs.last())
    store.close()
  }

  @Test
  fun `dynamic concurrency keys auto-evict cleanly across Latest Drop and Sequential`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "DynamicKeyCleanupStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.RunDynamic ->
            state.withCommand(HardeningCommand.DynamicJob(intent.key, intent.policy))
          HardeningIntent.DynamicDone ->
            state.copy(completedDynamicKeys = state.completedDynamicKeys + 1).noChange()
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.DynamicJob) {
            delay(10L)
            emit(HardeningIntent.DynamicDone)
          }
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    repeat(10) { idx ->
      store.dispatch(HardeningIntent.RunDynamic("latest_$idx", ConcurrencyPolicy.Latest))
      store.dispatch(HardeningIntent.RunDynamic("drop_$idx", ConcurrencyPolicy.Drop))
      store.dispatch(HardeningIntent.RunDynamic("seq_$idx", ConcurrencyPolicy.Sequential))
    }
    advanceUntilIdle()

    assertEquals(30, store.state.value.completedDynamicKeys)
    assertEquals(0, store.trackedConcurrencyKeyCount)
    store.close()
  }

  @Test
  fun `EventSource exception is isolated notifies observers and emits recovery intent`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val observedErrors = mutableListOf<Pair<String, String>>()

    val failingSource = eventSource<HardeningIntent>(
      name = "BrokenWebSocket",
      mode = SubscriptionMode.AlwaysActive,
      onError = { err -> HardeningIntent.SetStatus("recovered:${err.message}") },
    ) {
      flow {
        emit(HardeningIntent.Append(1))
        throw IllegalStateException("socket dropped")
      }
    }

    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "EventSourceGuardStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          is HardeningIntent.SetStatus -> state.copy(status = intent.value).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      eventSources = listOf(failingSource),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) {
            observedErrors += (sourceName to (throwable.message ?: ""))
          }
        },
      ),
    )

    advanceUntilIdle()

    assertEquals(listOf(1), store.state.value.log)
    assertEquals("recovered:socket dropped", store.state.value.status)
    assertEquals(listOf("BrokenWebSocket" to "socket dropped"), observedErrors)

    // Store continues accepting live intents after EventSource failure
    store.send(HardeningIntent.Append(2))
    assertEquals(listOf(1, 2), store.state.value.log)
    store.close()
  }

  @Test
  fun `RetryPolicy caps delay applies jitter and retries only recoverable EkamResult failures`() = runTest {
    val policy = RetryPolicy(
      maxAttempts = 4,
      initialDelayMs = 100L,
      backoffMultiplier = 3.0,
      maxDelayMs = 250L,
      jitterFactor = 0.2,
    )
    assertEquals(200L, policy.computeDelayMs(500L, randomUnit = 0.0)) // 250 * 0.8
    assertEquals(250L, policy.computeDelayMs(500L, randomUnit = 1.0)) // capped at maxDelayMs

    val dispatcher = StandardTestDispatcher(testScheduler)
    val recoverableAttempts = AtomicInteger(0)
    val nonRecoverableAttempts = AtomicInteger(0)

    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "RetryResultStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.RunRecoverableCall ->
            state.withCommand(HardeningCommand.NetworkCall(intent.recoverable))
          is HardeningIntent.SetStatus -> state.copy(status = intent.value).noChange()
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.NetworkCall) {
            if (command.recoverable) {
              val n = recoverableAttempts.incrementAndGet()
              val result: EkamResult<String> = if (n < 3) {
                EkamResult.Failure(EkamError("HTTP_503", "Transient outage", recoverable = true))
              } else {
                EkamResult.Success("ok-on-attempt-$n")
              }
              val value = result.throwIfRecoverable().getOrThrow()
              emit(HardeningIntent.SetStatus(value))
            } else {
              nonRecoverableAttempts.incrementAndGet()
              val result: EkamResult<String> =
                EkamResult.Failure(EkamError("HTTP_400", "Bad input", recoverable = false))
              result.getOrThrow() // Non-recoverable EkamErrorException should NOT be retried
            }
          }
        }

        override fun onError(command: HardeningCommand, throwable: Throwable): HardeningIntent =
          HardeningIntent.SetStatus("failed:${(throwable as? EkamErrorException)?.error?.code}")
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    store.send(HardeningIntent.RunRecoverableCall(recoverable = true))
    advanceUntilIdle()
    assertEquals(3, recoverableAttempts.get())
    assertEquals("ok-on-attempt-3", store.state.value.status)

    store.send(HardeningIntent.RunRecoverableCall(recoverable = false))
    advanceUntilIdle()
    assertEquals(1, nonRecoverableAttempts.get())
    assertEquals("failed:HTTP_400", store.state.value.status)
    store.close()
  }

  @Test
  fun `EkamRuntimeConfig disables debug tooling globally for zero-overhead release builds`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    EkamInspectorRegistry.clear()
    try {
      EkamRuntimeConfig.configure(isDebug = false)
      val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
        name = "ReleaseModeStore",
        initialState = HardeningState(),
        reducer = { state, _ -> state.noChange() },
        parentScope = this,
        dispatchers = testDispatchers(dispatcher),
      )

      assertNull(store.timeTravelObserver)
      assertNull(store.strictModeValidator)
      assertNull(EkamInspectorRegistry.stores.value["ReleaseModeStore"])
      store.close()
    } finally {
      EkamRuntimeConfig.configure(isDebug = true)
    }
  }

  @Test
  fun `EkamInspectorRegistry restores prior store instance when duplicate-named store closes`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    EkamInspectorRegistry.clear()

    val storeA = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ProductDetailStore",
      initialState = HardeningState(status = "bean-A"),
      reducer = { state, _ -> state.noChange() },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )
    val storeB = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ProductDetailStore",
      initialState = HardeningState(status = "bean-B"),
      reducer = { state, _ -> state.noChange() },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    // Store B is currently top-most in Inspector
    assertEquals(storeB.timeTravelObserver, EkamInspectorRegistry.stores.value["ProductDetailStore"]?.observer)

    // Popping Store B must restore Store A instead of wiping ProductDetailStore
    storeB.close()
    assertNotNull(EkamInspectorRegistry.stores.value["ProductDetailStore"])
    assertEquals(storeA.timeTravelObserver, EkamInspectorRegistry.stores.value["ProductDetailStore"]?.observer)

    // Closing Store A removes the entry cleanly
    storeA.close()
    assertNull(EkamInspectorRegistry.stores.value["ProductDetailStore"])
  }
  @Test
  fun `send after close fails instead of acknowledging an unprocessed intent`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ClosedStoreSend",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    store.close()
    var failure: Throwable? = null
    try {
      store.send(HardeningIntent.Append(99))
    } catch (throwable: Throwable) {
      failure = throwable
    }

    assertTrue(failure is IllegalStateException)
    assertEquals(emptyList<Int>(), store.state.value.log)
  }

  @Test
  fun `observer cancellation is not swallowed by diagnostic isolation`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ObserverCancellationStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onIntentReceived(storeName: String, intent: EkamIntent) {
            throw CancellationException("observer cancellation")
          }
        },
      ),
    )

    val failure = runCatching { store.send(HardeningIntent.Append(8)) }.exceptionOrNull()
    assertTrue(failure is CancellationException)
    assertEquals(emptyList<Int>(), store.state.value.log)
    store.close()
  }

  @Test
  fun `throwing observer cannot prevent intent reduction or later observer callbacks`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val received = AtomicInteger(0)
    val transitions = AtomicInteger(0)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ObserverIsolationStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onIntentReceived(storeName: String, intent: EkamIntent) {
            throw RuntimeException("broken telemetry hook")
          }

          override fun onTransition(entry: TraceEntry) {
            throw IllegalStateException("broken transition logger")
          }
        },
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onIntentReceived(storeName: String, intent: EkamIntent) {
            received.incrementAndGet()
          }

          override fun onTransition(entry: TraceEntry) {
            transitions.incrementAndGet()
          }
        },
      ),
    )

    store.send(HardeningIntent.Append(42))

    assertEquals(listOf(42), store.state.value.log)
    assertEquals(1, received.get())
    assertEquals(1, transitions.get())
    store.close()
  }

  @Test
  fun `reducer failure on command result intent is not retried and reports unhandled error once`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val attempts = AtomicInteger(0)
    val unhandledErrors = mutableListOf<Throwable>()
    val onErrorCalls = AtomicInteger(0)

    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ResultIntentFailureStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.RunRecoverableCall ->
            state.withCommand(HardeningCommand.NetworkCall(intent.recoverable))
          is HardeningIntent.SetStatus ->
            throw IllegalStateException("reducer rejected ${intent.value}")
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.NetworkCall) {
            attempts.incrementAndGet()
            emit(HardeningIntent.SetStatus("done"))
          }
        }

        override fun onError(command: HardeningCommand, throwable: Throwable): HardeningIntent? {
          onErrorCalls.incrementAndGet()
          return null
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onTaskFailure(storeName: String, taskId: String, taskType: String, throwable: Throwable) {
            unhandledErrors += throwable
          }
        },
      ),
    )

    store.send(HardeningIntent.RunRecoverableCall(recoverable = true))
    advanceUntilIdle()

    assertEquals(1, attempts.get())
    assertEquals(0, onErrorCalls.get())
    assertEquals(1, unhandledErrors.size)
    assertEquals("reducer rejected done", unhandledErrors.single().message)
    store.close()
  }

  @Test
  fun `closing store while retryable command or event source emits does not retry or report false errors`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val attempts = AtomicInteger(0)
    val unhandledErrors = AtomicInteger(0)
    val eventSourceErrors = AtomicInteger(0)
    val commandStarted = CompletableDeferred<Unit>()
    val sourceFlow = MutableSharedFlow<HardeningIntent>(extraBufferCapacity = 1)

    lateinit var store: LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>
    store = LegacyEkamStore(
      name = "ShutdownRaceStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.RunRecoverableCall ->
            state.withCommand(HardeningCommand.NetworkCall(intent.recoverable))
          is HardeningIntent.SetStatus -> state.copy(status = intent.value).noChange()
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.NetworkCall) {
            attempts.incrementAndGet()
            commandStarted.complete(Unit)
            // Simulate close() racing right before the command emits its result intent.
            store.close()
            emit(HardeningIntent.SetStatus("late-result"))
          }
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      eventSources = listOf(
        eventSource(
          name = "LiveTicker",
          mode = SubscriptionMode.AlwaysActive,
        ) { sourceFlow },
      ),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onTaskFailure(storeName: String, taskId: String, taskType: String, throwable: Throwable) {
            unhandledErrors.incrementAndGet()
          }

          override fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) {
            eventSourceErrors.incrementAndGet()
          }
        },
      ),
    )

    store.send(HardeningIntent.RunRecoverableCall(recoverable = true))
    commandStarted.await()
    sourceFlow.tryEmit(HardeningIntent.SetStatus("late-event"))
    advanceUntilIdle()

    assertEquals(1, attempts.get())
    assertEquals(0, unhandledErrors.get())
    assertEquals(0, eventSourceErrors.get())
    assertEquals("idle", store.state.value.status)
  }

  @Test
  fun `sequential worker continues after terminal error callback throws`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val handled = mutableListOf<Int>()
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "SequentialWorkerRecoveryStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.RunDynamic ->
            state.withCommand(HardeningCommand.DynamicJob(intent.key, intent.policy))
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.DynamicJob) {
            handled += handled.size + 1
            if (handled.size == 1) throw IllegalStateException("handler failed")
          }
        }

        override fun onError(command: HardeningCommand, throwable: Throwable): HardeningIntent? {
          throw IllegalStateException("error callback failed")
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    store.dispatch(HardeningIntent.RunDynamic("ordered", ConcurrencyPolicy.Sequential))
    store.dispatch(HardeningIntent.RunDynamic("ordered", ConcurrencyPolicy.Sequential))
    advanceUntilIdle()

    assertEquals(2, handled.size)
    assertEquals(0, store.trackedConcurrencyKeyCount)
    store.close()
  }


  @Test
  fun `concurrent time travel and sends preserve the latest live state`() = runTest {
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ConcurrentTimeTravelStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(Dispatchers.Default),
      enableInspector = true,
    )

    store.send(HardeningIntent.Append(-1))
    val initialIndex = store.timeTravelObserver!!.entries.value.first().index
    val scrubber = async(Dispatchers.Default) {
      repeat(100) {
        store.timeTravelTo(initialIndex)
        store.resumeLive()
      }
    }
    val sender = async(Dispatchers.Default) {
      repeat(100) { value -> store.send(HardeningIntent.Append(value)) }
    }

    scrubber.await()
    sender.await()

    assertEquals(listOf(-1) + (0..99).toList(), store.state.value.log)
    assertEquals(false, store.isTimeTraveling.value)
    store.close()
  }

  @Test
  fun `time travel and live intent processing preserve a serialized live head`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "SerializedTimeTravelStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      enableInspector = true,
    )

    store.send(HardeningIntent.Append(1))
    store.send(HardeningIntent.Append(2))
    val initialSnapshotIndex = store.timeTravelObserver!!.entries.value.first().index

    store.timeTravelTo(initialSnapshotIndex)
    assertTrue(store.isTimeTraveling.value)
    assertEquals(emptyList<Int>(), store.state.value.log)

    // A new live intent must first restore the latest committed live head.
    store.send(HardeningIntent.Append(3))
    assertEquals(listOf(1, 2, 3), store.state.value.log)
    assertEquals(false, store.isTimeTraveling.value)
    assertNull(store.timeTravelCursor.value)

    store.close()
  }



  @Test
  fun `effect buffer is bounded and reports overflow before collection`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val dropped = AtomicInteger(0)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, HardeningEffect>(
      name = "BoundedEffectQueueStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> Transition(
            state = state.copy(log = state.log + intent.n),
            effects = listOf(HardeningEffect(intent.n)),
          )
          else -> Transition(state = state)
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onEffectDropped(storeName: String, effect: EkamEffect) {
            dropped.incrementAndGet()
          }
        },
      ),
    )

    // Deliberately produce effects before installing the consumer to exercise the finite buffer.
    for (sequence in 1..100) {
      store.send(HardeningIntent.Append(sequence))
    }

    val delivered = store.effects.take(64).toList()
    assertEquals((1..64).toList(), delivered.map { it.sequence })
    assertEquals(36, dropped.get())

    store.close()
  }



  @Test
  fun `default retry policy does not retry programming exceptions`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val attempts = AtomicInteger(0)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "NoProgrammingRetryStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          HardeningIntent.RunProgrammingFailure -> state.withCommand(HardeningCommand.ProgrammingFailure)
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.ProgrammingFailure) {
            attempts.incrementAndGet()
            throw IllegalStateException("programming defect")
          }
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    store.send(HardeningIntent.RunProgrammingFailure)
    advanceUntilIdle()

    assertEquals(1, attempts.get())
    store.close()
  }



  @Test
  fun `event source reconnects after transient failure when bounded retry is configured`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val subscriptions = AtomicInteger(0)
    val observedErrors = AtomicInteger(0)
    val reconnectingSource = eventSource<HardeningIntent>(
      name = "ReconnectableFeed",
      mode = SubscriptionMode.AlwaysActive,
      retryPolicy = EventSourceRetryPolicy(
        maxAttempts = 3,
        initialDelayMs = 25L,
        backoffMultiplier = 2.0,
        maxDelayMs = 100L,
      ),
    ) {
      flow {
        when (subscriptions.incrementAndGet()) {
          1 -> {
            emit(HardeningIntent.Append(1))
            throw IllegalStateException("temporary disconnect")
          }
          else -> {
            emit(HardeningIntent.Append(2))
            kotlinx.coroutines.awaitCancellation()
          }
        }
      }
    }

    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "EventSourceReconnectStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      eventSources = listOf(reconnectingSource),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onEventSourceError(storeName: String, sourceName: String, throwable: Throwable) {
            observedErrors.incrementAndGet()
          }
        },
      ),
    )

    advanceUntilIdle()

    assertEquals(2, subscriptions.get())
    assertEquals(listOf(1, 2), store.state.value.log)
    assertEquals(0, observedErrors.get())
    store.close()
  }



  @Test
  fun `configured snapshotter isolates historical state from mutable nested collections`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val initial = MutableHistoryState()
    val store = LegacyEkamStore<MutableHistoryState, EkamIntent, SnapshotNoCommand, NoEffect>(
      name = "DeepSnapshotStore",
      initialState = initial,
      reducer = { state, intent ->
        if (intent === AppendMutableHistory) {
          state.values += 1
        }
        state.noChange()
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      enableInspector = true,
      stateSnapshotter = { state -> state.copy(values = state.values.toMutableList()) },
    )

    val initialIndex = store.timeTravelObserver!!.entries.value.first().index
    store.send(AppendMutableHistory)
    assertEquals(listOf(1), store.state.value.values)

    store.timeTravelTo(initialIndex)
    assertEquals(emptyList<Int>(), store.state.value.values)

    // Mutating the restored live value must not mutate the retained trace entry.
    store.state.value.values += 2
    assertEquals(emptyList<Int>(), store.timeTravelObserver.entries.value.first().stateSnapshot.let {
      (it as MutableHistoryState).values
    })
    store.close()
  }


  @Test
  fun `state diffs use public getters instead of private backing fields`() {
    class RedactedState(private val rawSecret: String) : EkamState {
      val secret: String
        get() = "[redacted]"
    }

    val fields = StateDiffCalculator.parseFields(RedactedState("sensitive-token-value"))
    assertEquals("[redacted]", fields["secret"])
    assertFalse(fields.values.any { it.contains("sensitive-token-value") })
  }

  @Test
  fun `state diff treats delimiters inside property values as ordinary data`() {
    val before = HardeningState(status = "phase=one, detail=(alpha,beta)")
    val after = HardeningState(status = "phase=two, detail=(alpha,beta)")

    assertEquals(
      listOf(StateDiffField("status", "phase=one, detail=(alpha,beta)", "phase=two, detail=(alpha,beta)")),
      StateDiffCalculator.diff(before, after),
    )
    assertEquals(
      "phase=one, detail=(alpha,beta)",
      StateDiffCalculator.parseFields(before)["status"],
    )
  }


  @Test
  fun `strict mode detects mutable collections exposed through read only interfaces`() {
    val warnings = mutableListOf<StrictModeWarning>()
    val validator = StrictModeValidator(onWarning = warnings::add)
    val state = HardeningState(log = mutableListOf(1, 2, 3))

    val detected = validator.inspectState("MutableListStore", state)

    assertTrue(detected.any { it.message.contains("log") })
    assertEquals(detected, warnings)
  }

  @Test
  fun `strict mode detects mutable maps and arrays`() {
    data class MutableContainerState(
      val attributes: Map<String, String>,
      val counters: IntArray,
    ) : EkamState

    val validator = StrictModeValidator()
    val state = MutableContainerState(
      attributes = linkedMapOf("mode" to "debug"),
      counters = intArrayOf(1, 2),
    )

    val detected = validator.inspectState("MutableContainerStore", state)

    assertEquals(2, detected.size)
    assertTrue(detected.any { it.message.contains("attributes") })
    assertTrue(detected.any { it.message.contains("counters") })
  }


  @Test
  fun `trace json round trips quotes slashes and every control character`() {
    val special = "quote=\" slash=\\ backspace=\b formfeed=\u000C tab=\t newline=\n carriage=\r control=\u0001"
    val observer = TimeTravelObserver(storeName = special)
    observer.recordInitial(HardeningState(), 0L)
    observer.onTransition(
      TraceEntry(
        index = 1,
        storeName = special,
        timestampMs = 1L,
        intentSummary = special,
        stateSnapshot = HardeningState(status = special),
        stateSummary = special,
        diffs = listOf(StateDiffField("field", special, special)),
        commands = listOf(special),
        effects = listOf(special),
        reducerDurationMicros = 1L,
      ),
    )

    val parsed = Moshi.Builder()
      .build()
      .adapter(Any::class.java)
      .fromJson(observer.exportTraceJson()) as Map<*, *>
    assertEquals(special, parsed["store"])
    val transitions = parsed["transitions"] as List<*>
    val transition = transitions[1] as Map<*, *>
    assertEquals(special, transition["intent"])
    assertEquals(special, (transition["commands"] as List<*>).single())
    assertEquals(special, (transition["effects"] as List<*>).single())
    val diff = (transition["diffs"] as List<*>).single() as Map<*, *>
    assertEquals(special, diff["before"])
    assertEquals(special, diff["after"])
  }

  @Test
  fun `connecting child after parent close is rejected without taking ownership`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    fun newStore(storeName: String) = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = storeName,
      initialState = HardeningState(),
      reducer = { state, _ -> state.noChange() },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    val parent = newStore("ClosedParent")
    val child = newStore("LateChild")
    parent.close()
    parent.close()

    val failure = runCatching {
      parent.connectChildStore(
        child = child,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { null },
        mapEffectToParentIntent = { null },
      )
    }.exceptionOrNull()
    assertTrue(failure is IllegalStateException)

    // A failed attachment must not transfer ownership or close the child.
    child.send(HardeningIntent.NoOp)
    child.close()
  }


  @Test
  fun `command scheduling observer can close store without leaving work registered`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val executions = AtomicInteger(0)
    lateinit var store: LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>
    store = LegacyEkamStore(
      name = "ReentrantCloseDuringScheduling",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.RunDynamic ->
            state.withCommand(HardeningCommand.DynamicJob(intent.key, intent.policy))
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          executions.incrementAndGet()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onCommandEvent(event: CommandTraceEvent) {
            if (event.outcome == CommandOutcome.Scheduled) store.close()
          }
        },
      ),
    )

    store.dispatch(HardeningIntent.RunDynamic("shutdown-race", ConcurrencyPolicy.Sequential))
    runCurrent()

    assertEquals(0, executions.get())
    assertEquals(0, store.trackedConcurrencyKeyCount)
  }


  @Test
  fun `WhileSubscribed timeout does not stop source when a subscriber returns before the deadline`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val starts = AtomicInteger(0)
    val stops = AtomicInteger(0)
    val source = eventSource<HardeningIntent>(
      name = "LifecycleFeed",
      mode = SubscriptionMode.WhileSubscribed(stopTimeoutMs = 100L),
    ) {
      flow {
        starts.incrementAndGet()
        try {
          awaitCancellation()
        } finally {
          stops.incrementAndGet()
        }
      }
    }
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "WhileSubscribedRaceStore",
      initialState = HardeningState(),
      reducer = { state, _ -> state.noChange() },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      eventSources = listOf(source),
    )

    val firstSubscriber = launch { store.state.collect {} }
    runCurrent()
    assertEquals(1, starts.get())

    firstSubscriber.cancelAndJoin()
    // Register the replacement collector immediately before the stop deadline. The
    // subscription-count update must cancel the pending stop before it can stop the source.
    advanceTimeBy(99L)
    val secondSubscriber = launch(start = CoroutineStart.UNDISPATCHED) { store.state.collect {} }
    advanceTimeBy(1L)
    runCurrent()

    assertEquals(1, starts.get())
    assertEquals(0, stops.get())

    secondSubscriber.cancelAndJoin()
    runCurrent() // Process the subscription-count drop before starting the stop timeout.
    advanceUntilIdle()
    assertEquals(1, stops.get())

    val thirdSubscriber = launch { store.state.collect {} }
    runCurrent()
    assertEquals(2, starts.get())

    thirdSubscriber.cancelAndJoin()
    store.close()
    advanceUntilIdle()
    assertEquals(2, stops.get())
  }



  @Test
  fun `in flight send completes exceptionally when parent scope is cancelled`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val parentJob = SupervisorJob()
    val ownedScope = CoroutineScope(coroutineContext + parentJob)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "PendingSendParentCancellation",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = ownedScope,
      dispatchers = testDispatchers(dispatcher),
    )

    val sendFailure = CompletableDeferred<Throwable?>()
    backgroundScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
      sendFailure.complete(
        runCatching { store.send(HardeningIntent.Append(77)) }.exceptionOrNull(),
      )
    }
    parentJob.cancel()
    runCurrent()

    val failure = sendFailure.await()
    assertNotNull(failure)
    assertTrue(failure is IllegalStateException || failure is CancellationException)
    assertEquals(emptyList<Int>(), store.state.value.log)
    store.close()
  }


  @Test
  fun `parent scope cancellation closes store channels and rejects later intents`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val parentJob = Job()
    val parentScope = CoroutineScope(dispatcher + parentJob)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ParentScopeCancelledStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = parentScope,
      dispatchers = testDispatchers(dispatcher),
    )

    parentJob.cancel()
    runCurrent()

    val failure = runCatching { store.send(HardeningIntent.Append(1)) }.exceptionOrNull()
    assertTrue(failure is IllegalStateException)

    store.dispatch(HardeningIntent.Append(2))
    runCurrent()
    assertEquals(emptyList<Int>(), store.state.value.log)

    store.close()
  }



  @Test
  fun `connecting an already closed child does not forward its current state`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val parent = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "AlreadyClosedChildParent",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )
    val child = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "AlreadyClosedChild",
      initialState = HardeningState(status = "closed-child"),
      reducer = { state, _ -> state.noChange() },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )
    child.close()

    val failure = runCatching {
      parent.connectChildStore(
        child = child,
        ownership = ChildStoreOwnership.BORROWED,
        mapStateToParentIntent = { HardeningIntent.Append(999) },
        mapEffectToParentIntent = { null },
      )
    }.exceptionOrNull()
    assertTrue(failure is IllegalStateException)
    runCurrent()

    assertEquals(emptyList<Int>(), parent.state.value.log)
    parent.close()
  }

  @Test
  fun `closing child independently stops its forwarding lifecycle without affecting parent`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    fun newStore(storeName: String) = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = storeName,
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    val parent = newStore("IndependentChildCloseParent")
    val child = newStore("IndependentlyClosedChild")
    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { null },
    )

    child.close()
    runCurrent()

    val childFailure = runCatching { child.send(HardeningIntent.NoOp) }.exceptionOrNull()
    assertTrue(childFailure is IllegalStateException)

    // Child shutdown must not cancel the parent or prevent its actor from progressing.
    parent.send(HardeningIntent.Append(42))
    assertEquals(listOf(42), parent.state.value.log)

    parent.close()
  }


  @Test
  fun `child effects are consumed when the explicit parent mapper filters them`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, HardeningEffect>(
      name = "ChildEffectOwner",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> Transition(
            state = state.copy(log = state.log + intent.n),
            effects = listOf(HardeningEffect(intent.n)),
          )
          else -> Transition(state = state)
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )
    val parent = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ParentWithExplicitEffectFilter",
      initialState = HardeningState(),
      reducer = { state, _ -> state.noChange() },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    // The explicit null mapping means this connection owns and intentionally filters effects.
    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { null },
    )
    child.send(HardeningIntent.Append(7))
    runCurrent()

    assertEquals(listOf(7), child.state.value.log)
    assertEquals("idle", parent.state.value.status)

    parent.close()
    child.close()
  }

  @Test
  fun `child effects are forwarded when mapper is explicitly provided`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val child = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, HardeningEffect>(
      name = "ForwardingChild",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> Transition(
            state = state.copy(log = state.log + intent.n),
            effects = listOf(HardeningEffect(intent.n)),
          )
          else -> Transition(state = state)
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )
    val parent = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "ForwardingParent",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.SetStatus -> state.copy(status = intent.value).noChange()
          else -> state.noChange()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    parent.connectChildStore(
      child = child,
      ownership = ChildStoreOwnership.BORROWED,
      mapStateToParentIntent = { null },
      mapEffectToParentIntent = { effect -> HardeningIntent.SetStatus("forwarded:${effect.sequence}") },
    )
    child.send(HardeningIntent.Append(9))
    runCurrent()

    assertEquals("forwarded:9", parent.state.value.status)
    parent.close()
    child.close()
  }

  @Test
  fun `state persistence failure is reported without interrupting committed transition processing`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val persistenceErrors = mutableListOf<Throwable>()
    val observedTransitions = AtomicInteger(0)
    val handledCommands = AtomicInteger(0)
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, HardeningEffect>(
      name = "PersistenceFailureStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.Append -> Transition(
            state = state.copy(log = state.log + intent.n),
            commands = listOf(HardeningCommand.DynamicJob("after-persist", ConcurrencyPolicy.Concurrent)),
            effects = listOf(HardeningEffect(intent.n)),
          )
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          handledCommands.incrementAndGet()
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
      observers = listOf(
        object : StoreObserver {
          override val requiresTransitionTrace: Boolean = true
          override fun onStatePersistenceError(storeName: String, throwable: Throwable) {
            persistenceErrors += throwable
          }
          override fun onTransition(entry: TraceEntry) {
            observedTransitions.incrementAndGet()
          }
        },
      ),
      onStatePersisted = { throw IllegalStateException("saved-state backend unavailable") },
    )

    store.send(HardeningIntent.Append(7))
    advanceUntilIdle()

    assertEquals(listOf(7), store.state.value.log)
    assertEquals(1, persistenceErrors.size)
    assertEquals("saved-state backend unavailable", persistenceErrors.single().message)
    assertEquals(1, observedTransitions.get())
    assertEquals(1, handledCommands.get())
    val effect = store.effects.take(1).toList().single()
    assertEquals(HardeningEffect(7), effect)
    store.close()
  }

  @Test
  fun `Latest cancellation reaches the active handler before newest command runs`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val started = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    val completed = mutableListOf<Int>()
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "LatestCancellationContractStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        when (intent) {
          is HardeningIntent.RunDynamic -> state.withCommand(HardeningCommand.DynamicJob(intent.key, intent.policy))
          is HardeningIntent.Append -> state.copy(log = state.log + intent.n).noChange()
          else -> state.noChange()
        }
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.DynamicJob) {
            if (started.complete(Unit)) {
              try { kotlinx.coroutines.awaitCancellation() } finally { cancelled.complete(Unit) }
            } else {
              completed += 2
              emit(HardeningIntent.Append(2))
            }
          }
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    store.dispatch(HardeningIntent.RunDynamic("search", ConcurrencyPolicy.Latest))
    runCurrent()
    started.await()
    store.dispatch(HardeningIntent.RunDynamic("search", ConcurrencyPolicy.Latest))
    advanceUntilIdle()

    assertTrue("Latest must cancel the previous handler coroutine", cancelled.isCompleted)
    assertEquals(listOf(2), store.state.value.log)
    assertEquals(listOf(2), completed)
    store.close()
  }

  @Test
  fun `closing store cancels active Sequential work and discards queued commands`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val started = CompletableDeferred<Unit>()
    val cancelled = CompletableDeferred<Unit>()
    val executed = mutableListOf<String>()
    val store = LegacyEkamStore<HardeningState, HardeningIntent, HardeningCommand, NoEffect>(
      name = "SequentialCloseContractStore",
      initialState = HardeningState(),
      reducer = { state, intent ->
        if (intent is HardeningIntent.RunDynamic) state.withCommand(HardeningCommand.DynamicJob(intent.key, intent.policy))
        else state.noChange()
      },
      effectHandler = object : EffectHandler<HardeningCommand, HardeningIntent> {
        override suspend fun handle(command: HardeningCommand, emit: suspend (HardeningIntent) -> Unit) {
          if (command is HardeningCommand.DynamicJob) {
            executed += command.concurrencyKey
            started.complete(Unit)
            try { kotlinx.coroutines.awaitCancellation() } finally { cancelled.complete(Unit) }
          }
        }
      },
      parentScope = this,
      dispatchers = testDispatchers(dispatcher),
    )

    store.dispatch(HardeningIntent.RunDynamic("cart", ConcurrencyPolicy.Sequential))
    store.dispatch(HardeningIntent.RunDynamic("cart", ConcurrencyPolicy.Sequential))
    runCurrent()
    started.await()
    assertEquals(1, executed.size)
    assertEquals(1, store.trackedConcurrencyKeyCount)

    store.close()
    advanceUntilIdle()

    assertTrue("Closing the store must cancel the active sequential handler", cancelled.isCompleted)
    assertEquals("Queued work must not start after close", 1, executed.size)
    assertEquals(0, store.trackedConcurrencyKeyCount)
  }

}
