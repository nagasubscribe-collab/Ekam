# Ekam MVI 1.0 — LLM Feature Playbook

Use this blueprint when building a feature against the 1.0 release branch. The public authoring model is one store DSL: state, intent, effect, synchronous on<Intent> handlers, and typed runAsync tasks. Do not create public command, reducer, or effect-handler classes.

## 1. Add a feature module
~~~kotlin
plugins { id("ekam.android.feature") }
android { namespace = "com.example.feature.notes" }
~~~
Add the module to settings.gradle.kts and depend on the modules it actually uses.

## 2. Define the contract
~~~kotlin
data class NotesState(val query: String = "", val notes: List<Note> = emptyList(), val isLoading: Boolean = false) : EkamState
sealed interface NotesIntent : EkamIntent {
  data class QueryChanged(val value: String) : NotesIntent
  data class NotesLoaded(val items: List<Note>) : NotesIntent
  data class LoadFailed(val message: String) : NotesIntent
}
sealed interface NotesEffect : EkamEffect {
  data class ShowMessage(val value: String) : NotesEffect
}
~~~

Keep state immutable. Intents represent user actions and asynchronous results. Effects are transient UI actions; durable visual information belongs in state.

Do not annotate `EkamState` or `domain` models with `@Serializable` or `@Parcelize`: `StateSaver<S>` persists primitive key-value maps to `SavedStateHandle`, and any JSON/wire serialization annotations belong strictly on `data`-layer DTOs mapped into pure `domain` models (see `samples/weather-app` for a reference `domain` / `data` / `presentation` / `ui` layout).

## 3. Implement the store with the canonical DSL
~~~kotlin
fun createNotesStore(scope: CoroutineScope, repository: NotesRepository, runtime: EkamRuntime): EkamStore<NotesState, NotesIntent, NotesEffect> =
  ekamStore(name = "NotesStore", initialState = NotesState(), scope = scope, runtime = runtime) {
    on<NotesIntent.QueryChanged> { intent ->
      reduce { copy(query = intent.value, isLoading = true) }
      runAsync(key = "notes-search", policy = ConcurrencyPolicy.Latest) {
        send(NotesIntent.NotesLoaded(repository.search(intent.value)))
      }
    }
    on<NotesIntent.NotesLoaded> { result -> reduce { copy(notes = result.items, isLoading = false) } }
    on<NotesIntent.LoadFailed> { failure ->
      reduce { copy(isLoading = false) }
      effect(NotesEffect.ShowMessage(failure.message))
    }
  }
~~~

Rules:
- An on<Intent> handler is synchronous.
- Use reduce { ... } to compose state changes in one transition.
- Use effect(value) for one-shot UI behavior.
- Use runAsync(key, policy) { ... } for I/O and suspension.
- Return typed result intents with send(...).
- Add a narrow retry policy only for operations that are safe to repeat.

## 4. Collect state and effects

Collect store.state with lifecycle-aware Compose APIs. Install one lifecycle-aware collector for store.effects: the effect flow is bounded and single-consumer, so multiple collectors compete rather than receiving copies.

Do not launch untracked business work from a composable. Dispatch an intent and let the store own the task lifecycle.

## 5. Test the feature

Use deterministic test dispatchers and the coroutine test scheduler. Cover state transitions, emitted effects, task policies, cancellation, retry eligibility, failures, and queue behavior. Add a Compose robot test for important user journeys when the feature has meaningful UI behavior.

Run the focused module test, then the relevant Showcase and standalone consumer builds. Record the exact commit and CI run; do not call a snippet compile-verified until it has been compiled.

## Store lifecycle and composition

Keep feature behavior in the same progressive DSL. Register external intent streams with `source(eventSource)`, platform-neutral state persistence with `persist(port)`, child-store ownership and mappings with `child(...)`, and synchronous initialization with `onStart { ... }`. Use `StateStore<S, I, E>` when a function or repository should depend on the store contract without naming the concrete implementation. Do not create a second lightweight store API for simple screens.
