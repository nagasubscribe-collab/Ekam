# Tutorial 3: Process Death, Strict Mode, and Time-Travel Debugging

Production Android apps must recover compact user data after process death, protect state immutability, and make difficult runtime behavior observable. Ekam 1.0 provides explicit tools for these jobs.

## 1. Process-death resilience

Do not serialize an entire screen snapshot or a large catalog into Android saved state. Persist only compact, durable user choices and drafts; reconstruct transient presentation state when the feature starts.

Implement the platform-neutral `StateSaver<S>` in `:ekam-core`:

```kotlin
object CheckoutStateSaver : StateSaver<CheckoutState> {
  override val schemaVersion = 2

  override fun migrate(
    fromVersion: Int,
    saved: Map<String, Any?>,
  ): Map<String, Any?>? = when (fromVersion) {
    1 -> saved + ("deliveryNote" to saved["delivery_message"])
    2 -> saved
    else -> null
  }

  override fun save(state: CheckoutState): Map<String, Any?> = mapOf(
    "promoCode" to state.promoCode,
    "deliveryNote" to state.deliveryNote,
  )

  override fun restore(
    saved: Map<String, Any?>,
    fallback: CheckoutState,
  ): CheckoutState = fallback.copy(
    promoCode = saved["promoCode"] as? String ?: fallback.promoCode,
    deliveryNote = saved["deliveryNote"] as? String ?: fallback.deliveryNote,
  )
}
```

The `:ekam-android` module's `SavedStateHandle.persist(saver, prefix = ...)` connects this contract to `SavedStateHandle` while keeping Android types out of `:ekam-core`. The bridge stores schema metadata, invokes `migrate(...)` before `restore(...)`, validates supported values, and enforces a conservative payload budget. If data is missing or incompatible, restore falls back safely to `initialState`.

Pass the resulting `StatePersistence<S>` into `createStore(..., persistence = ...)`:
- `restore(initialState)` runs synchronously before `createStore` returns (and before `onStart`).
- Subsequent state commits persist asynchronously on `runtime.dispatchers.io` via a conflated queue.
- Persist durable user drafts/selections only; loading flags and ephemeral snackbars should be rebuilt.

## 2. Strict-mode validation and tooling setup

Strict mode checks state snapshots for common immutability mistakes and warns about slow synchronous handlers. Configure it explicitly through immutable `EkamRuntime` / `EkamStoreConfig`:

```kotlin
import com.ekam.mvi.core.Ekam
import com.ekam.mvi.core.createStore
import com.ekam.mvi.inspector.EkamInspectorRegistry
import com.ekam.mvi.inspector.installTooling

val runtime = Ekam.configure {
  dispatchers = appDispatchers
  clock = appClock
  installTooling()
}

val store = createStore<CheckoutState, CheckoutAction, CheckoutEvent>(
  name = "CheckoutStore",
  initialState = CheckoutState(),
  scope = viewModelScope,
  runtime = runtime,
  persistence = savedStateHandle.persist(CheckoutStateSaver, prefix = "checkout_draft_"),
) {
  on<CheckoutAction.NoteChanged> { action ->
    update { copy(deliveryNote = action.value) }
  }
}
```

Configuration is captured immutably at construction—there is no mutable process-global configuration. Observer callbacks run in order on a bounded background queue, never on the store actor. A slow observer cannot block state transitions; saturation increments `store.droppedObserverNotificationCount` and emits `ObserverNotificationDroppedEvent`. Observer exceptions are isolated.

## 3. In-app time-travel debugging

When the opt-in tooling observer is installed through `Ekam.configure { installTooling() }`, it registers a bounded historical projection with the inspector registry:

```kotlin
// Display a recorded historical snapshot.
EkamInspectorRegistry.stores.value["CheckoutStore"]?.timeTravelTo(4)

// Return to the latest live state.
EkamInspectorRegistry.stores.value["CheckoutStore"]?.resumeLive()
```

Time travel changes only the tooling projection exposed by `InspectableStoreHandle.observer.displayedState`. The application's `store.state` remains live and continues processing actions. Historical inspection never replays handlers or repeats side effects.

The Inspector displays transition history, field-level state diffs, task lifecycle events (`taskId`, `taskKey`, `TaskMode`, outcomes), and correlated platform diagnostics.

## 4. Export AI-ready trace JSON

When a QA issue is difficult to reproduce, export a bounded trace for analysis:

```kotlin
val traceJson: String? = EkamInspectorRegistry
  .stores.value["CheckoutStore"]
  ?.observer
  ?.exportTraceJson(limit = 25)
```

Trace data helps a coding assistant identify the transition sequence, task outcomes, and state fields involved. Always review and redact the payload before sharing it outside your development environment; never include credentials, tokens, PII, or sensitive business data in diagnostics.

## 5. Production guidance

- Keep persisted state small and bump `schemaVersion` when its meaning changes.
- Install the tooling observer intentionally (typically only in debug builds).
- Treat traces as diagnostic data and redact sensitive fields.
- Keep one lifecycle-aware `CollectEvents(viewModel.events)` collector per store.
- Verify process restoration and time travel with deterministic unit tests.

Next: [Tutorial 4 — Testing Ekam 1.0](04-testing-pyramid.md).
