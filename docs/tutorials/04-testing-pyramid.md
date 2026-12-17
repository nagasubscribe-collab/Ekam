# Tutorial 4: Testing Ekam 1.0

Ekam 1.0 is designed to make state transitions and asynchronous work deterministic in tests. Start with fast JVM tests, then test Android integration and UI behavior at the layer where those behaviors actually exist.

## 1. Test the store with virtual time

The `:ekam-testing` module provides `StoreTestScope`, `TestClock`, and `TestEkamDispatchers`.

```kotlin
@Test
fun increment_updates_state() = runTest {
  val store = ekamStore<CounterState, CounterIntent, NoEffect>(
    name = "CounterStore",
    initialState = CounterState(),
    scope = backgroundScope,
    runtime = EkamRuntime(
      dispatchers = TestEkamDispatchers(StandardTestDispatcher(testScheduler)),
      clock = TestClock(),
    ),
  ) {
    on<CounterIntent.Increment> {
      reduce { copy(count = count + 1) }
    }
  }

  store.test(this) {
    send(CounterIntent.Increment)
    assertStateEquals(CounterState(count = 1))
    assertNoEffects()
  }
}
```

The harness collects effects, exposes state assertions, advances virtual time, and calls `closeAndJoin()` in cleanup. Use `backgroundScope` for store lifetime so the test scheduler can control it.

## 2. Test async work and task policies

Use a fake repository and test dispatchers. Assert observable outcomes rather than implementation details:

- Latest: a newer same-key task supersedes stale work.
- Drop: a duplicate same-key task is reported as dropped.
- Sequential: same-key mutations execute in FIFO order.
- Retry: failures retry only within the configured attempt and delay bounds.
- Cancellation: cancellation is not converted into a normal failure or retried.
- Result dispatch: completed I/O is not replayed if dispatching its result intent fails.

Avoid real sleeps. Advance the test scheduler and virtual clock.

## 3. Test effects and overload

The test harness captures effects and lets you assert their exact order. Also test bounded-queue behavior where relevant: queue overflow must be observable through the store's dropped counters/events. Remember that effects and runtime events are single-consumer streams, not broadcast streams.

## 4. Test lifecycle and composition

Add tests for:

- `close()` being idempotent.
- `closeAndJoin()` awaiting task and owned-child cleanup.
- Borrowed children being detached but not closed.
- Owned children being closed by their parent.
- Child attach racing with parent/child close.
- Observer and failure callback exceptions not corrupting state transitions.

Use deterministic barriers or channels to control race ordering; do not rely on timing sleeps.

## 5. Add Android and UI tests only where needed

Use Android/Robolectric tests for SavedStateHandle bridges, Hilt wiring, and Android lifecycle behavior. Use Compose UI tests for rendering and user interaction. Do not duplicate pure reducer/task tests in UI tests.

## 6. Suggested validation sequence

```bash
./gradlew :ekam-core:test
./gradlew :ekam-testing:test
./gradlew :ekam-hilt:testDebugUnitTest
./gradlew :ekam-android:testDebugUnitTest
```

Then run the sample and Showcase checks used by the repository's CI workflow. A local test pass is not a substitute for the complete required CI matrix on the exact candidate commit.
