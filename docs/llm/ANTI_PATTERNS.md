# Ekam MVI 1.0 — AI Anti-Patterns and Corrective Guidance

Verify each recommendation against current source and accepted ADRs (`ADR-013`, `ADR-014`).

| # | Anti-pattern | Why unsafe/incorrect | Current direction |
|---:|---|---|---|
| 1 | Marker interfaces, `SimpleEkamStore`, `EffectHandler`, `EkamViewModel`, or a 4-generic store | Recreates superseded prototype APIs removed in 1.0 | Use `createStore<S, A, E>` / `createStateStore<S, A>` (`StateStore<S, A>`), plain data classes/sealed types, and Standalone Store + Thin `ViewModel` |
| 2 | I/O or suspension inside `on<Action>` or `update { ... }` | Blocks the single-writer actor; `@EkamDsl` rejects side effects inside `update` | Put all I/O, suspension, `debounce`, and retries inside `task(key, mode, ...) { ... }` |
| 3 | Registering an abstract/interface type or duplicate `on<T>` | Ambiguous dispatch; rejected at build time | Register exact concrete action subtypes once per store |
| 4 | Mutating collections in state | Breaks immutable snapshots and equality | Use immutable data classes and read-only collection snapshots |
| 5 | Navigation/snackbar as persistent Boolean flags (or dialogs/banners as events) | Flags replay on recomposition; ephemeral events drop persistent prompts | Use `emitEvent(...)` for snackbars/navigation/haptics; keep dialogs/banners/errors in state |
| 6 | Missing/unstable task key or wrong `TaskMode` | Unrelated cancellation, stale results, or duplicate writes | Use a stable semantic key and explicit `TaskMode.Latest`, `Sequential`, `Drop`, or `Concurrent` |
| 7 | Retrying every exception or non-idempotent writes | Replays bugs or duplicates side effects | Narrow `TaskRetryPolicy.shouldRetry`; keep `TaskRetryPolicy` and `ObserveRetryPolicy` separate |
| 8 | Treating `dispatch` and `send` as equivalent | Queue acceptance is not commit acknowledgement | `dispatch` returns `Boolean` for bounded acceptance; `send` suspends until synchronous commit/failure |
| 9 | Treating `store.events` or `store.diagnostics` as broadcast | Multiple collectors compete for bounded items | Use one `CollectEvents` collector for UI events; use `StoreObserver` for independent diagnostic fan-out |
| 10 | Running observer callbacks on the store actor | Stalls serialized transitions | Transition/task/observe/persistence callbacks run on a bounded async queue; lifecycle callbacks are synchronous and isolated |
| 11 | Treating diagnostics as durable business events | Bounded queues drop under saturation | Model durable business events in state or an app-owned stream; monitor dropped counters |
| 12 | Swallowing `CancellationException` | Breaks `Latest` supersession and clean shutdown | Always rethrow `CancellationException`; never retry or route it to `onError` |
| 13 | Implicit child-store ownership or legacy connection wrappers | Ambiguous lifecycle and leaks | Compose natively via `observe(child.state)`, `observe(child.events)`, and explicit `onClose = { child.close() }` for owned children |
| 14 | Creating a store inside a `@Composable` | Duplicate stores and leaked coroutines on recomposition | Construct in a Standalone Store hosted by a thin `ViewModel` (enforced by `:ekam-lint`) |
| 15 | Android `SavedStateHandle` in `:ekam-core` | Couples core to Android | Use platform-neutral `StatePersistence<S>` / `StateSaver<S>` in core; `SavedStateHandle.persist(...)` in `:ekam-android` |
| 16 | Mandatory tooling/time travel in `:ekam-core` | Couples app runtime to dev tooling | Keep `:ekam-tooling` opt-in; time travel changes inspector projection, never live state |
| 17 | LLM SDK/source crawler/file writer in core or `:ekam-ai-api` | Breaks provider neutrality and privacy | `:ekam-ai-api` provides contracts/orchestration; host owns redaction, providers, validation, and approved file writes |
| 18 | Treating consent as redaction | Secrets can still leak | Redact before request construction; require explicit consent for external source and raw/redacted traces |
| 19 | Treating model output as applied/validated | Can contain invalid APIs or unsafe paths | Review safe relative-path artifacts; require host compile and tests before claiming validation |
| 20 | Reusing prompts for unknown Ekam version | Stale prompts hallucinate removed APIs | Check `EkamAiPromptCatalog.SUPPORTED_FRAMEWORK_VERSION` (template rev 3); no silent fallback |
| 21 | Putting reusable business policy in a feature store | Rules drift across screens and are harder to test independently | Move authoritative policy/calculation/workflow to domain code; let the store orchestrate and map outcomes |
| 22 | Creating a use case for every trivial operation | Adds indirection without a real domain boundary | Keep simple screen-local guards in the store; extract only meaningful, reusable, or correctness-critical rules |
