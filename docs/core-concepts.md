# Core Concepts: Ekam 1.0

This guide explains the mental model behind Ekam 1.0's **Unified 6-Verb MVI DSL**. You can learn the entire authoring surface in 10 minutes.

## 1. What is a store?

A store is the single-writer state engine for a feature. It:

1. Holds one immutable state snapshot (`StateFlow<S>`).
2. Accepts typed actions (`A`) through a bounded FIFO queue.
3. Runs one matching synchronous `on<Action>` handler (or `onStart` / `observe`) on its serialized actor.
4. Commits pure `update { copy(...) }` transitions, emits one-shot `emitEvent(e)` UI cues, and schedules keyed `task(...)` async work whose results commit safely back through the actor.

The public store type is `EkamStore<State, Action, Event>` (or `StateStore<State, Action>` when no one-shot events are needed). No marker interfaces and no public `Command` generic.

## 2. The 6 Verbs

| Verb | Meaning |
|---|---|
| `on<Action>` | Handle a concrete user/domain action synchronously |
| `onStart` | Run once when the store starts (after state restore) |
| `observe` | Collect a continuous `Flow` tied to the store lifecycle |
| `update` | Pure, synchronous state mutation (`@EkamDsl` guarded) |
| `task` | Keyed async work (`Latest`, `Sequential`, `Drop`, `Concurrent`) with `debounce`, `retry`, `onError` |
| `emitEvent` | Bounded, single-consumer ephemeral UI cue |

## 3. Follow one button tap

A user types `"kotlin"` into a search bar:

1. UI sends `SearchAction.QueryChanged("kotlin")` via `onAction`.
2. The store queues the action into its bounded FIFO actor channel.
3. The serialized actor runs `on<SearchAction.QueryChanged>`:
   - `update { copy(query = "kotlin", isLoading = true) }` commits synchronously to `state`.
   - `task(key = "search", mode = TaskMode.Latest, debounce = 300.milliseconds)` schedules async work, cancelling any previous `"search"` task.
4. After 300 ms debounce, the task calls `repository.search("kotlin")` off-actor.
5. `TaskScope.update { copy(results = items, isLoading = false) }` routes the state commit back through the single-writer actor (dropped automatically if the task was cancelled).

State never mutates off-actor, and stale requests cannot overwrite newer results.

## 4. A tiny counter

```kotlin
data class CounterState(val count: Int = 0)

sealed interface CounterAction {
  data object Increment : CounterAction
  data object Reset : CounterAction
}

val counterStore = createStateStore<CounterState, CounterAction>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = viewModelScope,
) {
  on<CounterAction.Increment> { update { copy(count = count + 1) } }
  on<CounterAction.Reset> { update { copy(count = 0) } }
}
```

## 5. State or event?

- Put durable UI information in **state**: loading flags, form errors, dialogs, offline banners, selected tabs.
- Put ephemeral one-shot cues in **events** (`emitEvent`): snackbars, navigation, haptics.

`events` is a bounded single-consumer flow collected with `CollectEvents(viewModel.events)` (`repeatOnLifecycle(STARTED)`). Overflow drops the new event and increments `droppedEventCount`.

## 6. When should you use a store?

| Scenario | Recommended approach |
|---|---|
| Dropdown expanded, scroll position, password visibility | Compose `remember` |
| Feature state, filters, forms, debounced search, repository calls | Standalone Store + Thin ViewModel using the 6-verb DSL |
| Reusable sub-feature | Child store composed via `observe(child.state)` + `onClose = { child.close() }` |

Continue with [Getting Started](ekam-1.0.md), [API Reference](api-reference.md), and [Testing Cookbook](testing/cookbook.md).
