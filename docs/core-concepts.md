# Core Concepts: Ekam 1.0

This guide explains the mental model behind Ekam 1.0. You do not need prior MVI experience.

## 1. What is a store?

A store is the predictable state engine for a feature. It:

1. Holds one immutable state snapshot.
2. Accepts typed intents describing user actions or asynchronous results.
3. Runs one matching synchronous handler for each accepted intent.
4. Emits one-shot effects and schedules asynchronous tasks after the state transition commits.

The public store type is `EkamStore<State, Intent, Effect>`. There is no public command type or command generic in the 1.0 authoring API.

## 2. The coffee-shop analogy

| Ekam concept | Coffee shop | Meaning |
|---|---|---|
| State | Order board | Immutable snapshot of what the UI should display |
| Intent | Customer order slip | A user action or result from background work |
| Handler / reducer block | Manager updating the board | Synchronous, deterministic state transition |
| Async task | Kitchen work ticket | Network, database, file, or other suspend work |
| Effect | Calling a customer when an order is ready | One-shot UI event such as navigation or snackbar |
| Store | Whole workflow | Serializes transitions and coordinates tasks |

The handler is not a place for I/O. It updates state synchronously and declares tasks to run after the transition.

## 3. Follow one button tap

A user taps Refresh:

1. The UI dispatches `Intent.Refresh`.
2. The store accepts it into its bounded intent queue.
3. The serialized actor invokes the matching `on<Intent.Refresh>` handler.
4. The handler commits `State(isLoading = true)` and registers a task.
5. The task calls the repository away from the reducer path.
6. The task sends `Intent.Refreshed(result)` back through the store.
7. The store processes that result as another serialized transition.

State always changes through the store. Background work never mutates UI state directly.

## 4. A tiny counter

```kotlin
data class CounterState(val count: Int = 0) : EkamState

sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
  data object Reset : CounterIntent
}

val counterStore = ekamStore<CounterState, CounterIntent>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = viewModelScope,
) {
  on<CounterIntent.Increment> {
    reduce { copy(count = count + 1) }
  }
  on<CounterIntent.Reset> {
    reduce { copy(count = 0) }
  }
}
```

The UI observes `store.state` and dispatches intents from event callbacks. A ViewModel can own the store lifetime.

## 5. Add asynchronous work

```kotlin
sealed interface SearchIntent : EkamIntent {
  data class QueryChanged(val query: String) : SearchIntent
  data class ResultsLoaded(val items: List<String>) : SearchIntent
}

data class SearchState(
  val query: String = "",
  val items: List<String> = emptyList(),
) : EkamState

val searchStore = ekamStore<SearchState, SearchIntent>(
  name = "SearchStore",
  initialState = SearchState(),
  scope = viewModelScope,
) {
  on<SearchIntent.QueryChanged> { intent ->
    reduce { copy(query = intent.query) }
    runAsync(key = "search", policy = ConcurrencyPolicy.Latest) {
      send(SearchIntent.ResultsLoaded(repository.search(intent.query)))
    }
  }
  on<SearchIntent.ResultsLoaded> { intent ->
    reduce { copy(items = intent.items) }
  }
}
```

The Latest policy cancels older work with the same key. Other policies are Concurrent, Drop, and Sequential (FIFO). Retry is configured separately through `RetryPolicy`.

## 6. State or effect?

- Put information that should remain visible until changed or dismissed in **state**: form errors, loading, selected tab, offline banner.
- Put transient events in **effects**: show a snackbar, navigate, trigger haptics.

Effects use a bounded single-consumer queue. Multiple collectors compete for items; install one lifecycle-aware collector. Overflow drops the new effect and increments `droppedEffectCount`. Effects are not durable state.

## 7. When should you use a store?

You do not need a store for every visual detail.

| Scenario | Recommended approach |
|---|---|
| Dropdown expanded, scroll position, password visibility | Compose `remember` |
| Business state, filters, form workflow | Ekam store with the simple DSL |
| Search, repository calls, retries, uploads | Same DSL with `runAsync` |
| Reusable independent feature | Child store with explicit mappings and ownership |

## 8. What makes Ekam predictable?

- One serialized transition path.
- Immutable state snapshots.
- I/O and suspension outside reducer execution.
- Typed result intents.
- Explicit concurrency, retry, and lifecycle behavior.
- Injectable runtime resources and bounded queues.

## 9. What boilerplate does Ekam reduce?

Ekam meaningfully reduces several kinds of repetitive framework implementation:

- **Reducer and effect-handler wiring:** the typed `ekamStore { on<Intent> { ... } }` DSL replaces manually connecting separate reducer and effect-handler objects.
- **Asynchronous task lifecycle management:** `runAsync` registers work with the store so it participates in the store's lifecycle instead of requiring each feature to build its own task-tracking machinery.
- **Cancellation and concurrency policies:** keyed `Latest`, `Sequential`, `Drop`, and `Concurrent` policies provide reusable behavior rather than bespoke coroutine coordination in each feature.
- **State-transition coordination:** the serialized intent actor provides one transition path, so features do not each implement their own synchronization around state updates.
- **Child-store lifecycle and ownership:** explicit `OWNED` and `BORROWED` composition handles attachment, detachment, and shutdown consistently.
- **Runtime and observer infrastructure:** shared runtime configuration and observer fan-out avoid repeating cross-cutting infrastructure in every feature.

This is a reduction in framework plumbing, not a promise of zero application code. Developers still define their feature's state and intents, implement business rules, choose repository boundaries, build the UI, and wire application dependencies. Ekam provides the reusable runtime mechanisms around that work.

Continue with [Getting Started](ekam-1.0.md) and [Tutorial 1](tutorials/01-first-feature.md).
