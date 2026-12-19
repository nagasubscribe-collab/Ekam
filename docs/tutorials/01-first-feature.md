# Tutorial 1: Build Your First Ekam 1.0 Feature

Build a small task-list feature using the canonical 1.0 store. The same DSL handles synchronous state changes, UI effects, and asynchronous repository work.

## 1. Define immutable contracts

```kotlin
data class Task(val id: String, val title: String, val done: Boolean = false)

data class TasksState(
  val tasks: List<Task> = emptyList(),
  val draft: String = "",
  val isLoading: Boolean = false,
) : EkamState

sealed interface TasksIntent : EkamIntent {
  data class DraftChanged(val value: String) : TasksIntent
  data object AddClicked : TasksIntent
  data object Load : TasksIntent
  data class Loaded(val tasks: List<Task>) : TasksIntent
  data class Added(val task: Task) : TasksIntent
}

sealed interface TasksEffect : EkamEffect {
  data class ShowMessage(val text: String) : TasksEffect
}
```

## 2. Implement the store

```kotlin
fun createTasksStore(
  scope: CoroutineScope,
  repository: TasksRepository,
): EkamStore<TasksState, TasksIntent, TasksEffect> =
  ekamStore(
    name = "TasksStore",
    initialState = TasksState(),
    scope = scope,
  ) {
    on<TasksIntent.DraftChanged> { intent ->
      reduce { copy(draft = intent.value) }
    }

    on<TasksIntent.AddClicked> {
      val title = state.draft.trim()
      if (title.isBlank()) {
        effect(TasksEffect.ShowMessage("Enter a task first"))
      } else {
        runAsync(key = "tasks_create", policy = ConcurrencyPolicy.Sequential) {
          val created = repository.create(title)
          send(TasksIntent.Added(created))
        }
      }
    }

    on<TasksIntent.Added> { result ->
      reduce { copy(tasks = listOf(result.task) + tasks, draft = "") }
      effect(TasksEffect.ShowMessage("Task added"))
    }

    on<TasksIntent.Load> {
      reduce { copy(isLoading = true) }
      runAsync(key = "tasks_load", policy = ConcurrencyPolicy.Latest) {
        send(TasksIntent.Loaded(repository.load()))
      }
    }

    on<TasksIntent.Loaded> { result ->
      reduce { copy(tasks = result.tasks, isLoading = false) }
    }
  }
```

The handler is synchronous. It may read the current immutable state and compose one transition with `reduce` and `effect`. All repository I/O happens in `runAsync`. The task returns a typed result intent with `send`, which re-enters the serialized store actor.

The `title.isBlank()` check above is deliberately a small, screen-specific form guard: it prevents an empty draft from starting a request. It is not an example of a general business rule. If task creation later has rules such as workspace quotas, duplicate-title policy, authorization, or cross-feature validation, put those rules in a domain use case/service and test them independently. The store should call that operation and translate its outcome into state/effects; it should not own the policy.

In a real feature, model repository failures as explicit result intents and decide which failures are retryable. Do not retry non-idempotent writes without an idempotency strategy.

## 3. Collect state and effects

In Compose, collect the state as lifecycle-aware UI state:

```kotlin
@Composable
fun TasksScreen(store: EkamStore<TasksState, TasksIntent, TasksEffect>) {
  val state by store.state.collectAsStateWithLifecycle()

  // Keep one lifecycle-aware effect collector for this store.
  // Effects are single-consumer: multiple collectors compete, they do not receive copies.
  val lifecycleOwner = LocalLifecycleOwner.current
  LaunchedEffect(store, lifecycleOwner) {
    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      store.effects.collect { effect ->
        when (effect) {
          is TasksEffect.ShowMessage -> showSnackbar(effect.text)
        }
      }
    }
  }

  // Render from state and dispatch typed intents from UI callbacks.
}
```

The snippet shows the collection boundary; adapt snackbar presentation to the host app's scaffold and state-hoisting conventions. Keep one collector per store for one-shot effects.

## 4. Close with the owner

A ViewModel or feature owner should close the store when its lifecycle ends. Use `closeAndJoin()` when deterministic cleanup of tasks and owned child stores is required. Do not close stores from a composable body or recomposition callback.

## Key rules

- State is immutable; state updates happen only through `reduce`.
- I/O and suspension stay inside `runAsync`.
- Every async result returns as a typed intent.
- Effects are transient, bounded, and single-consumer.
- The public store type is `EkamStore<State, Intent, Effect>`; there is no command generic.
