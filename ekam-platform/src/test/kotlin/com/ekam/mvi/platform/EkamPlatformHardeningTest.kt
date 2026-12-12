package com.ekam.mvi.platform

import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class EkamPlatformHardeningTest {

  private class RotatingSessionProvider(
    initialToken: String,
    private val nextToken: String?,
  ) : EkamSessionProvider {
    private val _session = MutableStateFlow<EkamSession>(
      EkamSession.Authenticated("u1", "User", "u@ekam.dev", initialToken),
    )
    override val session: StateFlow<EkamSession> = _session.asStateFlow()
    val refreshCalls = AtomicInteger(0)

    override suspend fun getAccessToken(): String? =
      (_session.value as? EkamSession.Authenticated)?.accessToken

    override suspend fun refreshAccessToken(failedToken: String?): String? {
      refreshCalls.incrementAndGet()
      delay(40L) // Simulate network refresh latency while peers wait on Mutex
      val refreshed = nextToken ?: return null
      _session.value = EkamSession.Authenticated("u1", "User", "u@ekam.dev", refreshed)
      return refreshed
    }

    override suspend fun signInDemoUser(displayName: String, email: String) = Unit
    override suspend fun signOut() {
      _session.value = EkamSession.Guest()
    }
  }

  @Test
  fun `AuthHeaderNetworkInterceptor coalesces concurrent 401 failures into a single token refresh`(): Unit = runBlocking {
    val session = RotatingSessionProvider(initialToken = "expired_jwt", nextToken = "fresh_jwt_v2")
    val interceptor = AuthHeaderNetworkInterceptor(session)

    val results = (1..5).map { idx ->
      async {
        interceptor.intercept(EkamHttpRequest("https://api.ekam.dev/orders/$idx")) { req ->
          if (req.headers["Authorization"] == "Bearer fresh_jwt_v2") {
            EkamResult.Success(EkamHttpResponse(200, "ok-$idx"))
          } else {
            EkamResult.Failure(EkamError("HTTP_401", "Unauthorized", recoverable = false))
          }
        }
      }
    }.awaitAll()

    assertEquals(1, session.refreshCalls.get())
    assertTrue(results.all { it is EkamResult.Success && it.value.statusCode == 200 })
  }

  @Test
  fun `AuthHeaderNetworkInterceptor returns 401 cleanly without looping when refresh fails`(): Unit = runBlocking {
    val session = RotatingSessionProvider(initialToken = "expired_jwt", nextToken = null)
    val interceptor = AuthHeaderNetworkInterceptor(session)
    val proceedCount = AtomicInteger(0)

    val result = interceptor.intercept(EkamHttpRequest("https://api.ekam.dev/me")) {
      proceedCount.incrementAndGet()
      EkamResult.Failure(EkamError("HTTP_401", "Unauthorized", recoverable = false))
    }

    assertEquals(1, session.refreshCalls.get())
    assertEquals(1, proceedCount.get())
    assertEquals("HTTP_401", result.errorOrNull()?.code)
  }

  @Test
  fun `CrashBreadcrumbObserver records EventSource exceptions with store and source metadata`() {
    val crashReporter = DefaultCrashReporter()
    val observer = CrashBreadcrumbObserver(crashReporter)

    observer.onEventSourceError(
      storeName = "OrdersStore",
      sourceName = "OrdersWebSocket",
      throwable = IllegalStateException("stream closed"),
    )

    val crash = crashReporter.recentCrashes.value.single()
    assertEquals("OrdersStore", crash.metadata["store"])
    assertEquals("OrdersWebSocket", crash.metadata["event_source"])
    assertEquals("stream closed", crash.message)
  }
}
