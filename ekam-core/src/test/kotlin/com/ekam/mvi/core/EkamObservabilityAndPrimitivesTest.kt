package com.ekam.mvi.core

import com.ekam.mvi.inspector.EkamInspectorRegistry
import com.ekam.mvi.inspector.StrictModeValidator
import com.ekam.mvi.inspector.TimeTravelObserver

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, EkamExperimentalApi::class)
class EkamObservabilityAndPrimitivesTest {

  private class TestDispatchers(private val d: TestDispatcher) : EkamDispatchers {
    override val main: CoroutineDispatcher = d
    override val io: CoroutineDispatcher = d
    override val default: CoroutineDispatcher = d
  }

  private class FixedClock(private var now: Long = 1_700_000_000_000L) : EkamClock {
    override fun nowEpochMillis(): Long = now
    fun tick(ms: Long) { now += ms }
  }

  private data class NestedPayload(val title: String, val tags: List<String>)

  private data class SampleState(
    val count: Int = 0,
    val note: String = "",
    val payload: NestedPayload = NestedPayload("init", listOf("a", "b")),
    val log: List<String> = emptyList(),
  ) : EkamState

  private data class MutableListState(
    val items: ArrayList<String> = arrayListOf("bad"),
  ) : EkamState

  private data class MutableMapState(
    val map: HashMap<String, Int> = hashMapOf("k" to 1),
  ) : EkamState

  private sealed interface SampleIntent : EkamIntent {
    data class SetNote(val note: String) : SampleIntent
    data object Increment : SampleIntent
    data class RunParallel(val id: String) : SampleIntent
    data object RunNoRetryFail : SampleIntent
    data class Done(val label: String) : SampleIntent
    data class StreamTick(val tick: Int) : SampleIntent
    data class Failed(val msg: String) : SampleIntent
  }

  private sealed interface SampleCommand : EkamCommand {
    data class ParallelJob(val id: String) : SampleCommand {
      override val concurrencyKey = "shared_parallel"
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
    }
    data object NonRetryableJob : SampleCommand {
      override val concurrencyKey = "non_retryable"
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val retryPolicy = RetryPolicy(maxAttempts = 4, initialDelayMs = 10L, shouldRetry = { false })
    }
  }

  private sealed interface SampleEffect : EkamEffect {
    data class Ping(val label: String) : SampleEffect
  }

  private val reducer = Reducer<SampleState, SampleIntent, SampleCommand, SampleEffect> { state, intent ->
    when (intent) {
      is SampleIntent.SetNote -> state.copy(note = intent.note).noChange()
      SampleIntent.Increment -> state.copy(count = state.count + 1).withEffect(SampleEffect.Ping("inc-${state.count + 1}"))
      is SampleIntent.RunParallel -> state.withCommand(SampleCommand.ParallelJob(intent.id))
      SampleIntent.RunNoRetryFail -> state.withCommand(SampleCommand.NonRetryableJob)
      is SampleIntent.Done -> state.copy(log = state.log + intent.label).noChange()
      is SampleIntent.StreamTick -> state.copy(count = intent.tick).noChange()
      is SampleIntent.Failed -> state.copy(note = intent.msg).noChange()
    }
  }

  @Test
  fun `StateDiffCalculator parses nested data classes and computes exact field diffs`() {
    val before = SampleState(count = 1, note = "alpha", payload = NestedPayload("one", listOf("x", "y")))
    val after = SampleState(count = 2, note = "alpha", payload = NestedPayload("two", listOf("x", "y", "z")))

    assertTrue(StateDiffCalculator.diff(before, before).isEmpty())

    val diffs = StateDiffCalculator.diff(before, after)
    assertEquals(listOf("count", "payload"), diffs.map { it.field })
    assertEquals("1", diffs[0].before)
    assertEquals("2", diffs[0].after)
    assertTrue(diffs[1].before.contains("one"))
    assertTrue(diffs[1].after.contains("two"))
  }

