package com.ekam.mvi.platform

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.TraceEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class EkamPlatformExtendedTest {

  private class FixedClock(private var nowMs: Long = 1_700_000_000_000L) : EkamClock {
    override fun nowEpochMillis(): Long = nowMs
  }

  private data class DummyState(val v: Int = 0) : EkamState

  private class StubConnectivity(initialOffline: Boolean = false) : EkamConnectivity {
    private val _status = MutableStateFlow<ConnectivityStatus>(
      if (initialOffline) ConnectivityStatus.Offline else ConnectivityStatus.Online(NetworkTransport.Wifi, false),
    )
    override val status: StateFlow<ConnectivityStatus> = _status.asStateFlow()
    private val _sim = MutableStateFlow(initialOffline)
    override val isSimulatedOffline: StateFlow<Boolean> = _sim.asStateFlow()
    override fun setSimulatedOffline(offline: Boolean) {
      _sim.value = offline
      _status.value = if (offline) ConnectivityStatus.Offline else ConnectivityStatus.Online(NetworkTransport.Wifi, false)
    }
  }

  private class StubAiEngine(
    override val engineName: String,
    private val status: OnDeviceAiStatus,
    private val failGenerate: Boolean = false,
  ) : EkamOnDeviceAi {
    var closed = false
      private set

    override suspend fun checkAvailability(): OnDeviceAiStatus = status
    override fun downloadModel(): Flow<ModelDownloadProgress> = flowOf(ModelDownloadProgress.Completed)
    override suspend fun generateText(request: OnDevicePromptRequest): EkamResult<OnDevicePromptResponse> =
      if (failGenerate) {
        EkamResult.Failure(EkamError("PRIMARY_FAIL", "Hardware unavailable"))
      } else {
        EkamResult.Success(OnDevicePromptResponse("Primary reply for ${request.prompt}", engineName, 5L))
      }

    override fun generateTextStream(request: OnDevicePromptRequest): Flow<OnDeviceStreamChunk> = flow {
      emit(OnDeviceStreamChunk("Hello ", engineName, isFinal = false))
      emit(OnDeviceStreamChunk("Ekam", engineName, isFinal = false))
      emit(OnDeviceStreamChunk("", engineName, isFinal = true))
    }

    override suspend fun summarize(text: String, maxBullets: Int): EkamResult<List<String>> =
      EkamResult.Success(listOf("Bullet 1", "Bullet 2").take(maxBullets))

    override suspend fun classify(text: String, labels: List<String>): EkamResult<OnDeviceClassification> =
      EkamResult.Success(OnDeviceClassification(labels.first(), mapOf(labels.first() to 1.0f), engineName))

    override fun close() {
      closed = true
    }
  }

  @Test
  fun `DefaultEkamLogger forwards to LogSink and logs Warn or Error as crash breadcrumbs`() {
    val clock = FixedClock()
    val crashReporter = DefaultCrashReporter(clock)
    val sinkEntries = mutableListOf<LogEntry>()
    val logger = DefaultEkamLogger(clock = clock, crashReporter = crashReporter, extraSinks = listOf(LogSink { sinkEntries += it }))

    logger.d("TagA", "debug msg")
    logger.i("TagA", "info msg")
    logger.w("TagB", "warn msg")
    logger.e("TagC", "error msg", IllegalStateException("boom"))

    assertEquals(4, logger.recentLogs.value.size)
    assertEquals(4, sinkEntries.size)
    assertEquals("boom", logger.recentLogs.value.last().errorMessage)
    // Only Warn and Error should leave crash breadcrumbs
    assertEquals(2, crashReporter.recentBreadcrumbs.value.size)
    assertTrue(crashReporter.recentBreadcrumbs.value[0].category == "log:warn")
    assertTrue(crashReporter.recentBreadcrumbs.value[1].category == "log:error")
  }

  @Test
  fun `DefaultCrashReporter enriches crash records with custom keys, userId, and trailing breadcrumbs`() {
    val clock = FixedClock()
    val crashReporter = DefaultCrashReporter(clock)
    crashReporter.setCustomKey("env", "staging")
    crashReporter.setUserId("usr_99")
    crashReporter.leaveBreadcrumb("Opened cart", category = "nav")

    crashReporter.recordException(IllegalStateException("payment_timeout"), mapOf("step" to "checkout"))

    val crash = crashReporter.recentCrashes.value.single()
    assertEquals("IllegalStateException", crash.exceptionType)
    assertEquals("payment_timeout", crash.message)
    assertEquals("staging", crash.metadata["env"])
    assertEquals("usr_99", crash.metadata["userId"])
    assertEquals("checkout", crash.metadata["step"])
    assertEquals(1, crash.breadcrumbs.size)
  }

  @Test
  fun `AndroidPerfettoTracer measure and PerformanceStoreObserver record spans safely`() {
    val clock = FixedClock()
    val tracer = AndroidPerfettoTracer(clock)

    val value = tracer.measure("load_catalog", mapOf("source" to "cache")) { 42 }
    assertEquals(42, value)

    val trace = tracer.startTrace("manual_span")
    trace.putAttribute("k", "v")
    trace.stop()
    trace.stop() // idempotent second stop should not duplicate span

    PerformanceStoreObserver(tracer).onTransition(
      TraceEntry(
        index = 0,
        storeName = "CartStore",
        timestampMs = clock.nowEpochMillis(),
        intentSummary = "AddItem",
        stateSnapshot = DummyState(),
        stateSummary = "DummyState(v=0)",
        diffs = emptyList(),
        commands = emptyList(),
        effects = emptyList(),
        reducerDurationMicros = 320L,
      ),
    )

    assertEquals(3, tracer.recentSpans.value.size)
    assertEquals("load_catalog", tracer.recentSpans.value[0].name)
    assertEquals("v", tracer.recentSpans.value[1].attributes["k"])
    assertEquals("reducer:CartStore", tracer.recentSpans.value[2].name)
    assertEquals(320L, tracer.recentSpans.value[2].durationMicros)
  }

  @Test
  fun `LocalDemoEkamHttpClient handles Healthy, ServerError500, offline mode, and realClient delegation`() = runTest {
    val session = DefaultSessionProvider()
    session.signInDemoUser("Priya")
    val connectivity = StubConnectivity(initialOffline = false)
    var realCalledWithUrl: String? = null
    val realClient = object : EkamHttpClient {
      override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
        realCalledWithUrl = request.url
        return EkamResult.Success(EkamHttpResponse(201, "delegated"))
      }
    }

    val demoClient = LocalDemoEkamHttpClient(
      realClient = realClient,
      interceptors = listOf(AuthHeaderNetworkInterceptor(session)),
      connectivity = connectivity,
    )

    // Healthy local ekam:// route succeeds and captures Authorization header
    val ok = demoClient.execute(EkamHttpRequest("ekam://roastops/catalog"))
    assertTrue(ok is EkamResult.Success)
    assertTrue(demoClient.lastCapturedHeaders.value.containsKey("Authorization"))

    // ServerError500 returns recoverable HTTP_500
    demoClient.setSimulationMode(NetworkSimulationMode.ServerError500)
    val err500 = demoClient.execute(EkamHttpRequest("ekam://roastops/catalog"))
    assertEquals("HTTP_500", err500.errorOrNull()?.code)
    assertEquals(true, err500.errorOrNull()?.recoverable)

    // Offline connectivity fails with OFFLINE
    demoClient.setSimulationMode(NetworkSimulationMode.Healthy)
    connectivity.setSimulatedOffline(true)
    val offline = demoClient.execute(EkamHttpRequest("ekam://roastops/catalog"))
    assertEquals("OFFLINE", offline.errorOrNull()?.code)

    // Non-ekam:// URL delegates directly to realClient
    connectivity.setSimulatedOffline(false)
    val delegated = demoClient.execute(EkamHttpRequest("https://api.example.com/v1/beans"))
    assertEquals("https://api.example.com/v1/beans", realCalledWithUrl)
    assertEquals(201, delegated.getOrNull()?.statusCode)
  }

  @Test
  fun `HybridOnDeviceAi prefers available primary and falls back on unavailable or primary error`() = runTest {
    val fallback = StubAiEngine("FallbackNLP", OnDeviceAiStatus.Available("FallbackNLP"))

    // Case 1: Primary available and succeeds
    val availablePrimary = StubAiEngine("GeminiNano", OnDeviceAiStatus.Available("GeminiNano"))
    val hybridPrimary = HybridOnDeviceAi(primary = availablePrimary, fallback = fallback)
    val primaryRes = hybridPrimary.generateText(OnDevicePromptRequest("hello"))
    assertEquals("GeminiNano", primaryRes.getOrNull()?.engineName)
    assertTrue(primaryRes.getOrNull()!!.text.contains("Primary reply"))

    // Case 2: Primary available but inference fails -> falls back seamlessly
    val failingPrimary = StubAiEngine("GeminiNano", OnDeviceAiStatus.Available("GeminiNano"), failGenerate = true)
    val hybridRecover = HybridOnDeviceAi(primary = failingPrimary, fallback = fallback)
    val recoverRes = hybridRecover.generateText(OnDevicePromptRequest("hello"))
    assertTrue(recoverRes is EkamResult.Success)
    assertTrue(recoverRes.getOrNull()!!.engineName.contains("fallback"))

    // Case 3: Primary unavailable -> inspects primary accurately while checkAvailability reports fallback ready
    val unavailablePrimary = StubAiEngine("GeminiNano", OnDeviceAiStatus.Unavailable("GeminiNano", "No AICore"))
    val hybridFallback = HybridOnDeviceAi(primary = unavailablePrimary, fallback = fallback)
    assertTrue(hybridFallback.inspectPrimaryStatus() is OnDeviceAiStatus.Unavailable)
    val avail = hybridFallback.checkAvailability()
    assertTrue(avail is OnDeviceAiStatus.Available)
    assertTrue(avail.engineName.contains("fallback"))

    hybridFallback.close()
    assertTrue(unavailablePrimary.closed)
    assertTrue(fallback.closed)
  }

  @Test
  fun `LocalOnDeviceNlpAi handles empty labels failure and short text summary`() = runTest {
    val nlp = LocalOnDeviceNlpAi()
    val badClassify = nlp.classify("test", emptyList())
    assertEquals("INVALID_LABELS", badClassify.errorOrNull()?.code)

    val shortSummary = nlp.summarize("Short", maxBullets = 2)
    assertEquals(listOf("Short"), shortSummary.getOrNull())
  }

  @Test
  fun `createAppUpdateChildStore manages availability, download, completion effect, and banner dismiss`(): Unit = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val instantUpdater = object : EkamAppUpdater {
      override suspend fun checkForUpdate(): UpdateAvailability =
        UpdateAvailability.Available(versionName = "2.0.0", releaseNotes = "Fast")

      override fun startUpdateFlow(mode: UpdateMode): Flow<UpdateProgress> = flow {
        emit(UpdateProgress.Downloading(50))
        emit(UpdateProgress.DownloadedReadyToInstall)
      }

      override suspend fun completeFlexibleUpdate(): UpdateProgress = UpdateProgress.Installed
    }

    val store = createAppUpdateChildStore(updater = instantUpdater, scope = scope, autoCheck = true)

    try {
      withTimeout(3_000L) {
        val loaded = store.state.first { it.availability is UpdateAvailability.Available }
        assertEquals("2.0.0", (loaded.availability as UpdateAvailability.Available).versionName)

        store.dispatch(AppUpdateContract.Intent.StartUpdate(UpdateMode.Flexible))
        store.state.first { it.progress == UpdateProgress.DownloadedReadyToInstall }

        store.dispatch(AppUpdateContract.Intent.CompleteInstall)
        val installedEffect = store.effects.first()
        assertEquals(AppUpdateContract.Effect.UpdateInstalled("2.0.0"), installedEffect)
        val installedState = store.state.first { it.progress == UpdateProgress.Installed }
        assertEquals(UpdateAvailability.UpToDate, installedState.availability)

        store.dispatch(AppUpdateContract.Intent.DismissBanner)
        store.state.first { it.dismissed }
      }
    } finally {
      store.close()
      scope.cancel()
    }
  }

  @Test
  fun `createOnDeviceAiChildStore streams chunks, summarizes, classifies, and closes engine`(): Unit = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val stubAi = StubAiEngine("TestNano", OnDeviceAiStatus.Available("TestNano"))
    val store = createOnDeviceAiChildStore(ai = stubAi, scope = scope, name = "TestAiChild")

    try {
      withTimeout(3_000L) {
        val ready = store.state.first { it.status is OnDeviceAiStatus.Available }
        assertEquals("TestNano", ready.activeEngine)

        store.dispatch(OnDeviceAiContract.Intent.GenerateStream("brew"))
        val streamed = store.state.first { !it.isStreaming && it.streamedOutput == "Hello Ekam" }
        assertEquals("Hello Ekam", streamed.streamedOutput)
        val completedEffect = store.effects.first()
        assertEquals(OnDeviceAiContract.Effect.GenerationCompleted("Hello Ekam"), completedEffect)

        store.dispatch(OnDeviceAiContract.Intent.SummarizeText("Long article"))
        val summarized = store.state.first { it.summaryBullets.isNotEmpty() }
        assertEquals(listOf("Bullet 1", "Bullet 2"), summarized.summaryBullets)

        store.dispatch(OnDeviceAiContract.Intent.ClassifyText("bug", listOf("Bug", "Feature")))
        val classified = store.state.first { it.classification != null }
        assertEquals("Bug", classified.classification?.topLabel)
      }
    } finally {
      store.closeAndJoin()
      assertTrue(stubAi.closed)
      assertNull(store.state.value.errorMessage)
      scope.cancel()
    }
  }
}
