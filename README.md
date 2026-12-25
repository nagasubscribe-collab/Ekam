<div align="center">
  <img src="docs/assets/ekam-logo.svg" alt="Ekam MVI Logo" width="120" height="120" />
  <h1>Ekam MVI 1.0</h1>
  <p><strong>One State. One Truth. Six Verbs.</strong></p>
  <p>An Android-focused Kotlin MVI runtime built for a 10-minute developer onboarding curve and zero-assumption LLM code generation.</p>
  <p>
    <a href="https://nagasubscribe-collab.github.io/Ekam/#/"><img src="https://img.shields.io/badge/Docs-GitHub%20Pages-4F46E5?style=for-the-badge&logo=githubpages&logoColor=white" alt="Documentation" /></a>
    <a href="https://github.com/nagasubscribe-collab/Ekam/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/nagasubscribe-collab/Ekam/ci.yml?branch=main&style=for-the-badge&label=CI" alt="CI status" /></a>
    <img src="https://img.shields.io/badge/Release-1.0.0%20not%20yet%20published-D97706?style=for-the-badge" alt="Stable release not yet published" />
    <img src="https://img.shields.io/badge/Kotlin-Coroutines%20%26%20Flows-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin Coroutines and Flows" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android API 24+" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=for-the-badge&logo=apache&logoColor=white" alt="Apache 2.0 License" /></a>
  </p>
</div>

---

*Ekam* (Sanskrit: **एकम्** — *"The One / Singular Truth"*) was built because most Kotlin and Android MVI libraries give you a `StateFlow` wrapper and leave you to reinvent task cancellation, debounce, retry, state persistence, observability, child-store composition, and test harnesses.

**Ekam MVI 1.0** pairs a pure-Kotlin, Android-free `:ekam-core` runtime with optional Android/Compose/Hilt integration, platform adapters, testing utilities, and developer tooling—using **one unified 6-verb `@EkamDsl` API** designed to stay predictable for both **human teams** and **AI coding assistants**.

