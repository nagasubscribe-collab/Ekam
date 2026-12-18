# Tutorial 5: Customizing & Swapping All 15 Platform Ports

One of Ekam MVI's biggest superpowers is **Hexagonal Platform Independence** ([ADR-007](../adr/ADR-007.md)). Every feature module depends **only** on thin interfaces in `:ekam-platform` — never directly on Firebase, LaunchDarkly, Statsig, Sentry, Retrofit, or Play Core.

To swap a vendor implementation across your app, implement the relevant Ekam port interface in the host application and provide that adapter through `EkamPlatform.build(context) { ... }`.

> **Important — adapter ownership:** Ekam ships the port interfaces and the documented local/Android defaults. It does **not** currently ship Firebase, LaunchDarkly, Statsig, Sentry, Ktor, Play Core, or Firebase Auth adapter modules. The adapter class names in this tutorial are illustrative host-application types, not classes exported by Ekam. Add the vendor SDK, implement the corresponding interface, and test that adapter in your application before using it.

The following is an integration sketch, not a copy-paste-compilable sample until the named host adapters have been implemented:

```kotlin
val platform = EkamPlatform.build(applicationContext) {
  analytics = FirebaseAnalyticsAdapter(Firebase.analytics) // host implementation of EkamAnalytics
  featureFlags = LaunchDarklyFeatureFlagsAdapter(ldClient) // host implementation of EkamFeatureFlags
  experiments = StatsigExperimentsAdapter(sessionProvider = sessionProvider!!, analytics = analytics!!)
  crashReporter = CrashlyticsAdapter(Firebase.crashlytics) // host implementation of EkamCrashReporter
  httpClient = KtorEkamHttpClient(ktorHttpClient) // host implementation of EkamHttpClient
  sessionProvider = FirebaseAuthSessionProvider(Firebase.auth) // host implementation of EkamSessionProvider
  appUpdater = PlayCoreAppUpdater(AppUpdateManagerFactory.create(applicationContext)) // host implementation of EkamAppUpdater
}
```

Below are the built-in defaults and setup prerequisites, followed by adapter-design recipes for customizing each category of platform port, plus custom `StoreObserver`s and `EkamNetworkInterceptor`s. These recipes describe integration patterns; they are not evidence that vendor-specific Ekam artifacts are published.

---

## Built-In Defaults & Setup Requirements

> **Zero Config Out of the Box:** Calling `EkamPlatform.default(applicationContext)` requires **no `google-services.json`, no API keys, and no cloud accounts**. Every port ships with a working default so you can build, run the showcase/Inspector, and execute tests immediately. *(If your app applies the optional `google-services` Gradle plugin with `MissingGoogleServicesStrategy.WARN`, the missing-file warning is harmless unless you choose Firebase adapters.)*

### Real Production Android & On-Device Defaults (7 Ports)

These defaults already use real Android, Jetpack, OkHttp, or ML Kit APIs with no external credentials required:

| Port | Default Implementation | Backing Technology | Required App Setup |
| :--- | :--- | :--- | :--- |
| **Networking** (`EkamHttpClient`) | `LocalDemoEkamHttpClient` → `OkHttpEkamClient` | Real **OkHttp** for all `http(s)://` URLs (only `ekam://` demo URLs are simulated) | `INTERNET` permission in `AndroidManifest.xml`; pass `OkHttpEkamClient` directly in production to disable `ekam://` routes |
| **Key-Value Store** (`EkamKeyValueStore`) | `DataStoreKeyValueStore` | Real **Jetpack Preferences DataStore** | None (uses `applicationContext`) |
| **Connectivity** (`EkamConnectivity`) | `AndroidConnectivityMonitor` | Real **`ConnectivityManager.NetworkCallback`** + QA offline toggle | `ACCESS_NETWORK_STATE` permission in `AndroidManifest.xml` |
| **Background Sync** (`EkamWorkScheduler`) | `WorkManagerEkamScheduler` | Real **Jetpack WorkManager** (`EkamSyncWorker`) | Replace `EkamSyncWorker.doWork()` (or swap adapter) with your real sync work |
| **Performance** (`EkamPerformanceTracer`) | `AndroidPerfettoTracer` | Real Android **`Trace` (Perfetto)** sections + Inspector buffer | None |
| **On-Device AI** (`EkamOnDeviceAi`) | `HybridOnDeviceAi` | Real **ML Kit GenAI / Gemini Nano** via Android AICore (API 26+) with automatic fallback to `LocalOnDeviceNlpAi` | Zero API keys or `google-services.json`; if `minSdk < 26`, include `<uses-sdk tools:overrideLibrary="com.google.mlkit.genai.prompt, com.google.mlkit.genai.common" />` in `AndroidManifest.xml` |
| **Navigation** (`EkamNavigator`) | `NoOpEkamNavigator` (`:ekam-platform`) + **`ComposeEkamNavigator`** (`:ekam-android`) | Real Jetpack Navigation Compose bridge in `:ekam-android` | Pass `ComposeEkamNavigator(navController)` into `EkamPlatform.build` |

