# Fundamentals 1: The Ekam Mental Model

Ekam is a Kotlin MVI framework. MVI stands for **Model–View–Intent**: the UI displays a model of the screen, user actions become intents, and a predictable state transition updates the model.

You can understand Ekam without knowing another MVI library. Start with one rule:

> The UI describes what happened. The Store decides what the next state is. Separate handlers perform work that should happen outside the reducer.

## 1. The unidirectional loop

A typical interaction follows this path:

```text
User action
    |
    v
Intent --------------------------+
    |                            |
    v                            |
Reducer                          |
    |                            |
    v                            |
Transition                      |
  | state                       |
  | command                     |
  | effect                      |
  v                             |
Store commits state             |
  |                             |
  +--> StateFlow --> Compose UI |
  |                             |
  +--> Command --> EffectHandler
                       |
                       +--> result Intent --+
  |
  +--> Effect channel --> UI event handler
```

The same loop can also receive intents from an `EventSource`, such as a connectivity or database stream. A `StoreObserver` can observe transitions for analytics, performance, crash breadcrumbs, or debugging without owning the feature's state.

## 2. The building blocks

| Building block | What it represents | Typical example |
|---|---|---|
| `EkamStore` | Coordinates the event loop and owns the current state | A checkout screen's store |
| `EkamState` | Immutable snapshot of what the screen should render | Items, query, loading status |
| `EkamIntent` | An input or event sent into the loop | `RefreshClicked`, `ItemsLoaded` |
| `Reducer` | Pure synchronous function that calculates a transition | Set loading state and request data |
| `Transition` | Next state plus optional commands and effects | Loading state + fetch command |
| `EkamCommand` | A description of asynchronous work | Fetch a page, submit a payment |
| `EffectHandler` | Executes commands and emits result intents | Calls a repository or platform port |
| `EkamEffect` | A one-shot UI event | Show a snackbar or navigate |
| `EkamViewModel` | Android lifecycle host for a Store | Keeps the Store across configuration changes |
| `EkamPlatform` | Registry of replaceable platform capabilities (ports) | HTTP, analytics, clock, connectivity |

These are separate responsibilities. The reducer does not call the network. The UI does not mutate the Store's state. A command is not itself the network call; it is the typed request for work.

## 3. What the Store does

An `EkamStore` coordinates the loop. In the current implementation it:

- Accepts intents and processes them in FIFO order.
- Calls the reducer synchronously to produce a `Transition`.
- Publishes the new state through a `StateFlow`.
- Schedules commands using each command's concurrency policy.
- Emits one-shot effects through a buffered channel.
- Notifies configured observers.
- Owns command jobs and connected child-store subscriptions until it is closed.

Think of the Store as the coordinator, not as a repository, database, or ViewModel.

## 4. Two ways to create a Store

Ekam has two progressive APIs:

**Tier 1 — `ekamStore { }`**

Use this for small, synchronous features such as a filter selector, tab choice, or local form step. The DSL still creates a normal `EkamStore` and supports immutable state, effects, observers, event sources, and inspection.

**Tier 2 — full `EkamStore`**

Use an explicit `Reducer` and `EffectHandler` when the feature has asynchronous work, retries, concurrency rules, or a more complex lifecycle. This is the pattern used in the production feature tutorials.

Choose the simplest tier that fits the feature. Do not create a Store for every temporary visual detail: a dropdown's expanded state or a local animation value can remain in Compose.

## 5. A Store is not the whole application

A Store owns one feature's state and event loop. It should not become a service locator or a place to put every business rule in the app.

- Reusable, independently meaningful feature sections can be child stores.
- Shared platform capabilities are accessed through `EkamPlatform` ports.
- Cross-cutting observation belongs in `StoreObserver` implementations.
- Android lifecycle integration belongs in `EkamViewModel` and Compose bindings.

## Check your understanding

1. Does the Compose screen decide the next state? **No.** It dispatches an intent.
2. Does the reducer perform an API request? **No.** It emits a command.
3. Is a snackbar part of durable screen state? Usually **no**; it is a one-shot effect.
4. Is every local UI variable a reason to create a Store? **No.**

Next: [State, Intent, Reducer, and Transition](02-state-intent-reducer.md).
