# Ekam 1.0 testing cookbook

This cookbook turns the testing pyramid into practical recipes. It uses the actual **:ekam-testing** helpers: **StoreTestScope**, **TestClock**, **TestEkamDispatchers**, and the **store.test(testScope) { ... }** harness. The examples are backed by [DocumentationCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationCookbookTest.kt) and [DocumentationLifecycleCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationLifecycleCookbookTest.kt), which run in the **:ekam-testing:testDebugUnitTest** CI job.

> **Test the contract, not the implementation.** Assert committed state, emitted effects, repository calls, and lifecycle outcomes. Avoid asserting private coroutine/job structure. Imports and fixture declarations are abbreviated in the guide; the linked test sources are the complete compile-tested examples.

## Test setup

Use **runTest** and a store scope owned by **backgroundScope**. The test dispatcher shares the test scheduler, so delayed work and retry windows can be advanced without wall-clock sleeps.

~~~kotlin
private data class CounterState(val count: Int = 0) : EkamState

private sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
  data object Refresh : CounterIntent
  data class Refreshed(val value: Int) : CounterIntent
}

private sealed interface CounterEffect : EkamEffect {
  data object ReachedLimit : CounterEffect
}
~~~

## 1. Test a reducer transition

~~~kotlin
@Test
fun increment_commits_state_and_effect() = runTest {
  val store = ekamStore<CounterState, CounterIntent, CounterEffect>(
    name = "counter-test",
    initialState = CounterState(),
    scope = backgroundScope,
  ) {
    on<CounterIntent.Increment> {
      reduce { copy(count = count + 1) }
      if (state.count == 1) effect(CounterEffect.ReachedLimit)
    }
  }

  store.test(this) {
    send(CounterIntent.Increment)
    assertStateEquals(CounterState(count = 1))
    assertEffects(CounterEffect.ReachedLimit)
  }
}
~~~

The harness collects the effects flow for the duration of the test and calls **closeAndJoin()** during cleanup. For effect-free stores, use **ekamStore<State, Intent>(...)**; the resulting effect type is **Nothing**.

## 2. Test async work with a fake repository

Keep repository behavior deterministic. A fake can return a fixed value or use **CompletableDeferred** to let the test decide when a request completes.

~~~kotlin
private class FakeCounterRepository(var result: Int = 42) {
  var calls: Int = 0
  suspend fun load(): Int {
    calls += 1
    return result
  }
}

@Test
fun refresh_routes_repository_result_back_as_an_intent() = runTest {
  val repository = FakeCounterRepository()
  val store = ekamStore<CounterState, CounterIntent>(
    name = "counter-refresh-test",
    initialState = CounterState(),
    scope = backgroundScope,
    runtime = EkamRuntime(
      dispatchers = TestEkamDispatchers(StandardTestDispatcher(testScheduler)),
      clock = TestClock(),
    ),
  ) {
    on<CounterIntent.Refresh> {
      runAsync(key = "counter-refresh", policy = ConcurrencyPolicy.Latest) {
        send(CounterIntent.Refreshed(repository.load()))
      }
    }
    on<CounterIntent.Refreshed> { result ->
      reduce { copy(count = result.value) }
    }
  }

  store.test(this) {
    send(CounterIntent.Refresh)
    advanceUntilIdle()
    assertStateEquals(CounterState(count = 42))
  }
  assertEquals(1, repository.calls)
}
~~~

This exercises the key boundary: the handler schedules work, the task performs suspendable I/O, and the result returns through a typed intent. It does not call **reduce** from the task.

## 3. Test concurrency policies

Use controlled fakes and virtual time. Each policy answers a different product question:

| Policy | What to assert |
|---|---|
| **Latest** | A newer same-key request cancels/supersedes older work; only the accepted current result updates state. |
| **Drop** | A second same-key request while work is active is dropped and observable through the dropped-task diagnostic. |
| **Sequential** | Same-key operations start in FIFO order and do not overlap. |
| **Concurrent** | Independent tasks can overlap and each accepted result is handled. |

For **Latest**, block the first fake request, dispatch a second query, then release both requests. Assert that state reflects the newer query. Do not use arbitrary delays as race-control mechanisms; use **CompletableDeferred** gates or channels.

For **Sequential**, record start/end markers in the fake repository and assert the expected order. For **Drop**, keep the first operation suspended until after the duplicate is submitted, then assert the dropped counter/diagnostic. Configure queue capacities deliberately when testing overload.

## 4. Test retry behavior

