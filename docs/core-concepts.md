# Core Concepts (Beginner's Guide)

New to **MVI** (Model-View-Intent) or **Ekam**? This 5-minute guide explains every core concept in plain English—no prior MVI experience required.

---

## 1. What Is a Store?

A **Store** (`EkamStore`) is the **brain of a screen or feature** (not a database!).

It does four simple jobs:
1. Holds the **single current `State`** of your screen (e.g., search text, loading spinner, list of items, error message).
2. Accepts **`Intent`s** (things that happened, like *"user tapped Login"* or *"server returned 10 items"*).
3. Runs your **`Reducer`** to calculate the next `State` safely on one predictable path.
4. Runs background work (**`Command`s** like network/database calls) and sends one-time UI notifications (**`Effect`s** like Snackbars or Navigation).

> **Is a Store the same as an Android `ViewModel`?**  
> Think of **`EkamStore`** as the **engine** (pure Kotlin—zero Android imports, super fast to unit test) and **`EkamViewModel`** as the **Android holder** that keeps your Store alive across screen rotations and hooks it into `SavedStateHandle`.

---

## 2. The Coffee Shop Analogy (Understand Ekam in 30 Seconds)

Imagine a small specialty coffee shop:

| Ekam Concept | Coffee Shop Equivalent | Plain-English Meaning |
| :--- | :--- | :--- |
| **`Screen` (Compose UI)** | The menu display board & counter | Shows the current `State` and sends `Intent`s when a user taps something |
| **`State`** | The order board showing what's ready | An immutable snapshot of everything currently visible on screen |
| **`Intent`** | Customer's order slip (*"1 Latte"*) | A signal that something happened (user tap or background result) |
| **`Reducer`** | The Manager updating the order board | Pure, instant rule: `oldState + intent -> newState` (+ optional work tickets) |
| **`Command`** | A kitchen ticket (*"Brew 1 Latte"*) | A description of background work to execute (API call, DB write, AI prompt) |
| **`EffectHandler`** | The Barista operating the espresso machine | Actually performs the async `Command` and sends a result `Intent` back |
| **`Effect`** | Calling *"Order #42 ready!"* once over the speaker | A transient, in-process UI event (Snackbar, Toast, Navigate, Haptic) delivered to one collector at most once |
| **`Store`** | The entire coffee shop workflow | Connects Screen, Reducer, EffectHandler, and observers in one clean loop |

---

## 3. Tracing One Button Tap Step-by-Step

Here is exactly what happens when a user taps **"Refresh Weather"** on a screen:

```mermaid
sequenceDiagram
    participant UI as Compose Screen
    participant Store as EkamStore
    participant Reducer as Pure Reducer
    participant Handler as EffectHandler (API)

    UI->>Store: 1. dispatch(Intent.RefreshClicked)
    Store->>Reducer: 2. reduce(oldState, RefreshClicked)
    Reducer-->>Store: 3. Transition(state = Loading, command = FetchWeather)
    Store-->>UI: 4. StateFlow emits Loading -> Spinner appears!
    Store->>Handler: 5. handle(Command.FetchWeather)
    Handler->>Store: 6. emit(Intent.WeatherLoaded(72°F))
    Store->>Reducer: 7. reduce(loadingState, WeatherLoaded(72°F))
    Reducer-->>Store: 8. Transition(state = Success(72°F), effect = ShowSnackbar("Updated!"))
    Store-->>UI: 9. StateFlow emits 72°F + Channel emits Snackbar once!
```

Notice the golden rule: **data only flows in one direction (Unidirectional Data Flow)**. The UI never mutates state directly, and background threads never touch the UI directly.

---

## 4. Your First Tiny Store (10-Line Counter)

You don't need complex files to start. Here is a complete working counter using Ekam's lightweight **Tier 1 `ekamStore { }`**:

