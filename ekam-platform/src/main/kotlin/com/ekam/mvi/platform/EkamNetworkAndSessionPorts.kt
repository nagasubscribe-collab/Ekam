package com.ekam.mvi.platform

import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Callback
import okhttp3.Call
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

// ---------------------------------------------------------------------------
// Port 5: Auth / Session Provider (Swappable for Credential Manager, OAuth2, Firebase Auth)
// ---------------------------------------------------------------------------

/**
 * Represents the active user identity state used for API authorization and sticky A/B bucketing.
 */
sealed interface EkamSession {
  /** Stable anonymous or authenticated identifier hashed by [EkamExperiments] for sticky bucketing. */
  val stableBucketingId: String

  /** Unauthenticated guest session backed by an anonymous device/install identifier. */
  data class Guest(
    val anonymousId: String = "anon-ekam-device",
  ) : EkamSession {
    override val stableBucketingId: String = anonymousId
  }

  /** Signed-in user session holding profile metadata and a bearer [accessToken]. */
  data class Authenticated(
    val userId: String,
    val displayName: String,
    val email: String,
    val accessToken: String,
  ) : EkamSession {
    override val stableBucketingId: String = userId
  }
}

/**
 * Pluggable Authentication & Session port (Port 5). Swap [DefaultSessionProvider] for Firebase Auth,
 * Jetpack Credential Manager, or AppAuth OAuth2 inside [EkamPlatform.build].
 */
interface EkamSessionProvider {
  /** Reactive [StateFlow] emitting the active [EkamSession]. */
  val session: StateFlow<EkamSession>

  /** Returns the current bearer access token if authenticated, or `null` for guests. */
  suspend fun getAccessToken(): String?

  /**
   * Optional token-refresh hook invoked by [AuthHeaderNetworkInterceptor] under a single-flight
   * lock when an API request fails with `HTTP_401`.
   *
   * Return the newly minted access token to replay the failed request once, or `null` if refresh
   * is unsupported or the session has expired.
   *
   * @param failedToken The access token that triggered the `401` response, if any.
   */
  suspend fun refreshAccessToken(failedToken: String? = null): String? = null

  /** Signs in a demo user (primarily used by the showcase Lab and local QA). */
  suspend fun signInDemoUser(displayName: String = "Aarav Rao", email: String = "aarav@roastops.dev")

  /** Clears authenticated credentials and returns to [EkamSession.Guest]. */
  suspend fun signOut()
}

/** Default in-memory [EkamSessionProvider] supporting instant Guest/Authenticated toggling. */
class DefaultSessionProvider(
  initialSession: EkamSession = EkamSession.Guest(),
) : EkamSessionProvider {
  private val _session = MutableStateFlow(initialSession)
  override val session: StateFlow<EkamSession> = _session.asStateFlow()

  override suspend fun getAccessToken(): String? =
    (_session.value as? EkamSession.Authenticated)?.accessToken

  override suspend fun signInDemoUser(displayName: String, email: String) {
    _session.value = EkamSession.Authenticated(
      userId = "usr_ekam_42",
      displayName = displayName,
      email = email,
      accessToken = "ekam_demo_jwt_9f3c7a21",
    )
  }

  override suspend fun signOut() {
    _session.value = EkamSession.Guest()
  }
}

// ---------------------------------------------------------------------------
// Port 6: Networking Client (Swappable for Retrofit, Ktor, Apollo GraphQL, Cronet)
// ---------------------------------------------------------------------------

/** HTTP verbs supported by [EkamHttpClient]. */
enum class EkamHttpMethod { GET, POST, PUT, PATCH, DELETE }

/**
 * Immutable HTTP request descriptor executed by [EkamHttpClient].
 *
 * @property url Absolute target URL (or `ekam://` demo route handled by [LocalDemoEkamHttpClient]).
 * @property method HTTP method (defaults to [EkamHttpMethod.GET]).
 * @property headers Request HTTP headers.
 * @property body Optional UTF-8 request body payload.
 * @property contentType MIME type of [body] (defaults to `"application/json"`).
 */
data class EkamHttpRequest(
  val url: String,
  val method: EkamHttpMethod = EkamHttpMethod.GET,
  val headers: Map<String, String> = emptyMap(),
  val body: String? = null,
  val contentType: String = "application/json",
)

/**
 * Immutable HTTP response returned inside [EkamResult.Success] by [EkamHttpClient].
 *
 * @property statusCode HTTP status code (e.g., `200`, `201`).
 * @property body Response payload decoded as UTF-8 text.
 * @property headers Response HTTP headers.
 * @property latencyMs Measured round-trip duration in milliseconds.
 */