> **Release status:** Ekam 1.0 is merged into `main`. Stable 1.0.0 has **not** been published. Previously published 1.0.0 prototype artifacts are superseded. See the [1.0 release notes](https://nagasubscribe-collab.github.io/Ekam/#/releases/1.0.0) for publication status.

**[Explore the Ekam documentation](https://nagasubscribe-collab.github.io/Ekam/#/)** — practical guides, tutorials, API reference, architecture, and Ekam Studio.

## The 6-Verb Unified DSL

Every store—from a 10-line counter to a production search or checkout screen—uses the exact same 6 verbs inside `createStore<State, Action, Event>(...)` (or `createStateStore<State, Action>(...)` when no one-shot events are needed). No marker interfaces, no public `Command` generic, no `EffectHandler`, and no Tier-1/Tier-2 split.

| Verb | Where | Purpose | Guarantees |
|---|---|---|---|
| `on<ActionSubtype> { action -> ... }` | `StoreBuilder` | Handle an exact concrete action type | Synchronous & pure; duplicate registration fails fast at build time |
| `onStart { ... }` | `StoreBuilder` | Run once on store start (after state restore) | Synchronous; launch startup `task(...)` work without `ViewModel.init` boilerplate |
| `observe(flow, name, mode) { value -> ... }` | `StoreBuilder` | Collect continuous `Flow` tied to store scope | Supports `AlwaysActive` & `WhileSubscribed`; emissions route through the actor |
| `update { copy(...) }` | `HandlerScope` / `TaskScope` | Pure, synchronous state transition | `@EkamDsl` blocks `suspend`, `task`, and `emitEvent` inside `update` at compile time |
| `task(key, mode, debounce, retry, onError) { ... }` | `HandlerScope` | Keyed async work (`Latest`, `Sequential`, `Drop`, `Concurrent`) | Built-in `debounce`, `TaskRetryPolicy`, `onError`; `TaskScope.update`/`emitEvent` route back through the single-writer actor; `CancellationException` always rethrows |
| `emitEvent(event)` | `HandlerScope` / `TaskScope` | Ephemeral UI cue (snackbar, navigation, haptic) | Bounded, single-consumer, at-most-once (`CollectEvents`); dialogs/banners/errors belong in state |

## Copy-Pasteable Complete Feature Example

Ekam standardizes on the **Standalone Store + Thin ViewModel + Stateless Compose Screen** pattern:

### 1. Contract & Standalone Store (`SearchStore.kt`)

```kotlin
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.createStore
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlin.time.Duration.Companion.milliseconds

data class SearchState(
  val query: String = "",
  val results: List<String> = emptyList(),
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
)

sealed interface SearchAction {
  data class QueryChanged(val query: String) : SearchAction
  data object Clear : SearchAction
}

sealed interface SearchEvent {
  data class ShowSnackbar(val message: String) : SearchEvent
}

fun interface SearchRepository {
  suspend fun search(query: String): List<String>
}

class SearchStore @Inject constructor(
  private val repository: SearchRepository,
  private val runtime: EkamRuntime = EkamRuntime(),
) {
  fun create(scope: CoroutineScope): EkamStore<SearchState, SearchAction, SearchEvent> =
    createStore(
      name = "SearchStore",
      initialState = SearchState(),
      scope = scope,
      runtime = runtime,
    ) {
      on<SearchAction.QueryChanged> { action ->
        val trimmed = action.query.trim()
        if (trimmed.isEmpty()) {
          update { copy(query = action.query, results = emptyList(), isLoading = false, errorMessage = null) }
        } else {
          update { copy(query = action.query, isLoading = true, errorMessage = null) }
          task(
            key = "search",
            mode = TaskMode.Latest,
            debounce = 300.milliseconds,
            onError = { failure ->
              val msg = failure.message ?: "Search failed"
              update { copy(isLoading = false, errorMessage = msg) }
              emitEvent(SearchEvent.ShowSnackbar(msg))
            },
          ) {
            val items = repository.search(trimmed)
            update { copy(results = items, isLoading = false) }
          }
        }
      }

      on<SearchAction.Clear> {
        update { SearchState() }
      }
    }
}
```

### 2. Thin `@HiltViewModel` (`SearchViewModel.kt`)

```kotlin
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class SearchViewModel @Inject constructor(
  searchStore: SearchStore,
) : ViewModel() {
  private val store = searchStore.create(viewModelScope)

  val state: StateFlow<SearchState> = store.state
  val events: Flow<SearchEvent> = store.events

  fun onAction(action: SearchAction) {
    store.dispatch(action)
  }

  override fun onCleared() {
    store.close()
    super.onCleared()
  }
}
```

### 3. Compose Route & Stateless UI (`SearchScreen.kt`)

```kotlin
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ekam.mvi.android.CollectEvents

@Composable
fun SearchRoute(viewModel: SearchViewModel) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  CollectEvents(viewModel.events) { event ->
    when (event) {
      is SearchEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.message)
    }
  }

  SearchScreen(
    state = state,
    onAction = viewModel::onAction,
    snackbarHostState = snackbarHostState,
  )
}
```

### 4. Deterministic JVM Unit Test (`SearchStoreTest.kt`)

```kotlin
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.testing.TestEkamDispatchers
import com.ekam.mvi.testing.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class SearchStoreTest {
  @Test
  fun `debounces rapid queries and cancels stale searches via TaskMode Latest`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val repo = SearchRepository { query -> listOf("Result for $query") }
    val store = SearchStore(
      repository = repo,
      runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
    ).create(scope = this)

    store.test(this) {
      send(SearchAction.QueryChanged("k"))
      advanceTimeBy(150.milliseconds)
      send(SearchAction.QueryChanged("kotlin"))
      advanceTimeBy(300.milliseconds)
      advanceUntilIdle()

      assertStateEquals(
        SearchState(query = "kotlin", results = listOf("Result for kotlin"), isLoading = false),
      )
      assertNoEvents()
    }
  }
}
```

## Architecture

### Module boundaries

![Ekam 1.0 Module Architecture](docs/assets/ekam-module-architecture.svg)

`:ekam-core` depends only on `kotlinx-coroutines-core`—Android, Compose, Hilt, Lint, and developer tooling sit in outer integration modules, and `:ekam-ai-api` remains standalone. `:ekam-bom` and `:ekam-catalog` align versions without adding runtime layers. See [Architecture Overview](https://nagasubscribe-collab.github.io/Ekam/#/architecture/overview) for full module details.

### Store runtime execution

![EkamStore Runtime Execution and Data Flow](docs/assets/ekam-store-runtime.svg)

Actions enter a bounded FIFO actor queue (`dispatch()` returns `Boolean` for non-blocking queue acceptance; `send()` suspends until the synchronous handler commits and throws if closed). A single serialized actor runs synchronous `@EkamDsl` handlers (`on`, `onStart`, `observe`), commits pure `update { ... }` snapshots to `StateFlow<S>`, sends one-shot cues to bounded single-consumer `events: Flow<E>`, and schedules keyed `task(...)` work (`Latest`, `Drop`, `Sequential`, `Concurrent`, with built-in `debounce`, `TaskRetryPolicy`, and `onError`) whose `TaskScope.update` and `TaskScope.emitEvent` calls route back through the actor. `StatePersistence` writes are conflated on IO, `diagnostics: Flow<StoreEvent>` streams runtime events, and `StoreObserver` dispatches traces on a bounded async queue. See [Lifecycle and Concurrency](https://nagasubscribe-collab.github.io/Ekam/#/architecture/lifecycle-and-concurrency) for full semantics.

### Dependency Atlas & 3D Architecture Diagnosis

**[Open interactive Architecture Diagnosis workbench](https://nagasubscribe-collab.github.io/Ekam/architecture/diagnosis.html)** (local file: [`docs/architecture/diagnosis.html`](docs/architecture/diagnosis.html)) — inspect component findings, search modules and files, explore the radial dependency map, and rotate the 3D dependency layers offline.

![Ekam Radial Dependency Atlas](docs/assets/ekam-dependency-atlas.png)

![Ekam 3D Dependency Layers](docs/assets/ekam-dependency-3d.png)

## Learn the API

- [Ekam 1.0 Getting Started](https://nagasubscribe-collab.github.io/Ekam/#/ekam-1.0)
- [Core Concepts](https://nagasubscribe-collab.github.io/Ekam/#/core-concepts)
- [Production Android Structure](https://nagasubscribe-collab.github.io/Ekam/#/guides/production-android-structure)
- [Architecture Overview](https://nagasubscribe-collab.github.io/Ekam/#/architecture/overview)
- [Lifecycle and Concurrency](https://nagasubscribe-collab.github.io/Ekam/#/architecture/lifecycle-and-concurrency)
- [Testing Cookbook](https://nagasubscribe-collab.github.io/Ekam/#/testing/cookbook)
- [Troubleshooting](https://nagasubscribe-collab.github.io/Ekam/#/troubleshooting)
- [Public API Reference](https://nagasubscribe-collab.github.io/Ekam/#/api-reference)
- [Tutorials](https://nagasubscribe-collab.github.io/Ekam/#/tutorials/01-first-feature)
- [Dependency Injection](https://nagasubscribe-collab.github.io/Ekam/#/tutorials/07-dependency-injection)
- [Runtime and Tooling Architecture](https://nagasubscribe-collab.github.io/Ekam/#/tooling/DEVELOPER_TOOLING_ARCHITECTURE)

## Build from source

```bash
git clone https://github.com/nagasubscribe-collab/Ekam.git
cd Ekam
git checkout main
./gradlew :ekam-core:test
```

Run the Android, Showcase, Todo/Weather samples, performance, and architecture checks defined by the repository CI workflow before treating a candidate as validated.

## License

See [LICENSE](LICENSE).