### Local, In-Memory & Simulated Defaults (8 Ports)

These defaults work immediately for local development, Ekam Inspector, and JVM tests — swap them in `EkamPlatform.build(context) { ... }` before shipping to production:

| Port | Default Implementation | Default Behavior | What to Provide When Swapping for Production |
| :--- | :--- | :--- | :--- |
| **Analytics** (`EkamAnalytics`) | `DefaultEkamAnalytics` | In-memory Inspector buffer + Logcat | Firebase Analytics (`google-services.json`), Amplitude, Mixpanel, or PostHog SDK + API key |
| **Crash Reporting** (`EkamCrashReporter`) | `DefaultCrashReporter` | In-memory breadcrumbs/crashes + Logcat | Firebase Crashlytics (`google-services.json`), Sentry (DSN), or Bugsnag (API key) |
| **Logging** (`EkamLogger`) | `DefaultEkamLogger` | Android Logcat + Inspector buffer + crash breadcrumbs | Production-ready for Logcat; attach a custom `LogSink` or swap for Timber / Datadog Logs |
| **Auth / Session** (`EkamSessionProvider`) | `DefaultSessionProvider` | In-memory Guest / demo JWT | Firebase Auth (`google-services.json`), Jetpack Credential Manager, or OAuth2/AppAuth credentials |
| **Feature Flags** (`EkamFeatureFlags`) | `DefaultFeatureFlags` | In-memory defaults + live QA overrides | Firebase Remote Config (`google-services.json`), LaunchDarkly mobile key, or Statsig client key |
| **A/B Testing** (`EkamExperiments`) | `DefaultEkamExperiments` | Real deterministic **FNV-1a sticky bucketing** + deduplicated exposure tracking | Works standalone for local bucketing, or swap for Statsig, LaunchDarkly, Optimizely, or Firebase A/B |
| **In-App Updates** (`EkamAppUpdater`) | `DefaultSimulatedAppUpdater` | Simulated download progress for emulators/debug | Add `com.google.android.play:app-update-ktx` and wrap `AppUpdateManager` (no `google-services.json`; requires Play Store build to test live) |
| **In-App Review** (`EkamAppReviewer`) | `DefaultThrottledAppReviewer` | Real DataStore-persisted min-action & 7-day cooldown throttling (no native Play dialog) | Add `com.google.android.play:review-ktx` and launch `ReviewManager` when `ReviewPromptResult.Triggered` is returned |

### When Do You Need `google-services.json` or Secrets?

- **Firebase adapters** (Analytics, Crashlytics, Remote Config, Auth, Performance) → Add Firebase SDKs and place `google-services.json` in `app/`.
- **Third-party SaaS adapters** (Sentry, LaunchDarkly, Statsig, Amplitude, Mixpanel, Datadog) → Add the vendor SDK and inject keys via `BuildConfig` / environment secrets (never hardcode keys in source).
- **Google Play Core** (In-App Updates & Review) → Add the Play Core `-ktx` artifacts only (no `google-services.json` required).