data class EkamHttpResponse(
  val statusCode: Int,
  val body: String,
  val headers: Map<String, String> = emptyMap(),
  val latencyMs: Long = 0L,
) {
  /** `true` when [statusCode] lies in the `200..299` range. */
  val isSuccessful: Boolean
    get() = statusCode in 200..299
}

/**
 * Suspending request/response middleware chain contract executed before [EkamHttpClient] dispatches
 * over the wire (e.g., auth headers, correlation IDs, logging, or token refresh).
 */
fun interface EkamNetworkInterceptor {
  /** Intercepts [request], optionally transforms it, and delegates to [proceed]. */
  suspend fun intercept(
    request: EkamHttpRequest,
    proceed: suspend (EkamHttpRequest) -> EkamResult<EkamHttpResponse>,
  ): EkamResult<EkamHttpResponse>
}

/**
 * Built-in [EkamNetworkInterceptor] that automatically injects `Authorization: Bearer <token>`
 * whenever [sessionProvider] holds an active access token, and performs **single-flight 401 token
 * refresh** (coalesced via a [Mutex]) so concurrent unauthorized calls trigger only one refresh
 * request before replaying once with the fresh token.
 */
class AuthHeaderNetworkInterceptor(
  private val sessionProvider: EkamSessionProvider,
) : EkamNetworkInterceptor {
  private val refreshMutex = Mutex()

  override suspend fun intercept(
    request: EkamHttpRequest,
    proceed: suspend (EkamHttpRequest) -> EkamResult<EkamHttpResponse>,
  ): EkamResult<EkamHttpResponse> {
    val initialToken = sessionProvider.getAccessToken()
    val result = proceed(attachBearer(request, initialToken))
    if (result is EkamResult.Failure && result.error.code == "HTTP_401") {
      val freshToken = refreshMutex.withLock {
        val currentToken = sessionProvider.getAccessToken()
        if (!currentToken.isNullOrBlank() && currentToken != initialToken) {
          currentToken
        } else {
          sessionProvider.refreshAccessToken(failedToken = initialToken)
        }
      }
      if (!freshToken.isNullOrBlank() && freshToken != initialToken) {
        return proceed(attachBearer(request, freshToken))
      }
    }
    return result
  }

  private fun attachBearer(request: EkamHttpRequest, token: String?): EkamHttpRequest =
    if (!token.isNullOrBlank()) {
      request.copy(headers = request.headers + ("Authorization" to "Bearer $token"))
    } else {
      request
    }
}

/**
 * Pluggable HTTP networking port (Port 6). Swap [OkHttpEkamClient] for Retrofit, Ktor Client,
 * Cronet, or Apollo GraphQL inside [EkamPlatform.build].
 */
interface EkamHttpClient {
  /** Executes [request] asynchronously and returns an [EkamResult] without throwing on HTTP errors. */
  suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse>
}

/**
 * Production default [EkamHttpClient] backed by OkHttp with pluggable [EkamNetworkInterceptor]s
 * and automatic performance tracing.
 */
class OkHttpEkamClient(
  private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build(),
  private val interceptors: List<EkamNetworkInterceptor> = emptyList(),
  private val performanceTracer: EkamPerformanceTracer? = null,
) : EkamHttpClient {

  override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
    return runChain(0, request)
  }

  private suspend fun runChain(index: Int, request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
    if (index < interceptors.size) {
      return interceptors[index].intercept(request) { next -> runChain(index + 1, next) }
    }
    return executeRaw(request)
  }

  /** Enqueues the request and cancels the underlying OkHttp call when its coroutine is cancelled. */
  private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
      override fun onFailure(call: Call, failure: java.io.IOException) {
        if (continuation.isActive) continuation.resumeWithException(failure)
      }

      override fun onResponse(call: Call, response: Response) {
        if (continuation.isActive) continuation.resume(response) else response.close()
      }
    })
  }

  private suspend fun executeRaw(request: EkamHttpRequest): EkamResult<EkamHttpResponse> =
    withContext(Dispatchers.IO) {
      val trace = performanceTracer?.startTrace("http:${request.method.name}", mapOf("url" to request.url.take(60)))
      val start = System.currentTimeMillis()
      try {
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (k, v) -> builder.addHeader(k, v) }
        val reqBody = request.body?.toRequestBody(request.contentType.toMediaTypeOrNull())
        when (request.method) {
          EkamHttpMethod.GET -> builder.get()
          EkamHttpMethod.POST -> builder.post(reqBody ?: "".toRequestBody(null))
          EkamHttpMethod.PUT -> builder.put(reqBody ?: "".toRequestBody(null))
          EkamHttpMethod.PATCH -> builder.patch(reqBody ?: "".toRequestBody(null))
          EkamHttpMethod.DELETE -> if (reqBody != null) builder.delete(reqBody) else builder.delete()
        }
        okHttpClient.newCall(builder.build()).awaitResponse().use { resp ->
          val latency = System.currentTimeMillis() - start
          val bodyText = resp.body?.string().orEmpty()
          if (resp.isSuccessful) {
            EkamResult.Success(
              EkamHttpResponse(
                statusCode = resp.code,
                body = bodyText,
                headers = resp.headers.toMap(),
                latencyMs = latency,
              ),
            )
          } else {
            EkamResult.Failure(
              EkamError(
                code = "HTTP_${resp.code}",
                message = "HTTP ${resp.code}: ${resp.message}",
                recoverable = resp.code >= 500 || resp.code == 429,
              ),
            )
          }
        }
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        EkamResult.Failure(
          EkamError(
            code = "NETWORK_ERROR",
            message = failure.message ?: "Network call failed",
            recoverable = true,
            cause = failure,
          ),
        )
      } finally {
        trace?.stop()
      }
    }
}

