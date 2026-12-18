# Tutorial 7: Dependency Injection in Ekam 1.0

Ekam core does not require a dependency-injection framework. Construct the runtime explicitly or provide it through Hilt, Koin, or your application's composition root.

## 1. What should be injected?

The main shared runtime is `EkamRuntime`. It captures an immutable snapshot of:

- `EkamDispatchers` for execution.
- `EkamClock` for deterministic timestamps.
- A list of `StoreObserver` implementations for analytics, diagnostics, and tracing.

Each store can additionally receive an immutable `EkamStoreConfig`.

## 2. Hilt integration

The `:ekam-hilt` module provides platform ports and assembles the canonical runtime from the resolved platform dispatchers, clock, and observer multibindings.

Inject the runtime into a ViewModel or feature factory:

```kotlin
@HiltViewModel
class TasksViewModel @Inject constructor(
  runtime: EkamRuntime,
  repository: TaskRepository,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  val store = ekamStore<TasksState, TasksIntent, TasksEffect>(
    name = "TasksStore",
    initialState = TasksState(),
    scope = viewModelScope,
    runtime = runtime,
  ) {
    on<TasksIntent.Load> {
      runAsync(key = "load-tasks", policy = ConcurrencyPolicy.Latest) {
        send(TasksIntent.Loaded(repository.load()))
      }
    }
    on<TasksIntent.Loaded> { result ->
      reduce { copy(tasks = result.tasks, isLoading = false) }
    }
  }
}
```

The example illustrates runtime injection and the 1.0 DSL; wire persistence through the platform-neutral persistence contract and the Android SavedState adapter when the feature needs process-death restoration.

## 3. Add application observers

Contribute observers with Hilt multibindings:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppStoreObservers {
  @Provides
  @IntoSet
  fun analyticsObserver(analytics: EkamAnalytics): StoreObserver =
    AnalyticsStoreObserver(analytics)
}
```

Ekam's default observers and application-provided observers are combined into the injected `EkamRuntime`. Observer callbacks are diagnostic hooks; failures must not change reducer/task execution.

## 4. Add network interceptors

The Hilt module also exposes an `EkamNetworkInterceptor` set. Contributions are passed into the default platform HTTP client after the built-in session authorization interceptor:

```kotlin
@Module
@InstallIn(SingletonComponent::class)
object AppNetworkInterceptors {
  @Provides
  @IntoSet
  fun clientHeaderInterceptor(): EkamNetworkInterceptor =
    EkamNetworkInterceptor { request, proceed ->
      proceed(request.copy(headers = request.headers + ("X-Client" to "android")))
    }
}
```

The Hilt set is unordered; do not rely on relative ordering between application contributions. If an interceptor requires a custom chain or transport, provide a complete `EkamHttpClient` through an `EkamPlatformConfigurer`.

## 5. Manual DI

For applications without Hilt, create the runtime once in the composition root:

```kotlin
val runtime = EkamRuntime(
  dispatchers = appDispatchers,
  clock = appClock,
  observers = listOf(analyticsObserver, crashObserver),
)
```

Pass the same runtime to stores that should share those resources and observers. Construct a separate runtime when a subsystem needs isolated dispatchers, clock, or diagnostics.

## 6. Koin and other containers

Bind `EkamRuntime` as an application-scoped singleton using the same constructor arguments. The core runtime has no Koin or Hilt dependency. Keep platform-specific objects in platform/Android modules rather than adding them to core.

## 7. Verify your DI graph

The Hilt integration test verifies singleton port bindings, runtime clock/dispatcher/observer assembly, and that an application-contributed network interceptor reaches the default local HTTP client. Add a component-level test for any application-specific multibindings or runtime overrides.

See [Ekam 1.0 Getting Started](../ekam-1.0.md) for the store API and the [acceptance matrix](../architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md) for release status.
