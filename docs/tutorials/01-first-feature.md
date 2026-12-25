# Tutorial 1: Build Your First Ekam 1.0 Feature

Build a small task-list feature using the **Unified 6-Verb MVI DSL** (`on`, `onStart`, `observe`, `update`, `task`, `emitEvent`). The same DSL handles synchronous state updates, ephemeral UI events, and keyed asynchronous repository work.

## 1. Define plain immutable contracts (no marker interfaces)

```kotlin
data class Task(val id: String, val title: String, val done: Boolean = false)

data class TasksState(
  val tasks: List<Task> = emptyList(),
  val draft: String = "",
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
)

sealed interface TasksAction {
  data class DraftChanged(val value: String) : TasksAction
  data object AddClicked : TasksAction
  data object Refresh : TasksAction
}

sealed interface TasksEvent {
  data class ShowMessage(val text: String) : TasksEvent
}
```

## 2. Implement a Standalone Store

Keep the store in pure Kotlin (no Android or Compose imports) so it can be unit-tested directly with `StoreTestHarness`:

```kotlin
class TasksStore(
  private val repository: TasksRepository,
  private val runtime: EkamRuntime = EkamRuntime(),
) {
  fun create(scope: CoroutineScope): EkamStore<TasksState, TasksAction, TasksEvent> =
    createStore(
      name = "TasksStore",
      initialState = TasksState(),
      scope = scope,
      runtime = runtime,
    ) {
      onStart {
        update { copy(isLoading = true, errorMessage = null) }
        task(
          key = "tasks_load",
          mode = TaskMode.Latest,
          onError = { failure ->
            val msg = failure.message ?: "Unable to load tasks"
            update { copy(isLoading = false, errorMessage = msg) }
            emitEvent(TasksEvent.ShowMessage(msg))
          },
        ) {
          val loaded = repository.load()
          update { copy(tasks = loaded, isLoading = false) }
        }
      }

      on<TasksAction.DraftChanged> { action ->
        update { copy(draft = action.value) }
      }

      on<TasksAction.AddClicked> {
        val title = currentState.draft.trim()
        if (title.isBlank()) {
          emitEvent(TasksEvent.ShowMessage("Enter a task first"))
        } else {
          task(
            key = "tasks_create",
            mode = TaskMode.Sequential,
            onError = { failure ->
              emitEvent(TasksEvent.ShowMessage(failure.message ?: "Failed to add task"))
            },
          ) {
            val created = repository.create(title)
            update { copy(tasks = listOf(created) + tasks, draft = "") }
            emitEvent(TasksEvent.ShowMessage("Task added"))
          }
        }
      }

      on<TasksAction.Refresh> {
        update { copy(isLoading = true, errorMessage = null) }
        task(
          key = "tasks_load",
          mode = TaskMode.Latest,
          onError = { failure ->
            update { copy(isLoading = false, errorMessage = failure.message ?: "Refresh failed") }
          },
        ) {
          val loaded = repository.load()
          update { copy(tasks = loaded, isLoading = false) }
        }
      }
    }
}
```

Every `on<Action>` handler is synchronous and guarded by `@EkamDsl`. `update { ... }` is pure and synchronous; all repository I/O happens inside `task(...)`. Inside a task, `TaskScope.update` and `TaskScope.emitEvent` route back through the store's single-writer actor automatically—no boilerplate result-action ping-pong required.

The `title.isBlank()` check above is deliberately a small, screen-specific form guard. If task creation later acquires reusable or correctness-critical rules (workspace quotas, duplicate-title policy, authorization), extract those into a domain use case/policy and call it from the store.

## 3. Host in a Thin ViewModel and Compose Route

```kotlin
class TasksViewModel(
  tasksStore: TasksStore,
) : ViewModel() {
  private val store = tasksStore.create(viewModelScope)
  val state: StateFlow<TasksState> = store.state
  val events: Flow<TasksEvent> = store.events
  fun onAction(action: TasksAction) { store.dispatch(action) }
  override fun onCleared() { store.close(); super.onCleared() }
}

@Composable
fun TasksRoute(viewModel: TasksViewModel) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  // Keep one lifecycle-aware event collector per store.
  // CollectEvents uses repeatOnLifecycle(Lifecycle.State.STARTED).
  CollectEvents(viewModel.events) { event ->
    when (event) {
      is TasksEvent.ShowMessage -> snackbarHostState.showSnackbar(event.text)
    }
  }

  TasksScreen(
    state = state,
    onAction = viewModel::onAction,
    snackbarHostState = snackbarHostState,
  )
}
```

## 4. Close with the owner

The ViewModel (or feature owner) closes the store in `onCleared()`. Use `closeAndJoin()` when deterministic cleanup of tasks and owned child stores is required. Never create or close stores from a composable body.

## Key rules

- State is immutable; state updates happen only through `update { ... }` (synchronous and pure, guarded by `@EkamDsl`).
- I/O, suspension, debounce, and retries stay inside `task(...)`.
- `TaskScope.update` and `TaskScope.emitEvent` route back through the single-writer actor; `CancellationException` is always rethrown.
- `emitEvent(...)` is strictly for bounded, single-consumer ephemeral UI cues (snackbars, navigation, haptics); dialogs, banners, and persistent errors belong in state.
- The public store contract is `EkamStore<State, Action, Event>` (or `StateStore<State, Action>` via `createStateStore` when no events are needed).