/** Fault-injection profiles supported by [LocalDemoEkamHttpClient] for QA and Lab benches. */
enum class NetworkSimulationMode {
  /** Fast 200 OK response (~140ms). */
  Healthy,

  /** Slow 200 OK response (~900ms) for testing spinners and `Latest` cancellation. */
  HighLatency,

  /** Recoverable `HTTP_500` failure for testing `RetryPolicy` and error UI. */
  ServerError500,
}

/**
 * Deterministic local/fault-injecting [EkamHttpClient] delegating real URLs to [OkHttpEkamClient]
 * while handling local `ekam://` demo endpoints for RoastOps and the Lab.
 */
class LocalDemoEkamHttpClient(
  private val realClient: EkamHttpClient,
  private val interceptors: List<EkamNetworkInterceptor> = emptyList(),
  private val connectivity: EkamConnectivity? = null,
  private val performanceTracer: EkamPerformanceTracer? = null,
) : EkamHttpClient {

  private val _mode = MutableStateFlow(NetworkSimulationMode.Healthy)
  val mode: StateFlow<NetworkSimulationMode> = _mode.asStateFlow()

  private val _lastCapturedHeaders = MutableStateFlow<Map<String, String>>(emptyMap())
  val lastCapturedHeaders: StateFlow<Map<String, String>> = _lastCapturedHeaders.asStateFlow()

  fun setSimulationMode(mode: NetworkSimulationMode) {
    _mode.value = mode
  }

  override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
    return runChain(0, request)
  }

  private suspend fun runChain(index: Int, request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
    if (index < interceptors.size) {
      return interceptors[index].intercept(request) { next -> runChain(index + 1, next) }
    }
    _lastCapturedHeaders.value = request.headers
    if (!request.url.startsWith("ekam://")) {
      return realClient.execute(request)
    }

    val trace = performanceTracer?.startTrace("http:${request.method.name}", mapOf("endpoint" to request.url))
    val start = System.currentTimeMillis()
    try {
      if (connectivity?.status?.value is ConnectivityStatus.Offline) {
        return EkamResult.Failure(
          EkamError(
            code = "OFFLINE",
            message = "Device is offline. Queued or ready to retry on reconnect.",
            recoverable = true,
          ),
        )
      }

      when (_mode.value) {
        NetworkSimulationMode.Healthy -> delay(140L)
        NetworkSimulationMode.HighLatency -> delay(900L)
        NetworkSimulationMode.ServerError500 -> {
          delay(180L)
          return EkamResult.Failure(
            EkamError(
              code = "HTTP_500",
              message = "Simulated HTTP 500 Internal Server Error from ${_mode.value.name} mode",
              recoverable = true,
            ),
          )
        }
      }

      val latency = System.currentTimeMillis() - start
      return EkamResult.Success(
        EkamHttpResponse(
          statusCode = 200,
          body = """{"status":"ok","endpoint":"${request.url}","auth":${request.headers.containsKey("Authorization")}}""",
          headers = mapOf("X-Ekam-Adapter" to "LocalDemoEkamHttpClient"),
          latencyMs = latency,
        ),
      )
    } finally {
      trace?.stop()
    }
  }
}
