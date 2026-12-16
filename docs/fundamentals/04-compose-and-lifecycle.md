# Fundamentals 4: Compose, ViewModel, and Lifecycle

The core Store is pure Kotlin and is not an Android ViewModel. Ekam's Android artifact provides lifecycle integration so the UI can observe state safely and the Store has a clear owner.

## 1. ViewModel owns the Store lifetime

`EkamViewModel` hosts an `EkamStore` in `viewModelScope`. It can also connect a `SavedStateHandle` and `StateSaver` for compact process-death restoration. When the ViewModel is cleared, it closes the Store and its owned work.

Use the ViewModel as the Android lifecycle boundary. Keep the reducer and EffectHandler as ordinary Kotlin classes so they remain easy to test.

For the counter from [Fundamentals 2](02-state-intent-reducer.md), the host can be as small as:

```kotlin
class CounterViewModel : EkamViewModel<
  CounterState,
  CounterIntent,
  NoCommand,
  NoEffect,
>(
  storeName = "CounterStore",
  defaultInitialState = CounterState(),
  reducer = CounterReducer(),
  effectHandler = object : EffectHandler<NoCommand, CounterIntent> {
    override suspend fun handle(
      command: NoCommand,
      emit: suspend (CounterIntent) -> Unit,
    ) = Unit
  },
)
```

A simple counter has no asynchronous commands, so the handler is intentionally a no-op. A feature with real commands supplies its own EffectHandler.

## 2. Collect state in Compose

The Android extension `collectState()` delegates to lifecycle-aware state collection:

```kotlin
@Composable
fun CounterScreen(
  store: EkamStore<CounterState, CounterIntent, NoCommand, NoEffect>,
) {
  val state by store.collectState()

  Column {
    Text(text = "Count: ${state.count}")
    Button(onClick = { store.dispatch(CounterIntent.IncrementClicked) }) {
      Text("Increment")
    }
  }
}
```

The screen renders the latest immutable state and dispatches intents in response to user interaction. It does not call the reducer or modify the Store's state directly.

## 3. Collect one-shot effects

If the feature defines an effect type, collect it with `CollectEffects`. For example, the Search feature from [Fundamentals 3](03-commands-and-effects.md) can handle its message effect like this:

```kotlin
@Composable
fun SearchRoute(
  store: EkamStore<SearchState, SearchIntent, SearchCommand, SearchEffect>,
  snackbarHostState: SnackbarHostState,
) {
  store.CollectEffects { effect ->
    when (effect) {
      is SearchEffect.ShowMessage ->
        snackbarHostState.showSnackbar(effect.message)
    }
  }
}
```

The screen should install a single effect collector for that Store. The snippet focuses on the effect bridge; the visible search UI would collect state separately with `store.collectState()`.

The helper is lifecycle-aware and collects while the lifecycle is at least `STARTED`. Because the Store's effect flow is single-consumer, install one collector per Store rather than collecting the same stream independently in multiple composables.

## 4. Keep the responsibilities separate

| Layer | Responsibility | Should not do |
|---|---|---|
| Compose screen | Render state; dispatch intents; handle UI effects | Own business rules or perform repository I/O |
| `EkamViewModel` | Own Store lifetime; bridge Android saved state | Become the reducer or repository |
| `Reducer` | Purely calculate the next transition | Launch coroutines, perform I/O, mutate external objects |
| `EffectHandler` | Execute commands and emit result intents | Directly mutate Compose state |
| `EkamPlatform` | Supply replaceable platform capabilities | Become a feature-specific state container |

## 5. What survives recreation?

A ViewModel survives configuration changes, such as a rotation. It does not survive the operating system killing the app process.

For process-death recovery, pair a `StateSaver<S>` with `SavedStateHandle` and save only compact, meaningful values such as a search query, selected tab, or unfinished draft. Avoid serializing large result lists or transient loading flags. See [Tutorial 3: Process Death, StrictMode & Time-Travel](../tutorials/03-process-death-and-debugging.md).

## 6. When to use the lightweight API

For a simple synchronous state feature, `ekamStore { }` can remove the need to write an explicit Reducer and EffectHandler. For network work, retries, command concurrency, or richer feature behavior, use the full Store pattern. Both produce the same Store runtime and can be hosted by the same lifecycle integration.

## You are ready for your first feature

You now know the roles of State, Intent, Reducer, Transition, Command, EffectHandler, Effect, Store, ViewModel, and Compose.

Continue with [Getting Started](../getting-started.md), then build a complete feature in [Tutorial 1](../tutorials/01-first-feature.md). For the full reference, return to [Core Concepts](../core-concepts.md).