---

## 1. Custom Feature Flags (`EkamFeatureFlags`)

### Recipe A: LaunchDarkly Adapter (with Local QA Override Support)

```kotlin
class LaunchDarklyFeatureFlagsAdapter(
  private val ldClient: LDClient,
) : EkamFeatureFlags {

  private val _overrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
  override val overrides: StateFlow<Map<String, Boolean>> = _overrides.asStateFlow()

  override fun isEnabled(flag: BooleanFlag): Boolean {
    // 1. Respect local QA override first (great for Ekam Lab / Inspector!)
    _overrides.value[flag.key]?.let { return it }
    // 2. Fall back to LaunchDarkly evaluation
    return ldClient.boolVariation(flag.key, flag.defaultValue)
  }

  override fun observeFlag(flag: BooleanFlag): Flow<Boolean> = callbackFlow {
    trySend(isEnabled(flag))
    val listener = FeatureFlagChangeListener { trySend(isEnabled(flag)) }
    ldClient.registerFeatureFlagListener(flag.key, listener)
    val overrideJob = launch {
      _overrides.collect { trySend(isEnabled(flag)) }
    }
    awaitClose {
      ldClient.unregisterFeatureFlagListener(flag.key, listener)
      overrideJob.cancel()
    }
  }.distinctUntilChanged()

  override fun setOverride(key: String, value: Boolean) {
    _overrides.update { it + (key to value) }
  }

  override fun clearOverride(key: String) {
    _overrides.update { it - key }
  }
}
```

### Recipe B: Firebase Remote Config Adapter

```kotlin
class FirebaseRemoteConfigFlagsAdapter(
  private val remoteConfig: FirebaseRemoteConfig,
) : EkamFeatureFlags {

  private val _overrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
  override val overrides: StateFlow<Map<String, Boolean>> = _overrides.asStateFlow()

  override fun isEnabled(flag: BooleanFlag): Boolean =
    _overrides.value[flag.key] ?: runCatching {
      val value = remoteConfig.getValue(flag.key)
      if (value.source == FirebaseRemoteConfig.VALUE_SOURCE_STATIC) flag.defaultValue else value.asBoolean()
    }.getOrDefault(flag.defaultValue)

  override fun observeFlag(flag: BooleanFlag): Flow<Boolean> =
    _overrides.map { isEnabled(flag) }.distinctUntilChanged()

  override fun setOverride(key: String, value: Boolean) = _overrides.update { it + (key to value) }
  override fun clearOverride(key: String) = _overrides.update { it - key }
}
```

---

## 2. Custom A/B Testing (`EkamExperiments`)

Ekam's default `DefaultEkamExperiments` already gives you deterministic FNV-1a sticky bucketing, deduplicated `experiment_exposure` analytics, and live QA overrides. To back it with **Statsig**, **Optimizely**, **GrowthBook**, or **Firebase A/B Testing**:

```kotlin
class StatsigExperimentsAdapter(
  private val sessionProvider: EkamSessionProvider,
  private val analytics: EkamAnalytics,
) : EkamExperiments {

  private val _overrides = MutableStateFlow<Map<String, String>>(emptyMap())
  override val overrides: StateFlow<Map<String, String>> = _overrides.asStateFlow()

  override fun <V : Enum<V>> evaluate(
    experiment: EkamExperiment<V>,
    trackExposure: Boolean,
  ): ExperimentAssignment<V> {
    val bucketingId = sessionProvider.session.value.stableBucketingId
    val forcedName = _overrides.value[experiment.key]
    val forced = forcedName?.let { name -> experiment.variants.firstOrNull { it.name == name } }

    val chosen = forced ?: run {
      val config = if (trackExposure) {
        Statsig.getExperiment(experiment.key)
      } else {
        Statsig.getExperimentWithExposureLoggingDisabled(experiment.key)
      }
      val variantName = config.getString("variant", experiment.defaultVariant.name)
      experiment.variants.firstOrNull { it.name.equals(variantName, ignoreCase = true) }
        ?: experiment.defaultVariant
    }

    if (trackExposure && forced != null) {
      analytics.trackEvent(
        AnalyticsEvent(
          name = "experiment_exposure",
          params = mapOf("experiment_key" to experiment.key, "variant" to chosen.name, "overridden" to true),
        ),
      )
    }

    return ExperimentAssignment(
      experimentKey = experiment.key,
      variant = chosen,
      isOverridden = forced != null,
      bucketingId = bucketingId,
    )
  }

  override fun <V : Enum<V>> observe(
    experiment: EkamExperiment<V>,
    trackExposure: Boolean,
  ): Flow<ExperimentAssignment<V>> = combine(sessionProvider.session, _overrides) { _, _ ->
    evaluate(experiment, trackExposure = trackExposure)
  }

  override fun <V : Enum<V>> forceVariant(experiment: EkamExperiment<V>, variant: V) {
    _overrides.update { it + (experiment.key to variant.name) }
  }

  override fun clearOverride(experimentKey: String) {
    _overrides.update { it - experimentKey }
  }

  override fun resetExposureDeduplication() = Unit
}
```

---

## 3. Custom Analytics (`EkamAnalytics`) — Firebase / Amplitude / Composite Fan-Out

Notice how `DefaultEkamAnalytics` populates `recentEvents` so the in-app **Inspector** always displays live events. A great production pattern is a **Composite Adapter** that forwards to both Firebase Analytics and `DefaultEkamAnalytics` (in debug builds):

```kotlin
class FirebaseAnalyticsAdapter(
  private val firebaseAnalytics: FirebaseAnalytics,
  private val debugBuffer: DefaultEkamAnalytics = DefaultEkamAnalytics(),
) : EkamAnalytics {

  override val recentEvents: StateFlow<List<AnalyticsEvent>> = debugBuffer.recentEvents

  override fun trackEvent(event: AnalyticsEvent) {
    debugBuffer.trackEvent(event)
    val bundle = Bundle().apply {
      event.params.forEach { (k, v) ->
        when (v) {
          is Int -> putInt(k, v)
          is Long -> putLong(k, v)
          is Double -> putDouble(k, v)
          is Boolean -> putBoolean(k, v)
          else -> putString(k, v.toString())
        }
      }
    }
    firebaseAnalytics.logEvent(event.name, bundle)
  }

  override fun trackScreen(screenName: String, params: Map<String, Any>) {
    trackEvent(AnalyticsEvent(FirebaseAnalytics.Event.SCREEN_VIEW, params + (FirebaseAnalytics.Param.SCREEN_NAME to screenName)))
  }

  override fun setUserProperty(key: String, value: String?) {
    debugBuffer.setUserProperty(key, value)
    firebaseAnalytics.setUserProperty(key, value)
  }
}
```

> **Tip:** Any `EkamIntent` implementing `TrackableIntent` automatically fires through `AnalyticsStoreObserver` into your `FirebaseAnalyticsAdapter` — zero manual tracking calls in ViewModels or Compose!

---

## 4. Custom Networking (`EkamHttpClient` & `EkamNetworkInterceptor`)

### Option A: Add Custom Interceptors to the Built-In `OkHttpEkamClient`

You don't even need to replace `OkHttpEkamClient` just to add request signing, correlation IDs, or token refresh:

```kotlin
val correlationIdInterceptor = EkamNetworkInterceptor { request, proceed ->
  val enriched = request.copy(
    headers = request.headers + ("X-Correlation-Id" to UUID.randomUUID().toString()),
  )
  proceed(enriched)
}

val platform = EkamPlatform.build(context) {
  val session = DefaultSessionProvider()
  sessionProvider = session
  httpClient = OkHttpEkamClient(
    interceptors = listOf(
      AuthHeaderNetworkInterceptor(session),
      correlationIdInterceptor,
    ),
  )
}
```

### Option B: Swap `EkamHttpClient` for Ktor Client