  @Test
  fun `StrictModeValidator detects mutable collections and slow reducers when enabled`() {
    val clock = FixedClock()
    val captured = mutableListOf<StrictModeWarning>()
    val validator = StrictModeValidator(
      enabled = true,
      slowReducerThresholdMicros = 10_000L,
      clock = clock,
      onWarning = { captured += it },
    )

    val listWarnings = validator.inspectState("TestStore", MutableListState())
    val mapWarnings = validator.inspectState("TestStore", MutableMapState())
    val cleanWarnings = validator.inspectState("TestStore", SampleState())

    assertEquals(1, listWarnings.size)
    assertTrue(listWarnings.first().message.contains("items"))
    assertEquals(1, mapWarnings.size)
    assertTrue(mapWarnings.first().message.contains("map"))
    assertTrue(cleanWarnings.isEmpty())

    validator.onTransition(
      TraceEntry(
        index = 1,
        storeName = "SlowStore",
        timestampMs = clock.nowEpochMillis(),
        intentSummary = "HeavyIntent",
        stateSnapshot = SampleState(),
        stateSummary = "SampleState()",
        diffs = emptyList(),
        commands = emptyList(),
        effects = emptyList(),
        reducerDurationMicros = 25_000L,
      ),
    )
    assertTrue(validator.warnings.value.any { it.message.contains("Slow reducer") })
    assertEquals(3, captured.size)

    val disabled = StrictModeValidator(enabled = false)
    assertTrue(disabled.inspectState("Ignored", MutableListState()).isEmpty())
  }

  @Test
  fun `TimeTravelObserver scrubs historical states, enforces ring buffer cap, escapes JSON, and resumes live`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      val clock = FixedClock()
      var commandRuns = 0
      val store = LegacyEkamStore(
        name = "TimeTravelUnitStore",
        initialState = SampleState(count = 0),
        reducer = reducer,
        effectHandler = object : EffectHandler<SampleCommand, SampleIntent> {
          override suspend fun handle(command: SampleCommand, emit: suspend (SampleIntent) -> Unit) {
            commandRuns++
          }
        },
        parentScope = this,
        dispatchers = TestDispatchers(dispatcher),
        clock = clock,
        enableInspector = true,
      )

      store.dispatch(SampleIntent.SetNote("hello \"quoted\"\nline2\\path"))
      store.dispatch(SampleIntent.Increment)
      store.dispatch(SampleIntent.Increment)
      runCurrent()
      advanceUntilIdle()

      assertEquals(2, store.state.value.count)
      assertEquals(0, commandRuns)

      // Scrub back to initial state (index 0) and verify side effects are not re-triggered
      val handle = EkamInspectorRegistry.stores.value["TimeTravelUnitStore"]!!
      store.timeTravelTo(0)
      assertTrue(store.isTimeTraveling.value)
      assertEquals(0, handle.activeCursorIndex.value)
      assertEquals(0, store.state.value.count)
      assertEquals(0, commandRuns)

      // Resume live head state restores count = 2
      store.resumeLive()
      assertFalse(store.isTimeTraveling.value)
      assertNull(handle.activeCursorIndex.value)
      assertEquals(2, store.state.value.count)

      // Scrubbing again and dispatching a live intent automatically resumes live from head state
      store.timeTravelTo(0)
      assertEquals(0, store.state.value.count)
      store.dispatch(SampleIntent.Increment)
      runCurrent()
      assertFalse(store.isTimeTraveling.value)
      assertEquals(3, store.state.value.count)

      // Export JSON verifies escaping of quotes, newlines, and backslashes
      val observer = checkNotNull(store.timeTravelObserver)
      val json = observer.exportTraceJson(limit = 10)
      assertTrue(json.contains("\\\"quoted\\\""))
      assertTrue(json.contains("\\nline2"))
      assertTrue(json.contains("\\\\path"))

      // Clear retains only head snapshot at index 0
      observer.clear()
      assertEquals(1, observer.entries.value.size)
      assertEquals(0, observer.entries.value.first().index)

