# Hilt integration

The optional `:ekam-hilt` artifact keeps Hilt out of `:ekam-core`, `:ekam-platform`, and the normal Android runtime graph. Add it only in an app that already uses Hilt.

```kotlin
dependencies {
  implementation("com.ekam.mvi:ekam-hilt:<ekam-version>")
}
```

## Inject the platform or an individual port

The library provides one application-scoped `EkamPlatform` and singleton bindings for every resolved platform port (clock, dispatchers, analytics, crash reporting, logging, performance tracing, key-value storage, flags, sessions, experiments, connectivity, HTTP, updates, reviews, work scheduling, on-device AI, and navigation).

```kotlin
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
  @Inject lateinit var platform: EkamPlatform
  @Inject lateinit var analytics: EkamAnalytics
}
```

## Override ports

Contribute a configurer into Hilt's set. Unspecified ports keep their existing Ekam defaults.

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppEkamBindings {
  @Provides
  @IntoSet
  fun analyticsConfigurer(analytics: AppAnalytics): EkamPlatformConfigurer =
    EkamPlatformConfigurer { builder -> builder.analytics = analytics }
}
```

Configurers run synchronously while the singleton platform is created. Do not perform IO or retain an Activity context in them.

## Store observers and network interceptors

Applications can add any number of observers and interceptors with `@IntoSet`:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
abstract class AppEkamContributions {
  @Binds @IntoSet
  abstract fun observer(observer: AppStoreObserver): StoreObserver

  @Binds @IntoSet
  abstract fun interceptor(interceptor: AppNetworkInterceptor): EkamNetworkInterceptor
}
```

Inject `Set<StoreObserver>` when creating a store. The set includes Ekam's three standard observers plus application contributions. Inject `Set<EkamNetworkInterceptor>` to compose the app's middleware chain into its chosen HTTP client. The Hilt adapter exposes this extension point without silently replacing Ekam's default demo-routing HTTP client.

See the [platform ports guide](../tutorials/05-customizing-platform-ports.md) for port contracts and implementation guidance.
