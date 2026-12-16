# Fundamentals 2: State, Intent, Reducer, and Transition

This lesson builds the smallest useful mental model of an Ekam feature: immutable state goes in, an intent arrives, and a pure reducer returns a transition.

## 1. State is a snapshot

State describes the information the UI needs to render right now. In Ekam, state implementations should be immutable Kotlin data classes and should expose read-only collection types.

```kotlin
data class CounterState(
  val count: Int = 0,
) : EkamState
```

Use `val`, not `var`. Use `List`, `Set`, and `Map` in the public state model, not mutable collection interfaces. Update state by creating a new value with `copy`.

For asynchronous data, Ekam provides `Loadable<T>`:

- `Idle`: no load has started.
- `Loading(previous)`: loading, optionally retaining the last good value.
- `Success(data)`: data is available.
- `Failure(error, previous)`: the load failed, optionally retaining prior data.

This avoids representing one operation with several loosely related booleans such as `isLoading`, `hasError`, and `hasData`.

## 2. Intent describes what happened

An intent is an input to the Store. It can represent a user action or an asynchronous result.

```kotlin
sealed interface CounterIntent : EkamIntent {
  data object IncrementClicked : CounterIntent
  data object ResetClicked : CounterIntent
}
```

The UI dispatches intents; it does not directly assign to state.

## 3. Reducer calculates the next transition

A reducer is a pure, synchronous function:

`(current state, incoming intent) -> Transition`

For a simple counter:

```kotlin
class CounterReducer :
  Reducer<CounterState, CounterIntent, NoCommand, NoEffect> {

  override fun reduce(
    state: CounterState,
    intent: CounterIntent,
  ): Transition<CounterState, NoCommand, NoEffect> =
    when (intent) {
      CounterIntent.IncrementClicked ->
        state.copy(count = state.count + 1).noChange()

      CounterIntent.ResetClicked ->
        state.copy(count = 0).noChange()
    }
}
```

The reducer must not launch coroutines, perform I/O, read wall-clock time directly, or mutate external objects. Given the same state and intent, it should calculate the same result.

## 4. What is a Transition?

A `Transition` packages three possible outputs:

```kotlin
Transition(
  state = nextState,
  commands = listOf(/* asynchronous work to schedule */),
  effects = listOf(/* one-shot UI events */),
)
```

For a counter, only the state changes, so the `noChange()` helper creates a state-only transition. In a network-backed feature, the reducer may return a new loading state and a command. It can also emit an effect, such as a one-shot message after a successful save.

The helper functions make the common cases readable:

- `state.noChange()`: state update only.
- `state.withCommand(command)`: state update plus one command.
- `state.withEffect(effect)`: state update plus one effect.

Despite its name, `noChange()` means “no command or effect”; the state can still be a new snapshot.

## 5. Where does the new state go?

The Store publishes committed state through `StateFlow<S>`. Compose can collect that stream and recompose when the snapshot changes. You will connect this in [Fundamentals 4](04-compose-and-lifecycle.md).

## Practice

Change the counter to support decrementing:

1. Add `DecrementClicked` to `CounterIntent`.
2. Add a reducer branch returning `state.copy(count = state.count - 1).noChange()`.
3. Add a button in the UI that dispatches the new intent.

Then try adding a `Loadable<List<String>>` property to a state class and describe what the UI should render in each of its four cases.

Next: [Commands, EffectHandlers, and Effects](03-commands-and-effects.md).
