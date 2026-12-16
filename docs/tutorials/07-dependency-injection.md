# Tutorial 7: Dependency Injection (Hilt, Koin & Manual DI)

Ekam MVI 1.0 is intentionally **100% DI-agnostic**. Every core class (`EkamStore`, `EkamViewModel`, `Reducer`, `EffectHandler`, and `EkamPlatform`) uses plain **constructor injection** with zero KSP or reflection lock-in.

That means you can plug Ekam cleanly into **Hilt**, **Koin**, **Metro / kotlin-inject**, or **Manual DI** in ~15 lines of glue code.

---

## Which DI Pattern Should You Choose?

| Approach | Best For | Key Advantage with Ekam |
| :--- | :--- | :--- |
| **Hilt** | Medium-to-large Android apps already standardized on Dagger/Hilt | `@HiltViewModel` automatically injects `EkamPlatform` + `SavedStateHandle` into `EkamViewModel` |
| **Koin** | Fast Kotlin-first builds, KMP-oriented teams, zero annotation processing | Pure Kotlin DSL matching `EkamPlatform.build { }` with instant `koinViewModel()` |
| **Manual DI (`AppContainer`)** | Small-to-medium apps, library samples, zero extra dependencies | Zero magic, fastest possible Gradle builds (used by Ekam's own `:app` showcase) |

---

## Option 1: Hilt Integration (Optional Ekam Artifact)

For applications already using Hilt, add the optional `:ekam-hilt` artifact. It provides the singleton platform, all resolved port bindings, and set multibindings for observers and network interceptors. Hilt remains completely absent from the core and platform runtime artifacts.

```kotlin
dependencies {
  implementation("com.ekam.mvi:ekam-hilt:<ekam-version>")
}
```

Inject the platform or an individual port:

```kotlin
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
  @Inject lateinit var platform: EkamPlatform
  @Inject lateinit var analytics: EkamAnalytics
}
```

### Override a platform port

Contribute an `EkamPlatformConfigurer` with `@IntoSet`. Unspecified ports retain their normal Ekam defaults.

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

### Contribute store observers and network interceptors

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

Inject `Set<StoreObserver>` when constructing stores; it contains Ekam's standard observers and your app contributions. Inject `Set<EkamNetworkInterceptor>` and compose it into your chosen HTTP client. The Hilt module deliberately does not replace the default demo-routing HTTP client automatically.

The library also exposes all platform ports as singleton bindings, so repositories and handlers can inject only what they use. See [the dedicated Hilt integration guide](../integrations/hilt.md) for the complete binding list and test setup.

## Option 2: Koin Integration

### Step 1: Declare Your `ekamModule`

```kotlin
package com.myapp.di

import com.ekam.mvi.platform.EkamPlatform
import com.myapp.feature.tasks.TasksViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val ekamModule = module {
  single<EkamPlatform> {
    EkamPlatform.build(androidContext()) {
      // Swap vendor ports here
    }
  }

  // Optional individual port bindings
  single { get<EkamPlatform>().analytics }
  single { get<EkamPlatform>().featureFlags }
  single { get<EkamPlatform>().experiments }
  single { get<EkamPlatform>().httpClient }
  single { get<EkamPlatform>().onDeviceAi }

  // SavedStateHandle is automatically injected by Koin via get()
  viewModel { TasksViewModel(platform = get(), savedStateHandle = get()) }
}
```

### Step 2: Start Koin in Your `Application`

```kotlin
class MyApp : Application() {
  override fun onCreate() {
    super.onCreate()
    startKoin {
      androidContext(this@MyApp)
      modules(ekamModule)
    }
  }
}
```

### Step 3: Collect in Compose with `koinViewModel()`

```kotlin
@Composable
fun TasksRoute(
  viewModel: TasksViewModel = koinViewModel(),
) {
  TasksScreen(store = viewModel.store)
}
```

---

## Option 3: Manual DI (`AppContainer` — Zero Extra Dependencies)

If you prefer zero DI libraries (the exact approach used in Ekam's own `:app` showcase), hold one `EkamPlatform` in an `AppContainer` and create ViewModels with `viewModelFactory` + `createSavedStateHandle()`:

```kotlin
package com.myapp.di

import android.content.Context
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ekam.mvi.platform.EkamPlatform
import com.myapp.feature.tasks.TasksViewModel

class AppContainer(context: Context) {
  val platform: EkamPlatform = EkamPlatform.build(context.applicationContext) {
    // Swap any vendor port here
  }

  val tasksViewModelFactory: ViewModelProvider.Factory = viewModelFactory {
    initializer {
      TasksViewModel(
        platform = platform,
        savedStateHandle = createSavedStateHandle(),
      )
    }
  }
}
```

Use it directly in Compose with standard Jetpack `viewModel(factory = ...)`:

```kotlin
@Composable
fun TasksRoute(container: AppContainer) {
  val vm: TasksViewModel = viewModel(factory = container.tasksViewModelFactory)
  TasksScreen(store = vm.store)
}
```

---

## Testing Advantage: Zero DI Container Required in Layer 1

No matter whether your app uses Hilt, Koin, or Manual DI, **Layer 1 unit tests (`StoreTestHarness`) never need a DI container**. Instantiate `EkamStore` directly in pure JVM tests with `TestClock`, `TestEkamDispatchers`, and plain fakes:

```kotlin
val store = EkamStore(
  name = "TasksTestStore",
  initialState = TasksContract.State(),
  reducer = TasksReducer(),
  effectHandler = FakeTasksEffectHandler(),
  parentScope = this,
  dispatchers = TestEkamDispatchers(dispatcher),
  clock = TestClock(),
  enableInspector = false,
)
```

Next up: **[AI Coding Tools Guide — Claude Code, Antigravity, OpenCode, VS Code & Cursor](../ai-tools/AI_CODING_TOOLS_GUIDE.md)**.
