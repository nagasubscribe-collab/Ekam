# Ekam 1.0 testing cookbook

This cookbook uses `:ekam-testing` (`StoreTestScope`, `TestClock`, `TestEkamDispatchers`, and `store.test(testScope) { ... }`). Every recipe is backed by compile-and-behavior tests in [DocumentationCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationCookbookTest.kt) and [DocumentationLifecycleCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationLifecycleCookbookTest.kt).

## 1. Test synchronous transitions and one-shot events

```kotlin
@Test
fun incrementCommitsStateAndEvent() = runTest {
  val store = createStore<CounterState, CounterAction, CounterEvent>(
    name = "counter-test",
    initialState = CounterState(),
    scope = this,
  ) {
    on<CounterAction.Increment> {
      update { copy(count = count + 1) }
      if (currentState.count == 1) emitEvent(CounterEvent.ReachedLimit)
    }
  }

  store.test(this) {
    send(CounterAction.Increment)
    assertStateEquals(CounterState(count = 1))
    assertEvents(CounterEvent.ReachedLimit)
  }
}
```

`store.test(this)` collects `store.events` automatically and calls `closeAndJoin()` in `finally`.

## 2. Test async tasks, debounce, and `onError`

```kotlin
@Test
fun asyncTaskUpdatesStateThroughSingleWriterActor() = runTest {
  val repository = FakeCounterRepository()
  val store = createStateStore<CounterState, CounterAction>(
    name = "counter-refresh-test",
    initialState = CounterState(),
    scope = this,
    runtime = EkamRuntime(
      dispatchers = TestEkamDispatchers(StandardTestDispatcher(testScheduler)),
      clock = TestClock(),
    ),
  ) {
    on<CounterAction.Refresh> {
      task(key = "counter-refresh", mode = TaskMode.Latest) {
        val loaded = repository.load()
        update { copy(count = loaded) }
      }
    }
  }

  store.send(CounterAction.Refresh)
  advanceUntilIdle()

  assertEquals(CounterState(count = 42), store.state.value)
  store.closeAndJoin()
}
```

Use `advanceTimeBy(300.milliseconds)` inside `store.test(this)` to verify `debounce` and `TaskRetryPolicy` backoff deterministically under virtual time.

## 3. Test `TaskMode` policies

| Mode | What to assert |
|---|---|
| `TaskMode.Latest` | Newer same-key task cancels prior in-flight task; cancelled task cannot overwrite state |
| `TaskMode.Drop` | Duplicate same-key task while busy is dropped |
| `TaskMode.Sequential` | Same-key tasks run strictly in FIFO order |
| `TaskMode.Concurrent` | Same-key tasks overlap in parallel |

## 4. Test child composition via `observe` + `onClose`

```kotlin
val parent = createStateStore<State, Action>(
  name = "docs-parent",
  initialState = State(),
  scope = this,
  runtime = EkamRuntime(dispatchers = TestEkamDispatchers(dispatcher)),
  onClose = { child.close() },
) {
  observe(child.state, name = "child-state") { childState ->
    update { copy(count = childState.count) }
  }
}
```

Assert that child state updates project into parent state, and `parent.closeAndJoin()` closes the owned child (`assertFalse(child.dispatch(...))`).

## 5. Recommended commands

```bash
./gradlew :ekam-core:test
./gradlew :ekam-testing:testDebugUnitTest
./gradlew :ekam-android:testDebugUnitTest
./gradlew :ekam-hilt:testDebugUnitTest
./gradlew -p samples/todo-app :app:testDebugUnitTest :app:assembleDebug
./gradlew -p samples/weather-app :app:testDebugUnitTest :app:assembleDebug
```