      store.close()
      assertFalse(EkamInspectorRegistry.stores.value.containsKey("TimeTravelUnitStore"))
    }
  }

  @Test
  fun `TimeTravelObserver caps retained transitions at maxEntries`() {
    val observer = TimeTravelObserver(storeName = "Capped", maxEntries = 3)
    observer.recordInitial(SampleState(count = 0), 100L)
    repeat(5) { idx ->
      observer.onTransition(
        TraceEntry(
          index = 0,
          storeName = "Capped",
          timestampMs = 100L + idx,
          intentSummary = "Inc#$idx",
          stateSnapshot = SampleState(count = idx + 1),
          stateSummary = "SampleState(count=${idx + 1})",
          diffs = emptyList(),
          commands = emptyList(),
          effects = emptyList(),
          reducerDurationMicros = 10L,
        ),
      )
    }
    assertEquals(3, observer.entries.value.size)
    assertEquals(listOf(3, 4, 5), observer.entries.value.map { it.index })
  }

  @Test
  fun `EventSource AlwaysActive collects immediately and WhileSubscribed stops after timeout`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      val alwaysFlow = MutableSharedFlow<SampleIntent>()
      val whileSubFlow = MutableSharedFlow<SampleIntent>()
      var whileSubStarts = 0
      var whileSubStops = 0

      val store = LegacyEkamStore(
        name = "EventSourceStore",
        initialState = SampleState(),
        reducer = reducer,
        effectHandler = object : EffectHandler<SampleCommand, SampleIntent> {
          override suspend fun handle(command: SampleCommand, emit: suspend (SampleIntent) -> Unit) = Unit
        },
        parentScope = this,
        dispatchers = TestDispatchers(dispatcher),
        clock = FixedClock(),
        eventSources = listOf(
          eventSource("always", SubscriptionMode.AlwaysActive) { alwaysFlow },
          eventSource("while_sub", SubscriptionMode.WhileSubscribed(stopTimeoutMs = 500L)) {
            whileSubFlow
              .onStart { whileSubStarts++ }
              .onCompletion { whileSubStops++ }
          },
        ),
        enableInspector = false,
      )

      runCurrent()
      assertEquals(0, whileSubStarts)

      // AlwaysActive receives immediately with zero UI state collectors
      alwaysFlow.emit(SampleIntent.SetNote("from_always"))
      runCurrent()
      assertEquals("from_always", store.state.value.note)

      // Subscribing to store.state activates WhileSubscribed source
      val uiCollector = launch(dispatcher) { store.state.collect {} }
      runCurrent()
      assertEquals(1, whileSubStarts)
      assertEquals(0, whileSubStops)

      whileSubFlow.emit(SampleIntent.StreamTick(99))
      runCurrent()
      assertEquals(99, store.state.value.count)

      // Unsubscribing stops the upstream flow after stopTimeoutMs
      uiCollector.cancel()
      advanceTimeBy(600L)
      runCurrent()
      assertEquals(1, whileSubStops)

      store.close()
    }
  }

  @Test
  fun `ConcurrencyPolicy Concurrent runs commands in parallel and RetryPolicy shouldRetry false skips retries`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      var nonRetryAttempts = 0
      val persisted = mutableListOf<SampleState>()

      val store = LegacyEkamStore(
        name = "ParallelAndRetryStore",
        initialState = SampleState(),
        reducer = reducer,
        effectHandler = object : EffectHandler<SampleCommand, SampleIntent> {
          override suspend fun handle(command: SampleCommand, emit: suspend (SampleIntent) -> Unit) {
            when (command) {
              is SampleCommand.ParallelJob -> {
                delay(100L)
                emit(SampleIntent.Done(command.id))
              }
              SampleCommand.NonRetryableJob -> {
                nonRetryAttempts++
                throw IllegalArgumentException("bad-request-400")
              }
            }
          }

          override fun onError(command: SampleCommand, throwable: Throwable): SampleIntent =
            SampleIntent.Failed(throwable.message ?: "err")
        },
        parentScope = this,
        dispatchers = TestDispatchers(dispatcher),
        clock = FixedClock(),
        enableInspector = false,
        onStatePersisted = { persisted += it },
      )

      store.dispatch(SampleIntent.RunParallel("P1"))
      store.dispatch(SampleIntent.RunParallel("P2"))
      store.dispatch(SampleIntent.RunNoRetryFail)
      runCurrent()
      advanceUntilIdle()

      assertEquals(setOf("P1", "P2"), store.state.value.log.toSet())
      assertEquals(1, nonRetryAttempts)
      assertEquals("bad-request-400", store.state.value.note)
      assertTrue(persisted.isNotEmpty())

      store.close()
    }
  }

  @Test
  fun `EkamResult, Loadable, PagedState, and RetryPolicy validation cover edge cases`() {
    val ok: EkamResult<Int> = EkamResult.Success(21)
    assertEquals(42, ok.map { it * 2 }.getOrNull())
    assertNull(ok.errorOrNull())

    val err = EkamError("E_NET", "offline", recoverable = true)
    val fail: EkamResult<Int> = EkamResult.Failure(err)
    assertNull(fail.map { it * 2 }.getOrNull())
    assertEquals(err, fail.errorOrNull())

    val idle: Loadable<String> = Loadable.Idle
    assertNull(idle.dataOrNull())
    assertNull(idle.errorOrNull())
    val failedWithPrev = Loadable.Success("cached").toFailure(err)
    assertEquals("cached", failedWithPrev.dataOrNull())
    assertEquals(err, failedWithPrev.errorOrNull())

    val initialFail = PagedState<String>().beginInitial().onFailure(err, isAppend = false)
    assertEquals(err, initialFail.initialLoad.errorOrNull())
    val loaded = initialFail.onInitialLoaded(listOf("1"), cursor = "c2")
    val appendFail = loaded.beginAppend().onFailure(err, isAppend = true)
    assertEquals(err, appendFail.appendLoad.errorOrNull())
    val emptyAppend = loaded.beginAppend().onAppendLoaded(emptyList(), cursor = "c3")
    assertTrue(emptyAppend.endReached)

    assertThrows(IllegalArgumentException::class.java) { RetryPolicy(maxAttempts = 0) }
    assertThrows(IllegalArgumentException::class.java) { RetryPolicy(initialDelayMs = -1L) }
  }
  @Test
  fun `command lifecycle events share a stable id and expose attempt timing`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      val events = mutableListOf<CommandTraceEvent>()
      val observer = object : StoreObserver {
        override fun onCommandEvent(event: CommandTraceEvent) {
          events += event
        }
      }
      val store = LegacyEkamStore(
        name = "CommandIdentityStore",
        initialState = SampleState(),
        reducer = reducer,
        effectHandler = object : EffectHandler<SampleCommand, SampleIntent> {
          override suspend fun handle(command: SampleCommand, emit: suspend (SampleIntent) -> Unit) {
            delay(25L)
            emit(SampleIntent.Done("finished"))
          }
        },
        parentScope = this,
        dispatchers = TestDispatchers(dispatcher),
        clock = FixedClock(),
        observers = listOf(observer),
        enableInspector = false,
      )

      store.send(SampleIntent.RunParallel("identity"))
      runCurrent()
      advanceUntilIdle()

      val commandEvents = events.filter { it.commandName == "ParallelJob" }
      assertEquals(
        listOf(CommandOutcome.Scheduled, CommandOutcome.Started, CommandOutcome.Executed),
        commandEvents.map { it.outcome },
      )
      assertEquals(1, commandEvents.map { it.commandId }.distinct().size)
      assertTrue(commandEvents.first().commandId.isNotBlank())
      assertEquals(null, commandEvents.first().attempt)
      assertEquals(1, commandEvents[1].attempt)
      assertEquals(1, commandEvents.last().attempt)
      assertTrue(checkNotNull(commandEvents.last().durationMillis) >= 0L)

      store.close()
    }
  }

}
