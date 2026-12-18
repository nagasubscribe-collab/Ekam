package com.ekam.mvi.platform

import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamResult
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EkamPlatformPortsTest {

  private class MutableClock(private var nowMs: Long = 1_700_000_000_000L) : EkamClock {
    override fun nowEpochMillis(): Long = nowMs
    fun advanceDays(days: Long) { nowMs += days * 24L * 60L * 60L * 1000L }
  }

  private enum class CtaVariant { Control, Express, Social }

  private object TrackedClick : EkamIntent, TrackableIntent {
    override fun toAnalyticsEvent() = AnalyticsEvent("cta_clicked", mapOf("source" to "test"))
  }

  @Test
  fun `DefaultEkamExperiments provides deterministic sticky bucketing, deduplicates exposure, and supports QA override`() {
    val clock = MutableClock()
    val analytics = DefaultEkamAnalytics(clock)
    val session = DefaultSessionProvider()
    val experiments = DefaultEkamExperiments(session, analytics)

    val experiment = EkamExperiment(
      key = "checkout_cta_test",
      variants = CtaVariant.entries,
      defaultVariant = CtaVariant.Control,
    )

    val first = experiments.evaluate(experiment, trackExposure = true)
    val second = experiments.evaluate(experiment, trackExposure = true)

    assertEquals(first.variant, second.variant)
    assertFalse(first.isOverridden)
    val exposureEvents = analytics.recentEvents.value.filter { it.name == "experiment_exposure" }
    assertEquals(1, exposureEvents.size)

    val forcedVariant = CtaVariant.entries.first { it != first.variant }
    experiments.forceVariant(experiment, forcedVariant)
    val overridden = experiments.evaluate(experiment, trackExposure = true)
    assertEquals(forcedVariant, overridden.variant)
    assertTrue(overridden.isOverridden)
    assertEquals(2, analytics.recentEvents.value.count { it.name == "experiment_exposure" })
  }

  @Test
  fun `DefaultFeatureFlags updates reactive observers on override`() {
    val flags = DefaultFeatureFlags(initialValues = mapOf("ai_notes" to true))
    val aiFlag = BooleanFlag("ai_notes", defaultValue = true)
    assertTrue(flags.isEnabled(aiFlag))

    flags.setOverride("ai_notes", false)
    assertFalse(flags.isEnabled(aiFlag))
  }

  @Test
  fun `LocalOnDeviceNlpAi streams tokens, summarizes text, and classifies sentiment deterministically`() = runTest {
    val ai = LocalOnDeviceNlpAi()
    val status = ai.checkAvailability()
    assertTrue(status is OnDeviceAiStatus.Available)

    val chunks = ai.generateTextStream(
      OnDevicePromptRequest("Give pour-over brew notes for Ethiopia Yirgacheffe."),
    ).toList()
    assertTrue(chunks.isNotEmpty())
    assertTrue(chunks.last().isFinal)
    val fullText = chunks.joinToString("") { it.deltaText }
    assertTrue(fullText.length > 20)

    val summary = ai.summarize("First important sentence about Ekam MVI. Second detail about concurrency. Third note about testing.")
    assertTrue(summary.getOrNull()?.isNotEmpty() == true)

    val classification = ai.classify(
      text = "I love how crisp and bright this Ethiopian coffee tastes!",
      labels = listOf("Positive", "Neutral", "Negative"),
    )
    assertEquals("Positive", classification.getOrNull()?.topLabel)
  }

  @Test
  fun `DefaultThrottledAppReviewer enforces minActions and cooldown window using EkamClock`() = runTest {
    val clock = MutableClock()
    val kv = InMemoryKeyValueStore()
    val reviewer = DefaultThrottledAppReviewer(
      kvStore = kv,
      clock = clock,
      minActionsRequired = 2,
      cooldownMillis = 7L * 24L * 60L * 60L * 1000L,
    )

    val first = reviewer.recordQualifyingAction("order_completed")
    assertTrue(first is ReviewPromptResult.ThrottledMinActions)

    val second = reviewer.recordQualifyingAction("order_completed")
    assertTrue(second is ReviewPromptResult.Triggered)

    val thirdTooSoon = reviewer.recordQualifyingAction("order_completed")
    assertTrue(thirdTooSoon is ReviewPromptResult.ThrottledCooldown)

    clock.advanceDays(8)
    val afterCooldown = reviewer.recordQualifyingAction("order_completed")
    assertTrue(afterCooldown is ReviewPromptResult.Triggered)
  }

  @Test
  fun `AuthHeaderNetworkInterceptor injects bearer header only when authenticated`() = runTest {
    val session = DefaultSessionProvider()
    val interceptor = AuthHeaderNetworkInterceptor(session)
    val baseRequest = EkamHttpRequest(url = "https://api.roastops.ekam.dev/orders", method = EkamHttpMethod.POST)

    var guestForwarded: EkamHttpRequest? = null
    interceptor.intercept(baseRequest) { forwarded ->
      guestForwarded = forwarded
      EkamResult.Success(EkamHttpResponse(200, "{}", emptyMap(), 1L))
    }
    assertFalse(guestForwarded!!.headers.containsKey("Authorization"))

    session.signInDemoUser("Barista Priya")
    var authedForwarded: EkamHttpRequest? = null
    interceptor.intercept(baseRequest) { forwarded ->
      authedForwarded = forwarded
      EkamResult.Success(EkamHttpResponse(200, "{}", emptyMap(), 1L))
    }
    assertTrue(authedForwarded!!.headers["Authorization"]?.startsWith("Bearer ekam_demo_jwt_") == true)
  }

  @Test
  fun `LocalDemoEkamHttpClient applies middleware once before delegating real URLs`() = runTest {
    var interceptorCalls = 0
    var delegatedRequest: EkamHttpRequest? = null
    val realClient = object : EkamHttpClient {
      override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
        delegatedRequest = request
        return EkamResult.Success(EkamHttpResponse(200, "{}", emptyMap(), 1L))
      }
    }
    val interceptor = EkamNetworkInterceptor { request, proceed ->
      interceptorCalls += 1
      proceed(request.copy(headers = request.headers + ("X-Test-Middleware" to "present")))
    }
    val client = LocalDemoEkamHttpClient(realClient, interceptors = listOf(interceptor))

    client.execute(EkamHttpRequest(url = "https://api.example.test/orders"))

    assertEquals(1, interceptorCalls)
    assertEquals("present", delegatedRequest?.headers?.get("X-Test-Middleware"))
  }

  @Test
  fun `CrashBreadcrumbObserver and AnalyticsStoreObserver record store intents automatically`() {
    val clock = MutableClock()
    val analytics = DefaultEkamAnalytics(clock)
    val crashReporter = DefaultCrashReporter(clock)

    AnalyticsStoreObserver(analytics).onIntentReceived("DemoStore", TrackedClick)
    CrashBreadcrumbObserver(crashReporter).onIntentReceived("DemoStore", TrackedClick)

    assertEquals(1, analytics.recentEvents.value.size)
    assertEquals("cta_clicked", analytics.recentEvents.value.first().name)
    assertEquals(1, crashReporter.recentBreadcrumbs.value.size)
    assertTrue(crashReporter.recentBreadcrumbs.value.first().category.contains("DemoStore"))
  }
}
