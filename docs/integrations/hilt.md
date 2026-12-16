# Hilt integration

The optional `:ekam-hilt` Android library adapts Ekam's existing platform builder to Hilt. Hilt is confined to this optional artifact; it is not added to `:ekam-core` or `:ekam-platform`.

## Add the dependency

Use the same version as your other Ekam artifacts:

```kotlin
dependencies {
  implementation("com.ekam.mvi:ekam-hilt:<ekam-version>")
}
```

The artifact uses Hilt's `SingletonComponent` and KAPT for Hilt code generation.

## Inject the platform or an individual port

Ekam provides one application-scoped `EkamPlatform`. Every resolved platform port is also exposed as a singleton binding, so a class can depend on the narrow interface it needs instead of the full platform registry.

```kotlin
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
  @Inject lateinit var platform: EkamPlatform
  @Inject lateinit var analytics: EkamAnalytics
  @Inject lateinit var connectivity: EkamConnectivity
}
```

Individual bindings include `EkamClock`, `EkamDispatchers`, `EkamAnalytics`, `EkamCrashReporter`, `EkamLogger`, `EkamPerformanceTracer`, `EkamKeyValueStore`, `EkamFeatureFlags`, `EkamSessionProvider`, `EkamExperiments`, `EkamConnectivity`, `EkamHttpClient`, `EkamAppUpdater`, `EkamAppReviewer`, `EkamWorkScheduler`, `EkamOnDeviceAi`, and `EkamNavigator`.

These bindings delegate to the same `EkamPlatform` instance; they do not create parallel port instances. The nullable demo-only `demoHttpClient` helper is not a separately injectable port.

## Override platform ports through a configurer

Contribute an `EkamPlatformConfigurer` into Hilt's set. Each configurer receives the existing builder; any port you leave untouched keeps its Ekam default.

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppEkamBindings {
  @Provides
  @IntoSet
  fun analyticsConfigurer(analytics: EkamAnalytics): EkamPlatformConfigurer =
    EkamPlatformConfigurer { builder ->
      builder.analytics = analytics
    }
}
```

Keep configurers synchronous and limited to assigning port implementations. Do not perform network or disk IO while the singleton platform is being assembled.

## Contribute StoreObservers

Ekam contributes its three standard observers (analytics, crash breadcrumbs, and performance) to the `Set<StoreObserver>` binding. Applications can add their own observers with `@IntoSet`:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
abstract class AppEkamObserverModule {
  @Binds
  @IntoSet
  abstract fun bindStoreObserver(observer: AppStoreObserver): StoreObserver
}
```

Inject the set when constructing a store and pass it to the store's observer configuration. The Hilt adapter contributes the standard observers; it does not silently configure every store instance.

## Contribute network interceptors

The adapter declares an empty-capable `Set<EkamNetworkInterceptor>` multibinding. Add app interceptors using `@IntoSet`:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
abstract class AppNetworkModule {
  @Binds
  @IntoSet
  abstract fun bindNetworkInterceptor(
    interceptor: AppNetworkInterceptor,
  ): EkamNetworkInterceptor
}
```

Inject the set and compose it into the HTTP client implementation your application chooses. The Hilt adapter intentionally does not replace Ekam's default demo-routing HTTP client automatically; changing that routing behavior implicitly would be surprising for existing applications.

## Verify the integration

The `:ekam-hilt` module includes a Robolectric/Hilt component test that checks singleton identity between the platform and every injected port, and verifies the observer and interceptor set contributions.

Run it from the repository root:

```bash
./gradlew :ekam-hilt:testDebugUnitTest
```

For complete examples comparing Hilt, Koin, and manual dependency injection, see [Tutorial 7: Dependency Injection](../tutorials/07-dependency-injection.md).
