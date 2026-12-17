package com.example.ekamtodo.todo

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.EkamViewModel
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.ekamStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope

private fun EkamStoreBuilder<TodoState, TodoIntent, TodoEffect>.todoHandlers(
  repository: TodoRepository,
) {
  on<TodoIntent.Load> {
    reduce { copy(isLoading = true, errorMessage = null) }
    runAsync(key = "todo_load", policy = ConcurrencyPolicy.Latest) {
      try {
        send(TodoIntent.Loaded(repository.getTodos()))
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        send(TodoIntent.OperationFailed(TodoRepositoryOperation.LOAD, failure.message ?: "Unable to load tasks"))
      }
    }
  }

  on<TodoIntent.DraftChanged> { intent -> reduce { copy(draft = intent.text) } }

  on<TodoIntent.AddTodo> {
    val title = state.draft.trim()
    if (title.isEmpty()) {
      effect(TodoEffect.ShowMessage("Enter a task first"))
    } else {
      reduce { copy(pendingMutations = pendingMutations + 1, errorMessage = null) }
      runAsync(key = "todo_mutations", policy = ConcurrencyPolicy.Sequential) {
        try {
          send(TodoIntent.Created(repository.createTodo(title)))
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          send(TodoIntent.OperationFailed(TodoRepositoryOperation.CREATE, failure.message ?: "Unable to add task"))
        }
      }
    }
  }

  on<TodoIntent.ToggleTodo> { intent ->
    val todo = state.items.firstOrNull { it.id == intent.id }
    if (todo != null) {
      val updated = todo.copy(done = !todo.done)
      reduce { copy(pendingMutations = pendingMutations + 1, errorMessage = null) }
      runAsync(key = "todo_mutations", policy = ConcurrencyPolicy.Sequential) {
        try {
          repository.updateTodo(updated)
          send(TodoIntent.Updated(updated))
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          send(TodoIntent.OperationFailed(TodoRepositoryOperation.UPDATE, failure.message ?: "Unable to update task"))
        }
      }
    }
  }

  on<TodoIntent.DeleteTodo> { intent ->
    if (state.items.any { it.id == intent.id }) {
      reduce { copy(pendingMutations = pendingMutations + 1, errorMessage = null) }
      runAsync(key = "todo_mutations", policy = ConcurrencyPolicy.Sequential) {
        try {
          repository.deleteTodo(intent.id)
          send(TodoIntent.Deleted(intent.id))
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          send(TodoIntent.OperationFailed(TodoRepositoryOperation.DELETE, failure.message ?: "Unable to delete task"))
        }
      }
    }
  }

  on<TodoIntent.Loaded> { result ->
    reduce { copy(items = result.items, isLoading = false, errorMessage = null) }
  }

  on<TodoIntent.Created> { result ->
    reduce {
      copy(
        items = listOf(result.todo) + items,
        draft = "",
        pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
      )
    }
    effect(TodoEffect.ShowMessage("Added \"" + result.todo.title + "\""))
  }

  on<TodoIntent.Updated> { result ->
    reduce {
      copy(
        items = items.map { if (it.id == result.todo.id) result.todo else it },
        pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
      )
    }
  }

  on<TodoIntent.Deleted> { result ->
    reduce {
      copy(
        items = items.filterNot { it.id == result.id },
        pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
      )
    }
    effect(TodoEffect.ShowMessage("Task deleted"))
  }

  on<TodoIntent.OperationFailed> { failure ->
    reduce {
      copy(
        pendingMutations = (pendingMutations - 1).coerceAtLeast(0),
        isLoading = if (failure.operation == TodoRepositoryOperation.LOAD) false else isLoading,
        errorMessage = failure.message,
      )
    }
    effect(TodoEffect.ShowMessage(failure.message))
  }

  on<TodoIntent.SelectFilter> { intent -> reduce { copy(filter = intent.filter) } }
}

fun createTodoStore(
  parentScope: CoroutineScope,
  repository: TodoRepository,
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
): EkamStore<TodoState, TodoIntent, TodoEffect> = ekamStore<TodoState, TodoIntent, TodoEffect>(
  name = "TodoStore",
  initialState = TodoState(),
  scope = parentScope,
  runtime = EkamRuntime(dispatchers = dispatchers, clock = SystemEkamClock),
) {
  todoHandlers(repository)
}

class TodoViewModel(
  repository: TodoRepository,
  savedStateHandle: SavedStateHandle,
) : EkamViewModel<TodoState, TodoIntent, TodoEffect>(
  storeName = "TodoStore",
  defaultInitialState = TodoState(),
  savedStateHandle = savedStateHandle,
  stateSaver = TodoStateSaver,
  runtime = EkamRuntime(dispatchers = DefaultEkamDispatchers, clock = SystemEkamClock),
  block = { todoHandlers(repository) },
) {
  init {
    store.dispatch(TodoIntent.Load)
  }
}