```kotlin
class KtorEkamHttpClient(
  private val client: io.ktor.client.HttpClient,
) : EkamHttpClient {
  override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
    val start = System.currentTimeMillis()
    return runCatching {
      val response = client.request(request.url) {
        method = HttpMethod.parse(request.method.name)
        request.headers.forEach { (k, v) -> header(k, v) }
        request.body?.let { setBody(TextContent(it, ContentType.parse(request.contentType))) }
      }
      val text = response.bodyAsText()
      if (response.status.value in 200..299) {
        EkamResult.Success(
          EkamHttpResponse(
            statusCode = response.status.value,
            body = text,
            latencyMs = System.currentTimeMillis() - start,
          ),
        )
      } else {
        EkamResult.Failure(EkamError("HTTP_${response.status.value}", text, recoverable = response.status.value >= 500))
      }
    }.getOrElse { err ->
      EkamResult.Failure(EkamError("NETWORK_ERROR", err.message ?: "Ktor failure", recoverable = true, cause = err))
    }
  }
}
```

---

## 5. Custom Crash Reporter & Performance Tracer (`EkamCrashReporter`, `EkamPerformanceTracer`)

### Sentry / Crashlytics Adapter

```kotlin
class CrashlyticsAdapter(
  private val crashlytics: FirebaseCrashlytics,
  private val debugBuffer: DefaultCrashReporter = DefaultCrashReporter(),
) : EkamCrashReporter {

  override val recentBreadcrumbs: StateFlow<List<CrashBreadcrumb>> = debugBuffer.recentBreadcrumbs
  override val recentCrashes: StateFlow<List<CrashRecord>> = debugBuffer.recentCrashes

  override fun leaveBreadcrumb(message: String, category: String, data: Map<String, String>) {
    debugBuffer.leaveBreadcrumb(message, category, data)
    crashlytics.log("[$category] $message $data")
  }

  override fun recordException(throwable: Throwable, metadata: Map<String, String>) {
    debugBuffer.recordException(throwable, metadata)
    metadata.forEach { (k, v) -> crashlytics.setCustomKey(k, v) }
    crashlytics.recordException(throwable)
  }

  override fun setCustomKey(key: String, value: String) = crashlytics.setCustomKey(key, value)
  override fun setUserId(userId: String?) = crashlytics.setUserId(userId.orEmpty())
}
```

---

## 6. Custom On-Device AI (`EkamOnDeviceAi`)

Ekam's default `HybridOnDeviceAi` runs **Google ML Kit Gemini Nano (AICore API 26+)** when available and falls back seamlessly to `LocalOnDeviceNlpAi` on emulators or older devices.

You can swap either the `primary` or `fallback` engine (for example, MediaPipe LLM, LiteRT, ExecuTorch, or a cloud Gemini fallback):

```kotlin
class CustomMediaPipeAi(
  private val llmInference: LlmInference,
) : EkamOnDeviceAi {
  override val engineName: String = "MediaPipe Gemma 2B"

  override suspend fun checkAvailability() = OnDeviceAiStatus.Available(engineName)
  override fun downloadModel() = flowOf(ModelDownloadProgress.Completed)

  override suspend fun generateText(request: OnDevicePromptRequest): EkamResult<OnDevicePromptResponse> {
    val start = System.currentTimeMillis()
    return runCatching {
      val reply = llmInference.generateResponse(request.prompt)
      EkamResult.Success(OnDevicePromptResponse(reply, engineName, System.currentTimeMillis() - start))
    }.getOrElse { EkamResult.Failure(EkamError("MEDIAPIPE_ERROR", it.message ?: "Inference failed", cause = it)) }
  }

  override fun generateTextStream(request: OnDevicePromptRequest): Flow<OnDeviceStreamChunk> = callbackFlow {
    llmInference.generateResponseAsync(request.prompt) { partial, done ->
      trySend(OnDeviceStreamChunk(deltaText = partial, engineName = engineName, isFinal = done))
      if (done) close()
    }
    awaitClose {}
  }

  override suspend fun summarize(text: String, maxBullets: Int): EkamResult<List<String>> =
    generateText(OnDevicePromptRequest("Summarize in $maxBullets bullets:\n$text")).map { it.text.lines() }

  override suspend fun classify(text: String, labels: List<String>): EkamResult<OnDeviceClassification> =
    generateText(OnDevicePromptRequest("Pick one label from $labels for: $text")).map {
      val top = labels.firstOrNull { l -> it.text.contains(l, ignoreCase = true) } ?: labels.first()
      OnDeviceClassification(topLabel = top, scores = mapOf(top to 1.0f), engineName = engineName)
    }

  override fun close() = llmInference.close()
}

// Plug into EkamPlatform:
val platform = EkamPlatform.build(context) {
  onDeviceAi = HybridOnDeviceAi(
    primary = MlKitGeminiNanoOnDeviceAi(),
    fallback = CustomMediaPipeAi(llmInference),
  )
}
```

