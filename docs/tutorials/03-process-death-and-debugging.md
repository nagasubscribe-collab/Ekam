# Tutorial 3: Process Death, Strict Mode, and Time-Travel Debugging

Production Android apps must recover compact user data after process death, protect state immutability, and make difficult runtime behavior observable. Ekam 1.0 provides explicit tools for these jobs.

## 1. Process-death resilience

Do not serialize an entire screen snapshot or a large catalog into Android saved state. Persist only compact, durable user choices and drafts; reconstruct transient presentation state when the feature starts.

Implement the platform-neutral `StateSaver<S>`:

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

The Android module's `SavedStateHandleBridge` connects this contract to `SavedStateHandle` while keeping Android types out of `:ekam-core`. The bridge stores schema metadata, invokes migration before restore, validates supported values, and enforces a conservative payload budget. If data is missing or incompatible, restore from the supplied fallback state.

Use the platform-neutral `StatePersistence<S>` port to restore before the store is exposed and persist committed snapshots asynchronously. On Android, create it with `savedStateHandle.persist(CheckoutStateSaver)` and pass it as `persistence = ...` to `ekamStore`. Restore is synchronous; writes run on the runtime IO dispatcher and are conflated to the latest snapshot if a previous write is still running. The optional `onStatePersisted` callback is also asynchronous. Persist durable state only; loading indicators, snackbar visibility, and temporary progress should be rebuilt.

## 2. Strict-mode validation

Strict mode checks state snapshots for common immutability mistakes and warns about slow synchronous transitions. Enable it explicitly per store through immutable configuration:

```kotlin
import com.ekam.mvi.core.Ekam
import com.ekam.mvi.inspector.EkamInspectorRegistry
import com.ekam.mvi.inspector.installTooling

val runtime = Ekam.configure {
  dispatchers = appDispatchers
  clock = appClock
  installTooling()
}

val store = ekamStore<CheckoutState, CheckoutIntent, CheckoutEffect>(
  name = "CheckoutStore",
  initialState = CheckoutState(),
  scope = viewModelScope,
  runtime = runtime,
) {
  on<CheckoutIntent.NoteChanged> { intent ->
    reduce { copy(deliveryNote = intent.value) }
  }
}
```

Configuration is captured by the store at construction. There is no mutable process-global `configure()` call. Observer callbacks are delivered in order on a bounded background queue, not on the transition actor. A slow observer cannot block state transitions; overflow is counted in `store.droppedObserverNotificationCount` and reported as an event. Observer exceptions are isolated.

## 3. In-app time-travel debugging

When the opt-in tooling observer is installed through `Ekam.configure { installTooling() }`, it registers a bounded historical projection with the inspector registry:

```kotlin
// Display a recorded historical snapshot.
EkamInspectorRegistry.stores.value["CheckoutStore"]?.timeTravelTo(traceIndex = 4)

// Return to the latest live state.
EkamInspectorRegistry.stores.value["CheckoutStore"]?.resumeLive()
```

Time travel changes only the tooling projection exposed by `InspectableStoreHandle.observer.displayedState`. The application's `store.state` remains live and continues to process intents. Historical inspection does not replay reducers or repeat side effects.

The Inspector can show transition history, field-level state diffs, task lifecycle events, and correlated platform diagnostics. Task lifecycle is expressed using 1.0 task IDs and outcomes—not the old public command model.

## 4. Export AI-ready trace JSON

When a QA issue is difficult to reproduce, export a bounded trace for analysis:

```kotlin
val traceJson: String? = EkamInspectorRegistry
  .stores.value["CheckoutStore"]
  ?.observer
  ?.exportTraceJson(limit = 25)
```

Trace data can help a coding assistant identify the transition sequence, task outcomes, and state fields involved. Review and redact the payload before sharing it outside your development environment. Never include credentials, tokens, personal data, or sensitive business payloads in diagnostics.

## 5. Production guidance

- Keep persisted state small and version the schema when its meaning changes.
- Install the tooling observer intentionally, typically only in debug builds.
- Treat traces as diagnostic data and redact sensitive fields.
- Use one lifecycle-aware collector for single-consumer effect and event streams.
- Verify process restoration and time travel with deterministic tests.

Next: [Tutorial 4 — Testing Ekam 1.0](04-testing-pyramid.md).
