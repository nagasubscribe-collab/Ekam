# Ekam MVI 1.0 — AI Anti-Patterns and Corrective Guidance

Verify each recommendation against current source and accepted ADRs.

| # | Anti-pattern | Why unsafe/incorrect | Current direction |
|---:|---|---|---|
| 1 | Public `Reducer`, `EffectHandler`, `EkamCommand`, or four-generic store | Recreates superseded authoring model | Use `EkamStore<S, I, E>` / `StateStore<S, I, E>` and canonical DSL |
| 2 | I/O/suspension inside `on<Intent>` | Blocks serialized transition processing | Use tracked `runAsync(key, policy)`; return typed intents with `send(...)` |
| 3 | Multiple independent commits for one matched intent | Exposes intermediate state | Compose one logical transition in `reduce { ... }` |
| 4 | Mutating state collections | Breaks immutable snapshots/equality | Use immutable state and read-only collection snapshots |
| 5 | Navigation/snackbar as persistent Boolean flags | Recomposition can replay transient actions | Use `effect(...)` for one-shot behavior |
| 6 | Missing/unstable task key or arbitrary policy | Unrelated cancellation, stale results, unordered writes | Stable semantic key and explicit `Latest`, `Sequential`, `Drop`, or `Concurrent` |
| 7 | Retrying every exception/non-idempotent write | Replays bugs or duplicate side effects | Narrow retry predicate; retry only safe operations; distinguish task/source retry |
| 8 | Treating `dispatch` and `send` as equivalent | Queue acceptance is not processing acknowledgement | `dispatch` reports bounded acceptance; `send` waits for transition commit/failure. Neither waits for effects/tasks |
| 9 | Treating `EkamStore.events` as broadcast | Collectors compete for bounded items | One lifecycle-aware collector; use `StoreObserver` for independent diagnostic fan-out |
| 10 | Running observer callbacks on actor | Can stall/corrupt serialized processing | Transition/task/persistence observer notifications use bounded async worker; lifecycle callbacks are synchronous/isolated |
| 11 | Treating diagnostics as durable business events | Bounded queues can drop under saturation | Model business events in state or app-owned durable stream; inspect diagnostic drop accounting |
| 12 | Swallowing cancellation | Stale work continues after supersession/shutdown | Propagate coroutine cancellation; isolate ordinary callback exceptions, not fatal JVM errors |
| 13 | Implicit/multiple child ownership | Ambiguous lifecycle and leaks/races | One active parent; explicit mapping and `OWNED` / `BORROWED` |
| 14 | Android `SavedStateHandle` in core | Couples core to Android | Core `StatePersistence<S>`; adapter in `:ekam-android` |
| 15 | Mandatory tooling/time travel in core | Couples app runtime to dev tooling | Keep `:ekam-tooling` opt-in; time travel changes inspector projection, not live state |
| 16 | LLM SDK/source crawler/file writer in core or AI API | Breaks provider neutrality/privacy | AI API supplies contracts/orchestration; host owns context, redaction, providers, validation, approved application |
| 17 | Treating consent as redaction | Secrets can still leak | Redact before request construction; separate explicit consent for external source and raw/redacted trace upload |
| 18 | Treating model output as applied/validated | Can contain invalid APIs or unsafe paths | Review safe relative-path artifacts; require host compile and tests before applying/claiming validation |
| 19 | Reusing prompts for unknown Ekam version | Stale prompt can hallucinate removed APIs | Check `EkamAiPromptCatalog.SUPPORTED_FRAMEWORK_VERSION`; no silent fallback |
| 20 | Claiming evaluation passed because fixtures exist | Inputs are not model performance evidence | Record model/version, date, candidate SHA, raw output, reviewer, rationale |
| 21 | Putting reusable business policy in a feature store | Rules drift across screens/entry points and become hard to test independently | Move authoritative policy/calculation/workflow to domain code; let the store orchestrate and map outcomes |
| 22 | Creating a use case for every trivial operation | Adds indirection without a meaningful domain boundary | Extract only meaningful, reusable, independently testable, or correctness-critical business behavior |
