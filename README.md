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

## Start Lightweight — Add Only What You Need

You do **not** have to adopt a platform suite, DI framework, or inspector to use Ekam. Start with just the MVI core and add outer modules only if you want them:

| Adoption Tier | Modules | What It Pulls In |
|---|---|---|
| **Core MVI (pure JVM)** | `:ekam-core` (+ `:ekam-testing`) | **Only `kotlinx-coroutines-core`**. Zero Android, Compose, Hilt, or reflection dependencies. |
| **Android + Compose MVI** | `:ekam-core` + `:ekam-android` | Only `:ekam-core` + AndroidX Lifecycle & Compose (`CollectEvents`, `SavedStateHandle.persist`, Lint). **No** OkHttp, DataStore, WorkManager, Navigation, ML Kit, or `:ekam-platform` pulled in (enforced in CI). |
| **Opt-in Add-ons** | `:ekam-hilt`, `:ekam-platform`, `:ekam-tooling`, `:studio:desktop`, `:ekam-ai-api` | Strictly optional. Add Hilt helpers, 15 testable Android platform ports, live Studio inspector, or AI proposal contracts only where your app needs them. |

## Before vs. After: Why Not Plain `ViewModel` + `StateFlow`?

Plain `ViewModel` + `MutableStateFlow` works great for simple screens. The pain starts the moment a screen combines **debounced search** and a **double-tap-safe submit** with one-shot snackbars:

<details open>
<summary><strong>Before — Plain ViewModel + StateFlow + Channel (hidden coroutine footguns)</strong></summary>

```kotlin
class CheckoutViewModel(private val repo: CheckoutRepository) : ViewModel() {
  private val _state = MutableStateFlow(CheckoutState())
  val state: StateFlow<CheckoutState> = _state.asStateFlow()
  private val _events = Channel<CheckoutEvent>(Channel.BUFFERED)
  val events: Flow<CheckoutEvent> = _events.receiveAsFlow()

  private var searchJob: Job? = null
  private var submitJob: Job? = null // Easy to forget cancellation / double-tap race

  fun onQueryChanged(query: String) {
    _state.update { it.copy(query = query, isSearching = true, error = null) }
    searchJob?.cancel()
    searchJob = viewModelScope.launch {
      delay(300) // Manual debounce; hard to reason about with rapid cancellations
      try {
        val items = repo.search(query)
        _state.update { it.copy(results = items, isSearching = false) }
      } catch (e: Exception) {
        // Bug #1: catches CancellationException unless you manually rethrow it!
        // Bug #2: a late failure from an old request can overwrite newer state!
        _state.update { it.copy(isSearching = false, error = e.message) }
      }
    }
  }

  fun onSubmit() {
    if (submitJob?.isActive == true) return // Bug #3: non-atomic check-then-act off-main
    submitJob = viewModelScope.launch {
      _state.update { it.copy(isSubmitting = true) }
      runCatching { repo.submit(_state.value.cart) } // Bug #4: runCatching swallows CancellationException!
        .onSuccess { _events.send(CheckoutEvent.NavigateReceipt(it.id)) }
        .onFailure { _state.update { s -> s.copy(isSubmitting = false, error = it.message) } }
    }
  }
}
```

</details>

<details open>
<summary><strong>After — Ekam 6-Verb Store (actor-serialized, cancel-safe, pure JVM testable)</strong></summary>

```kotlin
fun createCheckoutStore(
  scope: CoroutineScope,
  repo: CheckoutRepository,
  runtime: EkamRuntime = EkamRuntime(),
) = createStore<CheckoutState, CheckoutAction, CheckoutEvent>(
  name = "CheckoutStore",
  initialState = CheckoutState(),
  scope = scope,
  runtime = runtime,
) {
  on<CheckoutAction.QueryChanged> { action ->
    update { copy(query = action.query, isSearching = true, error = null) }
    task(
      key = "search",
      mode = TaskMode.Latest,          // Auto-cancels stale searches; prevents ghost onError writes
      debounce = 300.milliseconds,     // Built-in virtual-clock-friendly debounce
      onError = { e -> update { copy(isSearching = false, error = e.message) } },
    ) {
      val items = repo.search(action.query)
      update { copy(results = items, isSearching = false) } // Routed back through single-writer actor
    }
  }

  on<CheckoutAction.Submit> {
    task(
      key = "submit",
      mode = TaskMode.Drop,            // Atomic double-tap protection while in flight
      onError = { e -> update { copy(isSubmitting = false, error = e.message) } },
    ) {
      update { copy(isSubmitting = true) }
      val receipt = repo.submit(currentState.cart)          // CancellationException always rethrows
      update { copy(isSubmitting = false) }
      emitEvent(CheckoutEvent.NavigateReceipt(receipt.id))
    }
  }
}
```

</details>

What changed:
- **Zero manual `Job?` bookkeeping** — `TaskMode.Latest`, `Drop`, `Sequential`, and `Concurrent` are first-class runtime primitives.
- **No `CancellationException` traps** — cancellation is always rethrown, never retried, and never passed to `onError`.
- **No stale ghost writes** — `Latest` / `Drop` release admission atomically under the actor, and every `update`/`emitEvent` from `TaskScope` routes back through the single-writer FIFO queue.
- **Zero Android dependency in tests** — the store runs on pure JVM with deterministic virtual time (`store.test(this)`).

## The 6-Verb Unified DSL

