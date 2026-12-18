# Ekam MVI 1.0 — Anti-Patterns and Corrective Guidance

| # | Anti-pattern | Why it is unsafe | 1.0 direction |
|---:|---|---|---|
| 1 | Reintroducing a public Reducer, EffectHandler, EkamCommand, or four-generic store | Recreates the retired authoring model and splits the API | Use EkamStore<S, I, E> and ekamStore { on<Intent> { ... } } |
| 2 | Calling suspend functions or doing I/O inside on<Intent> | Blocks serialized transition processing and makes behavior harder to test | Put I/O in runAsync(key, policy) { ... } and return typed intents with send(...) |
| 3 | Mutating state collections in place | StateFlow equality and time-travel snapshots become unreliable | Use immutable data classes and read-only collection snapshots |
| 4 | Emitting navigation/snackbar flags as durable state | Recomposition or recreation can repeat transient actions | Use effect(...) for one-shot actions and state for durable UI |
| 5 | Using the wrong task policy | Stale reads, duplicate submissions, or unordered writes | Choose Latest, Drop, Sequential, or Concurrent by business semantics and key |
| 6 | Retrying every exception or retrying non-idempotent writes | Programming errors and duplicate side effects can be replayed | Use a narrow RetryPolicy.shouldRetry; retry only safe operations |
| 7 | Treating effects/events as broadcast flows | Multiple collectors compete for bounded queue items | Install one lifecycle-aware collector; use observers for independent diagnostics |
| 8 | Ignoring bounded queue results | Dispatch can fail under overload and effects/events can be dropped | Handle dispatch results and observe dropped counters/events |
| 9 | Closing child stores implicitly or from Compose recomposition | Ownership becomes unclear and cleanup can race | Use the store DSL child(...) block with explicit OWNED/BORROWED ownership; close from the owner |
| 10 | Swallowing cancellation from suspend work | Tasks continue after owner shutdown or stale work is treated as success | Propagate coroutine cancellation. Synchronous observer callback exceptions are isolated from the actor, but task/event-source cancellation must propagate |