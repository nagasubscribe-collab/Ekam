package com.ekam.mvi.testing

import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.createStore
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamHttpResponse
import com.ekam.mvi.platform.EkamRoute
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.EkamWorkState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EkamTestingKitTest {

  private data class CounterState(val count: Int = 0, val status: String = "idle")

  private sealed interface CounterAction {
    data object Increment : CounterAction
    data object TriggerDelayed : CounterAction
  }

  private sealed interface CounterEvent {
    data class Announced(val count: Int) : CounterEvent
  }

  private data class DemoRoute(override val route: String) : EkamRoute

  @Test
  fun `StoreTestHarness tests virtual-time state transitions and consumes events deterministically`() {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) {
      val clock = TestClock(1_700_000_000_000L)
      val dispatchers = TestEkamDispatchers(dispatcher)
      val store = createStore<CounterState, CounterAction, CounterEvent>(
        name = "HarnessTestStore",
        initialState = CounterState(),
        scope = this,
        runtime = EkamRuntime(dispatchers = dispatchers, clock = clock),
      ) {
        on<CounterAction.Increment> {
          val nextCount = currentState.count + 1
          update { copy(count = nextCount) }
          emitEvent(CounterEvent.Announced(nextCount))
        }
        on<CounterAction.TriggerDelayed> {
          update { copy(status = "pending") }
          task(key = "wait_and_finish") {
            delay(500L)
            update { copy(status = "done") }
          }
        }
      }

      store.test(this) {
        assertStateEquals(CounterState(count = 0, status = "idle"))
        assertNoEvents()

        send(CounterAction.Increment)
        advanceUntilIdle()
        assertState("count should increment") { it.count == 1 }
        assertEvents(CounterEvent.Announced(1))
        assertNoEvents()

        dispatch(CounterAction.TriggerDelayed)
        advanceTimeBy(200L)
        assertState { it.status == "pending" }

        advanceUntilIdle()
        assertStateEquals(CounterState(count = 1, status = "done"))
      }
    }
  }

  @Test
  fun `TestClock and TestEkamDispatchers provide deterministic time and dispatcher routing`() {
    val clock = TestClock(1_000L)
    assertEquals(1_000L, clock.nowEpochMillis())
    clock.advanceBy(500L)
    assertEquals(1_500L, clock.nowEpochMillis())
    clock.set(9_999L)
    assertEquals(9_999L, clock.nowEpochMillis())

    val dispatcher = StandardTestDispatcher()
    val bundle = TestEkamDispatchers(dispatcher)
    assertEquals(dispatcher, bundle.main)
    assertEquals(dispatcher, bundle.io)
    assertEquals(dispatcher, bundle.default)
  }

  @Test
  fun `FakeConnectivity, FakePerformanceTracer, FakeWorkScheduler, and RecordingNavigator behave deterministically`() = runTest {
    val clock = TestClock(5_000L)

    val connectivity = FakeConnectivity()
    assertTrue(connectivity.status.value is ConnectivityStatus.Online)
    assertFalse(connectivity.isSimulatedOffline.value)
    connectivity.setSimulatedOffline(true)
    assertEquals(ConnectivityStatus.Offline, connectivity.status.value)
    assertTrue(connectivity.isSimulatedOffline.value)

    val tracer = FakePerformanceTracer(clock)
    val trace = tracer.startTrace("render", mapOf("screen" to "home"))
    trace.putAttribute("step", "1")
    trace.stop()
    assertEquals(1, tracer.recentSpans.value.size)
    assertEquals(100L, tracer.recentSpans.value.first().durationMicros)
    assertEquals("1", tracer.recentSpans.value.first().attributes["step"])

    val scheduler = FakeWorkScheduler(clock)
    scheduler.enqueueUnique(EkamWorkRequest("sync_1", "Sync", mapOf("id" to "1")))
    assertEquals(EkamWorkState.Succeeded, scheduler.observeJobState("sync_1").first())
    scheduler.cancel("sync_1")
    assertEquals(EkamWorkState.Cancelled, scheduler.observeJobState("sync_1").first())

    val nav = RecordingNavigator()
    nav.navigate(DemoRoute("roastops/cart"))
    nav.openDeepLink("ekam://lab")
    assertTrue(nav.popBackStack())
    assertEquals(listOf("roastops/cart", "ekam://lab"), nav.navigatedRoutes)
    assertEquals(1, nav.popCount)
  }

  @Test
  fun `FakeEkamPlatform creates a full 15-port container on pure JVM with custom HTTP handler`() = runTest {
    val clock = TestClock(10_000L)
    val platform = FakeEkamPlatform.create(
      clock = clock,
      httpHandler = { req ->
        EkamResult.Success(EkamHttpResponse(202, """{"url":"${req.url}"}""", latencyMs = 3L))
      },
    )

    val response = platform.httpClient.execute(EkamHttpRequest("https://api.test.local/ping"))
    assertEquals(202, response.getOrNull()?.statusCode)
    assertTrue(response.getOrNull()!!.body.contains("api.test.local"))
    assertEquals("Local On-Device NLP", platform.onDeviceAi.engineName)
    assertEquals(3, platform.defaultObservers().size)
  }
}
