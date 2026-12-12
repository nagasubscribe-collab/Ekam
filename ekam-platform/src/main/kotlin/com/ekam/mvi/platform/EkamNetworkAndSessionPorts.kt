package com.ekam.mvi.platform

import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

// ---------------------------------------------------------------------------
// Port 5: Auth / Session Provider (Swappable for Credential Manager, OAuth2, Firebase Auth)
// ---------------------------------------------------------------------------

sealed interface EkamSession {
  val stableBucketingId: String

  data class Guest(
    val anonymousId: String = "anon-ekam-device",
  ) : EkamSession {
    override val stableBucketingId: String = anonymousId
  }

  data class Authenticated(
    val userId: String,
    val displayName: String,
    val email: String,
    val accessToken: String,
  ) : EkamSession {
    override val stableBucketingId: String = userId
  }
}

interface EkamSessionProvider {
  val session: StateFlow<EkamSession>
  suspend fun getAccessToken(): String?
  suspend fun signInDemoUser(displayName: String = "Aarav Rao", email: String = "aarav@roastops.dev")
  suspend fun signOut()
}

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

enum class EkamHttpMethod { GET, POST, PUT, PATCH, DELETE }

data class EkamHttpRequest(
  val url: String,
  val method: EkamHttpMethod = EkamHttpMethod.GET,
  val headers: Map<String, String> = emptyMap(),
  val body: String? = null,
  val contentType: String = "application/json",
)

data class EkamHttpResponse(
  val statusCode: Int,
  val body: String,
  val headers: Map<String, String> = emptyMap(),
  val latencyMs: Long = 0L,
) {
  val isSuccessful: Boolean
    get() = statusCode in 200..299
}

fun interface EkamNetworkInterceptor {
  suspend fun intercept(
    request: EkamHttpRequest,
    proceed: suspend (EkamHttpRequest) -> EkamResult<EkamHttpResponse>,
  ): EkamResult<EkamHttpResponse>
}

class AuthHeaderNetworkInterceptor(
  private val sessionProvider: EkamSessionProvider,
) : EkamNetworkInterceptor {
  override suspend fun intercept(
    request: EkamHttpRequest,
    proceed: suspend (EkamHttpRequest) -> EkamResult<EkamHttpResponse>,
  ): EkamResult<EkamHttpResponse> {
    val token = sessionProvider.getAccessToken()
    val enriched = if (!token.isNullOrBlank()) {
      request.copy(headers = request.headers + ("Authorization" to "Bearer $token"))
    } else {
      request
    }
    return proceed(enriched)
  }
}

interface EkamHttpClient {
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
        okHttpClient.newCall(builder.build()).execute().use { resp ->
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
      } catch (t: Throwable) {
        EkamResult.Failure(
          EkamError(
            code = "NETWORK_ERROR",
            message = t.message ?: "Network call failed",
            recoverable = true,
            cause = t,
          ),
        )
      } finally {
        trace?.stop()
      }
    }
}

enum class NetworkSimulationMode {
  Healthy,
  HighLatency,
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
