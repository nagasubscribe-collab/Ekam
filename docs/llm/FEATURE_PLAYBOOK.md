# Ekam MVI 1.0 — AI Feature Engineering Playbook

Use when generating or reviewing a feature against current Ekam 1.0 source. This is guidance, not API authority: verify every signature against the checked-out declarations and compile examples in the target module.

## 1. Inspect the project
Read `AGENTS.md` and the relevant skill; check exact commit, Gradle module graph, accepted ADRs (`ADR-013`, `ADR-014`), public declarations, and existing consumer patterns. Keep repositories, network clients, vendor SDKs, credentials, and data access in the application layer. Put authoritative business policies, calculations, eligibility, and cross-entry-point workflows in domain code/use cases. Stores orchestrate these operations and map outcomes to feature state; they are not the default home for reusable business rules.

## 2. Place business logic deliberately

Use this split before generating files:
- Put business policies, calculations, eligibility, and workflows that must be consistent across screens, APIs, or background jobs in domain code (a use case or domain policy).
- Keep remote/local access, persistence, caching, SDK calls, and DTO/entity mapping in repository/data implementations.
- Keep the Ekam store focused on feature orchestration: action handling, tracked `task(...)` calls, `observe(...)` streams, loading/error state, and mapping outcomes into state and ephemeral events.
- Keep rendering and presentation-only behavior in UI.

A local interaction guard such as refusing a blank search field may remain in the store. Do not create a use-case class for every trivial operation; extract business behavior when it is meaningful, reused, independently testable, or correctness-critical.

## 3. Define plain immutable contracts (no marker interfaces)
Define a plain immutable `data class <Feature>State`, `sealed interface <Feature>Action`, and optional `sealed interface <Feature>Event`. Do not add marker interfaces. Durable information (dialogs, banners, validation errors, loading state) belongs in state; transient snackbars, navigation, and haptics belong in events. Avoid mutable collections and replayable Boolean flags.

## 4. Implement with the Unified 6-Verb MVI DSL (`@EkamDsl`)
Use `createStore<S, A, E>(...)` or event-free `createStateStore<S, A>(...)` returning `StateStore<S, A>`. Do not invent a public command generic, marker interfaces, `SimpleEkamStore`, `EffectHandler`, or `EkamViewModel`.

- `on<ConcreteAction> { action -> ... }`: synchronous and pure; exact concrete class matching (abstract/interface types and duplicate handlers fail fast at build time naming the store).
- `onStart { ... }`: runs once on store start (after synchronous state restore); kick off initial `task(...)` loads here.
- `observe(flow, name, mode, retry, onError) { value -> ... }`: collects continuous flows tied to store scope (`AlwaysActive` / `WhileSubscribed`), routing emissions and `onError` through the single-writer actor.
- `update { copy(...) }`: pure synchronous state mutation guarded by `@EkamDsl`.
- `task(key, mode, debounce, retry, onError) { ... }`: keyed async work (`TaskMode.Latest`, `Sequential`, `Drop`, `Concurrent`) with optional virtual-time `debounce`, `TaskRetryPolicy`, and actor-serialized `onError`. `TaskScope.update` and `TaskScope.emitEvent` route back through the single-writer actor; `CancellationException` always propagates.
- `emitEvent(event)`: bounded single-consumer ephemeral UI cue.

## 5. Store semantics
- `dispatch(action)` returns `Boolean` immediately for bounded queue acceptance, not processing.
- `send(action)` suspends until synchronous handler commit/failure. Neither waits for async `task(...)` work or UI event collection.
- `EkamStore.events: Flow<E>` is bounded single-consumer for UI cues; `EkamStore.diagnostics: Flow<StoreEvent>` is a separate bounded single-consumer runtime diagnostic stream.
- `StoreObserver` provides ordered bounded asynchronous diagnostic fan-out; lifecycle callbacks are synchronous. Diagnostics are not durable business events.
- Tooling protocol envelopes differ from runtime event objects.

## 6. Android hosting, Compose, and composition
- Standardize on **Standalone Store + Thin ViewModel**: a pure-JVM `@Inject`-able store factory (`fun create(scope: CoroutineScope)`) hosted by a ~15-line `ViewModel` owning `viewModelScope`, wiring `savedStateHandle.persist(...)`, exposing `state` & `events`, forwarding `onAction`, and calling `store.close()` in `onCleared()`.
- In Compose routes, use `collectAsStateWithLifecycle()` for `state` and one `CollectEvents(viewModel.events)` collector for `events`. Never construct stores in composables.
- Compose child stores natively via `observe(child.state)`, `observe(child.events)`, and `onClose = { child.close() }` (owned) or omitting `child.close()` (borrowed).

## 7. Testing
Use `:ekam-testing` (`store.test(this)`), `TestClock`, and `TestEkamDispatchers(StandardTestDispatcher(testScheduler))`. Cover state updates, events, `TaskMode` (`Latest` ghost-write protection, `Drop` admission recovery, `Sequential` FIFO, `Concurrent`), virtual-time `debounce`, retries, `CancellationException` propagation, `observe` lifecycle and backpressure `onError`, build-time abstract/duplicate rejection, persistence, and `closeAndJoin()`.

## 8. AI privacy and generated changes
Select minimum task-relevant context. Redact credentials, tokens, personal data, and sensitive trace fields before request construction. Obtain explicit consent for external project-source or runtime-trace upload; redacted traces still require trace consent. Treat artifacts as proposals and require review plus host compiler/test validation before applying. Never claim validation unless compilation and tests were both attempted with no errors.