Every store—from a 10-line counter to a production search or checkout screen—uses the exact same 6 verbs inside `createStore<State, Action, Event>(...)` (or `createStateStore<State, Action>(...)` when no one-shot events are needed). No marker interfaces, no public `Command` generic, no `EffectHandler`, and no Tier-1/Tier-2 split.

| Verb | Where | Purpose | Guarantees |
|---|---|---|---|
| `on<ActionSubtype> { action -> ... }` | `StoreBuilder` | Handle an exact concrete action type | Synchronous & pure; duplicate or abstract/interface registration fails fast at build time |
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

## How Ekam Compares (and When Not to Use It)

| Framework | Authoring Model | Keyed Concurrency, Debounce & Retry | Compile-Time Guardrails | Platforms | Best Fit |
|---|---|---|---|---|---|
| **Ekam MVI 1.0** | 6-verb `@EkamDsl` (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`) over a single-writer FIFO actor | Built-in (`Latest`, `Sequential`, `Drop`, `Concurrent`, `debounce`, `TaskRetryPolicy`, `ObserveRetryPolicy`) | `@EkamDsl` blocks `suspend`/`task`/`emitEvent` inside `update`; build-time duplicate/abstract `on<T>` checks | Android / JVM (KMP planned separately) | Android teams wanting strong coroutine concurrency semantics, low boilerplate, and predictable AI/human conventions |
| **Plain `ViewModel` + `StateFlow`** | Ad-hoc `MutableStateFlow` + `viewModelScope.launch` | Manual (`Job?`, `delay`, `flatMapLatest`, custom locks) | None | Android / KMP | Small apps or simple forms with minimal async coordination |
| **Orbit MVI** | `intent { reduce { ... }; postSideEffect(...) }` container DSL | Manual coroutine operators inside `intent` | Minimal DSL scoping | KMP + Android | Teams wanting minimal ceremony and mature KMP support today |
| **MVIKotlin / Mobius** | Strict `Executor` + pure `Reducer` (+ `Bootstrapper` / `EffectHandler`) | Explicit effect/message routing (more boilerplate) | Strong structural separation across types | KMP + Android (MVIKotlin) / JVM (Mobius) | Teams needing strict Elm-style reducer purity across multiplatform targets |
| **FlowMVI** | Plugin-based `Store` with composable middleware/plugins | Plugin & operator driven | Strong DSL + plugin lifecycle | KMP + Android | Multiplatform apps that want a rich, extensible plugin ecosystem |
| **Mavericks** | `MavericksViewModel` + `Async<T>` + `setState` | `execute` helpers with `retainValue` / `Async` | Lifecycle/process-death conventions | Android | Legacy/existing Airbnb-style Android codebases (heavier ViewModel coupling) |
| **Cash App Molecule** | `@Composable` functions emitting `StateFlow` | Compose `LaunchedEffect` / `produceState` | Compose compiler + runtime | KMP + Android | Teams that love expressing state machines directly in Compose runtime |

### When **not** to choose Ekam today

Be pragmatic—Ekam is probably **not** the right pick right now if:
- **You need Kotlin Multiplatform (iOS/Desktop/Web) today.** Ekam 1.0 is deliberately Android/JVM-first (`:ekam-core` is pure JVM, Android-free); KMP targets are planned as a separate effort. Consider **Orbit MVI**, **FlowMVI**, **MVIKotlin**, or **Molecule** for KMP today.
- **You need a Maven Central release right now.** Stable `1.0.0` is merged on `main`, but Maven Central publication is not finished yet—today you consume Ekam from source.
- **Your screens are simple CRUD forms.** Plain `ViewModel` + `StateFlow` is zero dependencies and already plenty when you don't juggle cancelling/debounced/double-tap-guarded async workflows.
- **You want `@Composable`-driven state derivation.** Use **Cash App Molecule** if your team prefers writing presenters inside the Compose runtime.

## Built for Humans & AI Coding Agents

Ad-hoc MVI codebases are hard for both new teammates and AI coding assistants: every screen invents its own `Job?` cancellation, error mapping, and event channel pattern.

Ekam removes guesswork with one small, enforceable surface:
- **One 6-verb grammar** (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`) across every feature.
- **Compile-time `@EkamDsl` fences** that stop `suspend` calls, side effects, or nested tasks from leaking into `update { ... }`.
- **First-class agent context shipped in-repo:**
  - [`AGENTS.md`](AGENTS.md) & [`CLAUDE.md`](CLAUDE.md) — canonical architecture rules, quick-reference table, and copy-pasteable feature pattern.
  - [`docs/llms-full.txt`](docs/llms-full.txt) — single-file LLM reference matching the current `main` API.
  - [`.agents/skills/`](.agents/skills/) — dedicated skills for feature engineering, runtime debugging, and architecture review.

## Architecture

### Module boundaries

![Ekam 1.0 Module Architecture](docs/assets/ekam-module-architecture.svg)

`:ekam-core` depends only on `kotlinx-coroutines-core`, and `:ekam-android` depends only on `:ekam-core` plus AndroidX Lifecycle/Compose—completely decoupled from `:ekam-platform` and `navigation-compose` (verified in CI). `:ekam-hilt`, `:ekam-platform`, `:ekam-tooling`, `:studio:desktop`, and standalone `:ekam-ai-api` are strictly opt-in outer modules, while `:ekam-bom` and `:ekam-catalog` align versions without adding runtime layers. See [Architecture Overview](https://nagasubscribe-collab.github.io/Ekam/#/architecture/overview) for full module details.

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