Retry is a policy around a task failure, not a blanket retry for every exception. Test the boundaries:

1. A recoverable failure retries no more than the configured maximum.
2. A non-recoverable failure is delivered once.
3. Cancellation is never retried.
4. Delay/backoff uses the test scheduler rather than real sleeping.
5. A side effect is idempotent or protected by a server-side idempotency key before it is retried.

The executable retry test uses a virtual dispatcher, a zero-delay retry policy, and a fake that fails once before succeeding. See **retryPolicyRetriesRecoverableTaskWithinAttemptLimit** in [DocumentationLifecycleCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationLifecycleCookbookTest.kt). The public retry example and predicate are also shown in [Tutorial 2](../tutorials/02-concurrency-and-flows.md). Keep retry assertions focused on attempt count, final state/effect, and terminal failure callback. Avoid coupling tests to internal retry coroutine names.

## 5. Test cancellation

Use a task that suspends on a test-controlled gate. Start it, trigger the relevant cancellation condition (a newer same-key **Latest** task or store shutdown), and assert that the task's cancellation cleanup ran. Also assert that cancellation was not converted into a success intent or retried.

See **latestPolicyCancelsSupersededTaskAndKeepsNewestResult** in [DocumentationLifecycleCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationLifecycleCookbookTest.kt) for a barrier-controlled cancellation test. Cancellation is cooperative. A blocking call that ignores coroutine cancellation can delay shutdown; wrap blocking APIs with the appropriate cancellable integration or isolate them behind a dedicated adapter.

## 6. Test child-store ownership

Test both ownership modes and the parent/child shutdown race:

- **OWNED**: closing the parent connection closes the child.
- **BORROWED**: closing the parent connection detaches the child and leaves it running.
- A child permits one active parent connection.
- A child state mapping forwards only the intended parent intent.
- A child effect mapping explicitly maps or ignores each child effect.
- **closeAndJoin()** waits for forwarding and owned-child cleanup.

See **ownedChildProjectsStateAndClosesWithParent** in [DocumentationLifecycleCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationLifecycleCookbookTest.kt) for an executable owned-child test. Use barriers/channels to control attach/close ordering. Do not start multiple parents against the same child and then infer ownership from whichever closes first.

## 7. Test persistence

Provide a fake **StatePersistence<S>** that records restored defaults and persisted snapshots. Cover:

- Restore is applied before the store is exposed.
- A successful transition eventually schedules persistence.
- A slow persistence writer does not block the transition actor.
- Multiple rapid snapshots may be conflated; assert the final persisted snapshot rather than requiring every intermediate state.
- Persistence failure is observable and does not roll back committed state.

See **persistenceRestoresBeforeExposureAndWritesCommittedSnapshot** in [DocumentationLifecycleCookbookTest.kt](https://github.com/nagasubscribe-collab/Ekam/blob/main/ekam-testing/src/test/kotlin/com/ekam/mvi/testing/DocumentationLifecycleCookbookTest.kt) for the core persistence contract. For Android-specific behavior, add Robolectric or instrumentation coverage for **SavedStateHandle.persist(...)** in **:ekam-android**. Test schema migration, invalid-payload fallback, and the configured size limit there.

## 8. Test effects and observers

The test harness is the simplest way to assert effects in order. Keep one collector: **effects** is a bounded single-consumer stream, not a broadcast.

For cross-cutting diagnostics, test **StoreObserver** callbacks separately. Verify that a slow or throwing observer cannot corrupt state transitions, and that observer queue overflow is counted. Do not treat the runtime **events** flow as a broadcast bus.

## 9. Test Compose and Android integration at the correct layer

| Behavior | Test layer |
|---|---|
| Reducers, task policy, retry, cancellation, child ownership | JVM unit tests |
| SavedStateHandle, Android lifecycle, Hilt bindings | Robolectric / Android unit tests |
| Rendering and user interaction | Compose UI tests |
| App navigation and feature wiring | Small integration tests |

Do not duplicate pure reducer tests in Compose UI tests. UI tests should verify user-visible behavior and lifecycle collection.

## Recommended commands

~~~bash
./gradlew :ekam-core:test
./gradlew :ekam-testing:testDebugUnitTest
./gradlew :ekam-hilt:testDebugUnitTest
./gradlew :ekam-android:testDebugUnitTest
~~~

The repository CI also compiles **:verification:docs-snippets:compileKotlin** and runs architecture, sample, Showcase, Android, performance, and dependency-integrity checks. A passing JVM test alone is not a release-readiness signal.