```kotlin
// 1. State: what the UI displays (always an immutable data class)
data class CounterState(val count: Int = 0) : EkamState

// 2. Intent: what the user can do
sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
  data object Reset : CounterIntent
}

// 3. Store: connects State + Intents
val counterStore = ekamStore<CounterState, CounterIntent, NoEffect>(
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

And in Jetpack Compose:

```kotlin
@Composable
fun CounterScreen(store: EkamStore<CounterState, CounterIntent, NoCommand, NoEffect>) {
  val state by store.collectState() // Re-draws automatically when count changes

  Column {
    Text("Count: ${state.count}")
    Button(onClick = { store.dispatch(CounterIntent.Increment) }) {
      Text("+1")
    }
  }
}
```

---

## 5. When Should I Use a Store (and Which Kind)?

**You do NOT need a Store for every little piece of UI state!** Use this decision chart:

```mermaid
flowchart TD
    Q1{"Is this pure visual UI state?<br/>(e.g., dropdown expanded, scroll position, password eye toggle)"}
    Q1 -- "Yes" --> REM["Use plain Compose<br/>remember { mutableStateOf(...) }<br/>(No Store needed!)"]
    Q1 -- "No (business / screen state)" --> Q2{"Does it run async work?<br/>(API calls, DB, retries, AI, WorkManager)"}
    Q2 -- "No (local filters, tabs, form steps)" --> T1["Use Tier 1: ekamStore { }<br/>(~10 lines, zero Command ceremony)"]
    Q2 -- "Yes" --> Q3{"Is it reused inside multiple screens?<br/>(e.g., Update Banner, AI Widget)"}
    Q3 -- "Yes" --> CHILD["Create a Child Store<br/>and attach via connectChild(...)"]
    Q3 -- "No (main screen)" --> T2["Use Tier 2: Full EkamStore / EkamViewModel<br/>(3 files: Contract, Store, Screen)"]
```

### Quick Reference Table

| Scenario | Recommended Tool | Why |
| :--- | :--- | :--- |
| Dropdown open/closed, animation progress, `LazyListState` | Compose `remember` | Ephemeral visual detail; doesn't belong in business logic |
| Filter bar, sort selector, simple settings toggle | **Tier 1 `ekamStore { }`** | Minimal code, still gets Time-Travel & StrictMode |
| Login, Search, Product List, Checkout, Profile | **Tier 2 `EkamViewModel` (`EkamStore`)** | Clean separation of pure `Reducer` + async `EffectHandler` + `ConcurrencyPolicy` |
| Shared sub-feature (In-App Update banner, Cart badge, On-Device AI panel) | **Child Store (`connectChild`)** | Independently testable & drop-in reusable without a God ViewModel |

---

## 6. Coming from MVVM? Here's the Difference

If you've built Android apps with standard Jetpack `ViewModel` + `MutableStateFlow`, Ekam will feel very familiar—just safer and more structured:

| Standard MVVM | Ekam MVI 1.0 | Benefit |
| :--- | :--- | :--- |
| Multiple `MutableStateFlow`s (`isLoading`, `error`, `items`) that can get out of sync | One immutable `State` data class + `Loadable<T>` | Impossible states like `isLoading = true && error != null` vanish |
| ViewModel calls `viewModelScope.launch { ... }` and mutates state inline | Pure synchronous `Reducer` emits typed `Command` → `EffectHandler` runs it | 100% pure unit tests + safe Time-Travel debugging |
| Manual `var searchJob: Job? = null` to cancel stale searches | `override val concurrencyPolicy = ConcurrencyPolicy.Latest` | Zero race conditions or double-tap checkout bugs |
| `SharedFlow` or `Boolean` flags for Snackbars/Navigation | Bounded `Channel` `EkamEffect` + `store.CollectEffects { }` | Buffers short collector gaps within capacity; overflow is reported, delivery is at-most-once and not durable |

---

## 7. Beginner FAQ

### Why can't I make an API call directly inside `Reducer.reduce()`?
Because `Reducer` must be **instant and deterministic** (like pure math: `2 + 2 = 4`). Keeping I/O out of `Reducer` means:
- Your UI never freezes waiting for a lock.
- Time-Travel scrubbing can replay states without accidentally charging a credit card twice!
- Unit tests run in 1 millisecond with zero mocks.

### Should a dialog or error banner be `State` or `Effect`?
Use this simple rule:
- **Stays visible on screen until dismissed** (alert dialog, offline banner, inline validation error) → put it in **`State`**.
- **Happens once and disappears** (Snackbar/Toast, navigate to next screen, haptic vibration) → emit it as an **`Effect`**.

### Can I have more than one Store on a screen?
Yes! Usually a screen has **one main Store** (hosted in `EkamViewModel`), and if the screen grows complex (e.g., search + filter chips + update banner + AI assistant), you break reusable pieces into **Child Stores** and connect them with `parentStore.connectChild(childStore, ...)`.

---

Ready to try it? Head to **[Getting Started (5 Minutes)](getting-started.md)** or jump straight into **[Tutorial 1: Build Your First Feature](tutorials/01-first-feature.md)**!
