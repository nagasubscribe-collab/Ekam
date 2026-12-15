# Tutorial 3: Process Death, StrictMode & Time-Travel Debugging

Production Android apps don't just fail on unit tests — they get killed in the background by the OS, suffer subtle mutable-list bugs, and produce hard-to-repro QA reports. Ekam gives you built-in tools for all three.

---

## 1. Process-Death Resilience (`StateSaver` + `SavedStateHandle`)

Never dump an entire screen state (like a 500-item catalog list) into a `Parcelable` — Android's Binder IPC limit (~1 MB) will crash with `TransactionTooLargeException`.

Instead, implement Ekam's explicit, R8-safe `StateSaver<S>` to save only **compact user intent/draft state** while letting transient flags (`isLoading`) reset cleanly:

```kotlin
object CheckoutStateSaver : StateSaver<CheckoutContract.State> {
  override val schemaVersion = 2

  // Version 1 stored the note under "delivery_message".
  override fun migrate(fromVersion: Int, saved: Map<String, Any?>): Map<String, Any?>? =
    when (fromVersion) {
      1 -> saved + ("deliveryNote" to saved["delivery_message"])
      2 -> saved
      else -> null
    }

  override fun save(state: CheckoutContract.State): Map<String, Any?> = mapOf(
    "promoCode" to state.promoCode,
    "deliveryNote" to state.deliveryNote,
    "selectedTipPercent" to state.selectedTipPercent,
  )

  override fun restore(
    saved: Map<String, Any?>,
    fallback: CheckoutContract.State,
  ): CheckoutContract.State = fallback.copy(
    promoCode = saved["promoCode"] as? String ?: fallback.promoCode,
    deliveryNote = saved["deliveryNote"] as? String ?: fallback.deliveryNote,
    selectedTipPercent = saved["selectedTipPercent"] as? Int ?: fallback.selectedTipPercent,
  )
}
```

Pass `savedStateHandle` and `stateSaver = CheckoutStateSaver` to `EkamViewModel` — Ekam automatically restores state on recreation and persists every new state transition via `SavedStateHandleBridge`. The bridge treats pre-metadata saves as schema version 1, runs the saver migration, validates supported values, and enforces a conservative 32 KiB default payload budget. Invalid or incompatible saved data falls back to the supplied initial state; pass `onRestoreError` to `SavedStateHandleBridge.restore` when using the bridge directly to observe recovery.

---

## 2. Catching State Bugs Early (`StrictModeValidator`)

When `enableStrictMode = true` (default in debug builds), Ekam validates every `EkamState` snapshot after each reduction and fails fast with actionable fix hints if it detects:
- Mutable collections (`ArrayList`, `MutableMap`, `MutableSet`) accidentally stored in `State`
- Non-data-class state types lacking structural equality

Turn it off in release builds if desired:

```kotlin
EkamViewModel(
  // ...
  enableInspector = BuildConfig.DEBUG,
  enableStrictMode = BuildConfig.DEBUG,
)
```

---

## 3. In-App Time-Travel Debugging

Every store with `enableInspector = true` automatically registers with `EkamInspectorRegistry` and maintains a bounded ring buffer (default 100 transitions) inside `TimeTravelObserver`:

```kotlin
// Jump to historical state index 4 (side effects are paused safely!)
store.timeTravelTo(traceIndex = 4)

// Resume normal live execution
store.resumeLive()
```

Inside Ekam's `:feature:inspector` screen (or the floating **TRACE** pill), engineers and QA can:
- Scrub backwards and forwards across every `Intent` and see the live UI update in real time
- Inspect field-by-field diffs between `previousState` and `nextState`
- See `Command` statuses (`Executed`, `Cancelled`, `Dropped`, `Failed`)
- View correlated **Analytics**, **A/B Exposures**, **Logs**, **Perf Spans**, and **Crash Breadcrumbs**

---

## 4. Exporting AI-Ready Trace JSON

When a subtle bug happens during QA, export the last N transitions as structured JSON and paste it straight into Claude Code, Antigravity, Gemini, or ChatGPT:

```kotlin
val traceJson: String? = EkamInspectorRegistry
  .stores.value["RoastOpsStore"]
  ?.observer
  ?.exportTraceJson(limit = 25)
```

Sample output:

```json
{
  "store": "RoastOpsStore",
  "entries": [
    {
      "index": 12,
      "timestampMs": 1700000012450,
      "intent": "SubmitCheckout",
      "reducerDurationMicros": 142,
      "commands": [
        { "name": "SubmitOrder", "policy": "Drop", "status": "Executed" }
      ],
      "diff": {
        "isSubmittingOrder": "false -> true"
      }
    }
  ]
}
```

Next up: **[Tutorial 4: 3-Layer Testing Pyramid](04-testing-pyramid.md)**.
