# Tutorial 2: Kotlin Flows, Concurrency & Child Stores

Ekam MVI 1.0 uses **Kotlin Coroutines & Flows** across the entire stack while eliminating manual `Job?` cancellation bugs and God ViewModels.

---

## 1. Where Kotlin Flows Power Ekam

| Primitive | Flow Type | Purpose |
| :--- | :--- | :--- |
| `store.state` | `StateFlow<S>` | Hot, conflated UI state stream collected via `store.collectState()` (`collectAsStateWithLifecycle()`) |
| `store.effects` | `Channel(BUFFERED).receiveAsFlow()` | One-shot events delivered exactly once via `store.CollectEffects { }` (`repeatOnLifecycle(STARTED)`) |
| `EventSource<I>` | Cold `Flow<I>` | Reactive push streams (Room DB, connectivity, flags, WebSockets) with `WhileSubscribed(5_000)` |
| `EkamOnDeviceAi` | `Flow<OnDeviceStreamChunk>` | Live token-by-token streaming from Gemini Nano or local NLP |
| `EkamPlatform` ports | `StateFlow` & `Flow` | Live reactive observations for `session`, `connectivity.status`, `featureFlags.observeFlag`, `experiments.observe`, `keyValueStore.observeString` |

---

## 2. Mastering the 4 `ConcurrencyPolicy` Modes

Every `EkamCommand` declares a `concurrencyKey` and a `concurrencyPolicy`. Commands sharing the **same key** obey that policy automatically:

```mermaid
flowchart TD
    CMD["Command Emitted (concurrencyKey = K)"]
    CMD --> L["Latest<br/>Cancel running job on K, start newest<br/>(Search, Filters, AI Stream)"]
    CMD --> D["Drop<br/>Ignore incoming while K is busy<br/>(Checkout, Submit, LoadNextPage)"]
    CMD --> S["Sequential<br/>Strict FIFO queue on K<br/>(Cart +/- Qty, Ordered Mutations)"]
    CMD --> C["Concurrent<br/>Run immediately in parallel<br/>(Independent Reads, Telemetry)"]
```

```kotlin
sealed interface CheckoutCommand : EkamCommand {
  // Rapid typing cancels old requests automatically
  data class Search(val query: String) : CheckoutCommand {
    override val concurrencyKey = "search"
    override val concurrencyPolicy = ConcurrencyPolicy.Latest
  }

  // Double-tapping "Pay Now" is dropped safely while in-flight
  data class SubmitPayment(val cartId: String) : CheckoutCommand {
    override val concurrencyKey = "submit_payment"
    override val concurrencyPolicy = ConcurrencyPolicy.Drop
  }

  // Rapid + / + / - quantity taps execute in exact FIFO order
  data class UpdateQty(val itemId: String, val delta: Int) : CheckoutCommand {
    override val concurrencyKey = "cart_qty"
    override val concurrencyPolicy = ConcurrencyPolicy.Sequential
  }

  // Exponential backoff retry for transient network glitches
  data class SyncReceipt(val orderId: String) : CheckoutCommand {
    override val concurrencyKey = "sync_receipt"
    override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
    override val retryPolicy = RetryPolicy(
      maxAttempts = 3,
      initialDelayMs = 250L,
      backoffMultiplier = 2.0,
      shouldRetry = { it !is IllegalArgumentException },
    )
  }
}
```

**Concurrency guarantees and boundaries**

- **Latest:** the previous command coroutine is cancelled before the newest command is launched. Cancellation reaches the `EffectHandler`; the underlying HTTP/database operation stops only if its client adapter is cancellation-aware. Do not wrap cancellable calls in `NonCancellable`.
- **Sequential:** commands sharing a key run one at a time in the order their transitions are processed. The queue is in-memory, not durable; closing the store cancels the active worker and discards pending commands.
- **Drop:** a command received while the key is busy is rejected immediately and is never queued.
- **Concurrent:** commands are independent and may finish in any order.
- **All policies:** store closure cancels in-flight command coroutines. An external side effect may still complete if its underlying API ignores cancellation.

Cancellation and drop outcomes are recorded in the **Inspector** timeline and AI Trace JSON.

---

## 3. Subscribing to Push Streams with `EventSource` (`WhileSubscribed`)

Need your store to react automatically whenever connectivity, a Room table, a feature flag, or an A/B experiment changes? Pass an `EventSource<Intent>` when constructing the store:

```kotlin
val connectivitySource = eventSource(
  name = "ConnectivitySource",
  mode = SubscriptionMode.WhileSubscribed(stopTimeoutMs = 5_000L), // Battery-safe!
) {
  platform.connectivity.status.map { status ->
    MyContract.Intent.ConnectivityChanged(isOnline = status is ConnectivityStatus.Online)
  }
}

val experimentSource = eventSource(
  name = "CheckoutCtaExperimentSource",
  mode = SubscriptionMode.WhileSubscribed(stopTimeoutMs = 5_000L),
) {
  platform.experiments.observe(CheckoutExperiment).map { assignment ->
    MyContract.Intent.CtaVariantUpdated(assignment.variant)
  }
}
```

Pass them into `EkamViewModel(..., eventSources = listOf(connectivitySource, experimentSource))`:
- When the app goes to the background and Compose stops collecting `store.state`, `WhileSubscribed(5_000L)` cleanly pauses upstream collection after 5 seconds.
- When the user returns to the screen, collection resumes automatically with zero leaks.

---

## 4. Composing Child Stores (`connectChild`)

Avoid monolithic 1,000-line ViewModels by composing reusable child stores (like `FilterChildStore`, `createAppUpdateChildStore`, or `createOnDeviceAiChildStore`) into a parent store:

```kotlin
val updateChild = createAppUpdateChildStore(
  updater = platform.appUpdater,
  scope = viewModelScope,
)

// Forward child state & effects cleanly into the parent store as typed Intents
parentStore.connectChild(
  child = updateChild,
  mapStateToParentIntent = { updateState ->
    ParentContract.Intent.AppUpdateStateChanged(updateState)
  },
  mapEffectToParentIntent = { effect ->
    when (effect) {
      is AppUpdateContract.Effect.UpdateInstalled ->
        ParentContract.Intent.ShowUpdateInstalledBanner(effect.versionName)
    }
  },
)
```

When `parentStore.close()` runs (e.g. in `ViewModel.onCleared()`), all connected child subscriptions are cleaned up automatically.

Next up: **[Tutorial 3: Process Death, StrictMode & Time-Travel](03-process-death-and-debugging.md)**.
