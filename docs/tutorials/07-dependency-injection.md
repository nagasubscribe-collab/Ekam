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

## Option 1: Hilt Integration

### Step 1: Provide `EkamPlatform` (and Optional Individual Ports)

Create a single Hilt `@Module` in your `:app` module. Swap vendor adapters right inside `EkamPlatform.build(context) { ... }`:

```kotlin
package com.myapp.di

import android.content.Context
import com.ekam.mvi.platform.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object EkamHiltModule {

  @Provides
  @Singleton
  fun provideEkamPlatform(
    @ApplicationContext context: Context,
  ): EkamPlatform = EkamPlatform.build(context) {
    // Swap any vendor port here once for the entire app:
    // analytics = FirebaseAnalyticsAdapter(Firebase.analytics)
    // featureFlags = LaunchDarklyFeatureFlagsAdapter(ldClient)
    // experiments = StatsigExperimentsAdapter(...)
    // crashReporter = CrashlyticsAdapter(Firebase.crashlytics)
  }

  // Optional: expose individual ports so repositories/handlers can inject only what they need
  @Provides fun provideAnalytics(platform: EkamPlatform): EkamAnalytics = platform.analytics
  @Provides fun provideFeatureFlags(platform: EkamPlatform): EkamFeatureFlags = platform.featureFlags
  @Provides fun provideExperiments(platform: EkamPlatform): EkamExperiments = platform.experiments
  @Provides fun provideHttpClient(platform: EkamPlatform): EkamHttpClient = platform.httpClient
  @Provides fun provideKeyValueStore(platform: EkamPlatform): EkamKeyValueStore = platform.keyValueStore
  @Provides fun provideOnDeviceAi(platform: EkamPlatform): EkamOnDeviceAi = platform.onDeviceAi
  @Provides fun provideSessionProvider(platform: EkamPlatform): EkamSessionProvider = platform.sessionProvider
  @Provides fun provideWorkScheduler(platform: EkamPlatform): EkamWorkScheduler = platform.workScheduler
}
```

### Step 2: Annotate Your Feature `EkamViewModel` with `@HiltViewModel`

Hilt injects `SavedStateHandle` automatically alongside `EkamPlatform` (or any individual port):

```kotlin
package com.myapp.feature.tasks

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.EkamViewModel
import com.ekam.mvi.platform.EkamPlatform
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class TasksViewModel @Inject constructor(
  platform: EkamPlatform,
  savedStateHandle: SavedStateHandle,
) : EkamViewModel<TasksContract.State, TasksContract.Intent, TasksContract.Command, TasksContract.Effect>(
  storeName = "TasksStore",
  defaultInitialState = TasksContract.State(),
  reducer = TasksReducer(),
  effectHandler = TasksEffectHandler(platform),
  savedStateHandle = savedStateHandle,
  stateSaver = TasksContract.Saver,
  dispatchers = platform.dispatchers,
  clock = platform.clock,
  bootstrapCommands = listOf(TasksContract.Command.SearchTasks("")),
  observers = platform.defaultObservers(),
)
```

### Step 3: Collect in Compose with `hiltViewModel()`

```kotlin
@Composable
fun TasksRoute(
  viewModel: TasksViewModel = hiltViewModel(),
) {
  TasksScreen(store = viewModel.store)
}
```

> **Tip (Hilt UI Tests):** Need fake ports in a Hilt test? Use `@TestInstallIn(components = [SingletonComponent::class], replaces = [EkamHiltModule::class])` and provide an `EkamPlatform.build(context)` backed by `InMemoryKeyValueStore()`, `TestClock()`, and fake adapters.

---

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
