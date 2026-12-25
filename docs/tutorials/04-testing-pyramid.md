# Tutorial 4: Testing Ekam 1.0

Ekam 1.0 is designed to make state transitions, debouncing, retries, and asynchronous work deterministic in tests. Start with fast JVM tests against your standalone store, then add Android/UI tests only at the layers where Android or Compose behavior actually lives.

## 1. Test the store with virtual time

The `:ekam-testing` module provides `store.test(this)` (`StoreTestHarness`), `TestClock`, and `TestEkamDispatchers`:

```kotlin
@Test
fun increment_updates_state() = runTest {
  val store = createStateStore<CounterState, CounterAction>(
    name = "CounterStore",
    initialState = CounterState(),
    scope = backgroundScope,
    runtime = EkamRuntime(
      dispatchers = TestEkamDispatchers(StandardTestDispatcher(testScheduler)),
      clock = TestClock(),
    ),
  ) {
    on<CounterAction.Increment> {
      update { copy(count = count + 1) }
    }
  }

  store.test(this) {
    send(CounterAction.Increment)
    assertStateEquals(CounterState(count = 1))
    assertNoEvents()
  }
}
```

The harness collects `store.events`, exposes state and event assertions, advances virtual time (`advanceTimeBy`, `advanceUntilIdle`), and calls `closeAndJoin()` automatically in cleanup. Pass `backgroundScope` so `runTest` manages store lifetime cleanly.

## 2. Test async work, debounce, and `TaskMode` policies

Inject fake repositories and `TestEkamDispatchers(StandardTestDispatcher(testScheduler))`. Assert observable outcomes deterministically without real sleeps:

- **`Latest`:** a newer same-key task cancels stale work and prevents superseded `update`/`emitEvent`/`onError` ghost writes.
- **`Drop`:** a duplicate same-key task is dropped while active, and `onError` releases admission so recovery tasks under the same key can run.
- **`Sequential`:** same-key tasks execute in strict FIFO order.
- **`debounce`:** verify with `advanceTimeBy(...)` that intermediate queries do not trigger repository calls.
- **`TaskRetryPolicy`:** verify failures retry only within configured attempt and delay bounds.
- **Cancellation:** verify `CancellationException` is never caught by `onError` or retried.
- **`observe(...)`:** test `AlwaysActive`, `WhileSubscribed`, `ObserveRetryPolicy`, and `onError` delivery under backpressure.

## 3. Test UI events and overload

`StoreTestHarness` captures `store.events` and verifies exact ordering (`assertEvents(...)`, `assertNoEvents()`). Also test bounded-queue behavior where relevant: overflow increments `droppedEventCount` / `droppedDiagnosticCount` / `droppedObserverNotificationCount` and emits diagnostic events. Remember that `store.events` and `store.diagnostics` are single-consumer streams, not broadcast streams.

## 4. Test lifecycle and child composition

Add tests for:

- `close()` idempotency and `closeAndJoin()` awaiting task, persistence, observer, and `onClose` cleanup.
- Owned child stores closing via `onClose = { child.close() }`, and borrowed children staying active after parent close.
- Observing `child.state` and `child.events` through the parent's single-writer actor.
- Observer and handler failure isolation.
- Build-time rejection of abstract/interface `on<T>` and duplicate `on<T>` registrations.

Use deterministic `CompletableDeferred` barriers or channels rather than wall-clock sleeps.

## 5. Add Android and UI tests only where needed

Use Android/Robolectric tests for `SavedStateHandle.persist(...)`, Hilt wiring, and `CollectEvents` lifecycle behavior. Use Compose UI / BDD Robot tests (`EkamComposeRobot`) for rendering and user interaction. Do not duplicate pure store logic tests in UI tests.

## 6. Suggested validation sequence

```bash
./gradlew :ekam-core:test
./gradlew :ekam-testing:testDebugUnitTest
./gradlew :ekam-android:testDebugUnitTest
./gradlew :ekam-platform:testDebugUnitTest
./gradlew :ekam-hilt:testDebugUnitTest
```

Then run the sample and Showcase checks used by the repository's CI workflow. A local test pass is not a substitute for the complete required CI matrix on the exact candidate commit.