---

## 7. Custom Auth Session, Key-Value Store, Updates, Review & WorkManager

Every remaining port follows the exact same clean pattern:

| Port Interface | Common Production Replacement | Key Methods to Implement |
| :--- | :--- | :--- |
| `EkamSessionProvider` | Firebase Auth, Jetpack Credential Manager, AppAuth OAuth2 | `val session: StateFlow<EkamSession>`, `getAccessToken()`, `signOut()` |
| `EkamKeyValueStore` | EncryptedSharedPreferences, Tink + DataStore, MMKV | `observeString/Boolean/Int/Long`, `get*`, `put*`, `remove` |
| `EkamAppUpdater` | Google Play Core `AppUpdateManager` | `checkForUpdate()`, `startUpdateFlow(mode)`, `completeFlexibleUpdate()` |
| `EkamAppReviewer` | Google Play Core `ReviewManager` (wrap `DefaultThrottledAppReviewer` to keep cooldown caps!) | `recordQualifyingAction(trigger)` |
| `EkamWorkScheduler` | Custom `WorkManager` workers or Expedited Sync | `enqueueUnique(request)`, `observeJobState(uniqueName)`, `cancel(uniqueName)` |
| `EkamNavigator` | Navigation 3 or Circuit Navigator | `navigate(route, popUpToRoute, inclusive)`, `popBackStack()`, `openDeepLink(uri)` |
| `EkamLogger` | Timber (`Timber.Forest`) or Datadog Logs | Pass a `LogSink` to `DefaultEkamLogger(extraSinks = listOf(...))` or implement `EkamLogger` |

---

## 8. Writing Your Own Cross-Cutting `StoreObserver`

Want to add custom telemetry (e.g., slow-transition alerts to Slack/Datadog or audit trails) across **every** store in your app without touching reducers? Implement `StoreObserver`:

```kotlin
class SlowTransitionAlertObserver(
  private val logger: EkamLogger,
  private val thresholdMicros: Long = 8_000L, // 8ms (half a 60fps frame)
) : StoreObserver {
  override val requiresTransitionTrace: Boolean = true

  override fun onTransition(entry: TraceEntry) {
    if (entry.reducerDurationMicros > thresholdMicros) {
      logger.w(
        tag = "SlowTransition",
        message = "Transition in ${entry.storeName} took ${entry.reducerDurationMicros}µs on ${entry.intentSummary}",
      )
    }
  }
}
```

Attach it globally in your ViewModel factory alongside `platform.defaultObservers()`:

```kotlin
val runtime = Ekam.configure {
  dispatchers = platform.dispatchers
  clock = platform.clock
  addObservers(platform.defaultObservers() + SlowTransitionAlertObserver(platform.logger))
}

val store = ekamStore<ScreenState, ScreenIntent, ScreenEffect>(
  name = "screen",
  initialState = ScreenState(),
  scope = viewModelScope,
  runtime = runtime,
) {
  // Register the screen's typed on<Intent> handlers here.
}
```

Next up: **[Tutorial 6: Gradle Convention Plugins, BOM & Version Catalog](06-gradle-bom-and-publishing.md)**.
