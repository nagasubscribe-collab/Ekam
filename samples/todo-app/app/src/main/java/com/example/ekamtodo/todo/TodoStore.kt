package com.example.ekamtodo.todo

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ekam.mvi.android.persist
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.HandlerScope
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.createStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Standalone Todo store factory using Ekam's 6-verb MVI DSL.
 *
 * Pure JVM, directly unit-testable with `runTest`, and hosted by a thin [TodoViewModel] on Android.
 */
class TodoStore(
  private val repository: TodoRepository,
  private val dispatchers: EkamDispatchers = DefaultEkamDispatchers,
) {
  fun create(
    scope: CoroutineScope,
    persistence: StatePersistence<TodoState>? = null,
    loadOnStart: Boolean = false,
  ): EkamStore<TodoState, TodoAction, TodoEvent> = createStore(
    name = "TodoStore",
    initialState = TodoState(),
    scope = scope,
    runtime = EkamRuntime(dispatchers = dispatchers, clock = SystemEkamClock),
    persistence = persistence,
  ) {
    if (loadOnStart) {
      onStart { loadTodos() }
    }

    on<TodoAction.Load> { loadTodos() }

    on<TodoAction.DraftChanged> { action ->
      update { copy(draft = action.text) }
    }

    on<TodoAction.AddTodo> {
      val title = currentState.draft.trim()
      if (title.isEmpty()) {
        emitEvent(TodoEvent.ShowMessage("Enter a task first"))
      } else {
        update { copy(pendingMutations = pendingMutations + 1, errorMessage = null) }
        task(
          key = "todo_mutations",
          mode = TaskMode.Sequential,
          onError = { failure ->
            val message = failure.message ?: "Unable to add task"
            update {
              copy(
                pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
                errorMessage = message,
              )
            }
            emitEvent(TodoEvent.ShowMessage(message))
          },
        ) {
          val created = repository.createTodo(title)
          update {
            copy(
              items = listOf(created) + items,
              draft = "",
              pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
            )
          }
          emitEvent(TodoEvent.ShowMessage("Added \"${created.title}\""))
        }
      }
    }

    on<TodoAction.ToggleTodo> { action ->
      val todo = currentState.items.firstOrNull { it.id == action.id }
      if (todo != null) {
        val updated = todo.copy(done = !todo.done)
        update { copy(pendingMutations = pendingMutations + 1, errorMessage = null) }
        task(
          key = "todo_mutations",
          mode = TaskMode.Sequential,
          onError = { failure ->
            val message = failure.message ?: "Unable to update task"
            update {
              copy(
                pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
                errorMessage = message,
              )
            }
            emitEvent(TodoEvent.ShowMessage(message))
          },
        ) {
          repository.updateTodo(updated)
          update {
            copy(
              items = items.map { if (it.id == updated.id) updated else it },
              pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
            )
          }
        }
      }
    }

    on<TodoAction.DeleteTodo> { action ->
      if (currentState.items.any { it.id == action.id }) {
        update { copy(pendingMutations = pendingMutations + 1, errorMessage = null) }
        task(
          key = "todo_mutations",
          mode = TaskMode.Sequential,
          onError = { failure ->
            val message = failure.message ?: "Unable to delete task"
            update {
              copy(
                pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
                errorMessage = message,
              )
            }
            emitEvent(TodoEvent.ShowMessage(message))
          },
        ) {
          repository.deleteTodo(action.id)
          update {
            copy(
              items = items.filterNot { it.id == action.id },
              pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
            )
          }
          emitEvent(TodoEvent.ShowMessage("Task deleted"))
        }
      }
    }

    on<TodoAction.SelectFilter> { action ->
      update { copy(filter = action.filter) }
    }
  }

  private fun HandlerScope<TodoState, TodoAction, TodoEvent>.loadTodos() {
    update { copy(isLoading = true, errorMessage = null) }
    task(
      key = "todo_load",
      mode = TaskMode.Latest,
      onError = { failure ->
        val message = failure.message ?: "Unable to load tasks"
        update { copy(isLoading = false, errorMessage = message) }
        emitEvent(TodoEvent.ShowMessage(message))
      },
    ) {
      val items = repository.getTodos()
      update { copy(items = items, isLoading = false, errorMessage = null) }
    }
  }
}

/** Thin Android ViewModel host owning [viewModelScope], SavedStateHandle persistence, and store cleanup. */
class TodoViewModel(
  todoStore: TodoStore,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  private val store = todoStore.create(
    scope = viewModelScope,
    persistence = savedStateHandle.persist(
      saver = TodoStateSaver,
      dispatcher = DefaultEkamDispatchers.main,
    ),
    loadOnStart = true,
  )

  val state: StateFlow<TodoState> = store.state
  val events: Flow<TodoEvent> = store.events

  fun onAction(action: TodoAction) {
    store.dispatch(action)
  }

  override fun onCleared() {
    store.close()
    super.onCleared()
  }
}
