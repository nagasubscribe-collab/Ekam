package com.example.ekamtodo.todo

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.EkamViewModel
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.Transition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope

fun createTodoReducer(): Reducer<TodoState, TodoIntent, TodoCommand, TodoEffect> =
  Reducer { state, intent ->
    when (intent) {
      TodoIntent.Load -> Transition(
        state = state.copy(isLoading = true, errorMessage = null),
        commands = listOf(TodoCommand.LoadSaved),
      )

      is TodoIntent.Loaded -> Transition(
        state = state.copy(items = intent.items, isLoading = false, errorMessage = null),
      )

      is TodoIntent.DraftChanged -> Transition(state = state.copy(draft = intent.text))

      TodoIntent.AddTodo -> {
        val title = state.draft.trim()
        if (title.isEmpty()) {
          Transition(state = state, effects = listOf(TodoEffect.ShowMessage("Enter a task first")))
        } else {
          Transition(
            state = state.copy(
              pendingMutations = state.pendingMutations + 1,
              errorMessage = null,
            ),
            commands = listOf(TodoCommand.Create(title)),
          )
        }
      }

      is TodoIntent.Created -> Transition(
        state = state.copy(
          items = listOf(intent.todo) + state.items,
          draft = "",
          pendingMutations = (state.pendingMutations - 1).coerceAtLeast(0),
        ),
        effects = listOf(TodoEffect.ShowMessage("Added \"${intent.todo.title}\"")),
      )

      is TodoIntent.ToggleTodo -> {
        val todo = state.items.firstOrNull { it.id == intent.id } ?: return@Reducer Transition(state)
        val updated = todo.copy(done = !todo.done)
        Transition(
          state = state.copy(
            pendingMutations = state.pendingMutations + 1,
            errorMessage = null,
          ),
          commands = listOf(TodoCommand.Update(updated)),
        )
      }

      is TodoIntent.Updated -> Transition(
        state = state.copy(
          items = state.items.map { if (it.id == intent.todo.id) intent.todo else it },
          pendingMutations = (state.pendingMutations - 1).coerceAtLeast(0),
        ),
      )

      is TodoIntent.DeleteTodo -> {
        if (state.items.none { it.id == intent.id }) {
          Transition(state)
        } else {
          Transition(
            state = state.copy(
              pendingMutations = state.pendingMutations + 1,
              errorMessage = null,
            ),
            commands = listOf(TodoCommand.Delete(intent.id)),
          )
        }
      }

      is TodoIntent.Deleted -> Transition(
        state = state.copy(
          items = state.items.filterNot { it.id == intent.id },
          pendingMutations = (state.pendingMutations - 1).coerceAtLeast(0),
        ),
        effects = listOf(TodoEffect.ShowMessage("Task deleted")),
      )

      is TodoIntent.OperationFailed -> Transition(
        state = state.copy(
          pendingMutations = (state.pendingMutations - 1).coerceAtLeast(0),
          isLoading = if (intent.operation == TodoRepositoryOperation.LOAD) false else state.isLoading,
          errorMessage = intent.message,
        ),
        effects = listOf(TodoEffect.ShowMessage(intent.message)),
      )

      is TodoIntent.SelectFilter -> Transition(state = state.copy(filter = intent.filter))
    }
  }

class TodoEffectHandler(
  private val repository: TodoRepository,
) : EffectHandler<TodoCommand, TodoIntent> {
  override suspend fun handle(
    command: TodoCommand,
    emit: suspend (TodoIntent) -> Unit,
  ) {
    try {
      when (command) {
        TodoCommand.LoadSaved -> emit(TodoIntent.Loaded(repository.getTodos()))
        is TodoCommand.Create -> emit(TodoIntent.Created(repository.createTodo(command.title)))
        is TodoCommand.Update -> {
          repository.updateTodo(command.todo)
          emit(TodoIntent.Updated(command.todo))
        }
        is TodoCommand.Delete -> {
          repository.deleteTodo(command.id)
          emit(TodoIntent.Deleted(command.id))
        }
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      val operation = when (command) {
        TodoCommand.LoadSaved -> TodoRepositoryOperation.LOAD
        is TodoCommand.Create -> TodoRepositoryOperation.CREATE
        is TodoCommand.Update -> TodoRepositoryOperation.UPDATE
        is TodoCommand.Delete -> TodoRepositoryOperation.DELETE
      }
      emit(TodoIntent.OperationFailed(operation, failure.message ?: "Todo operation failed"))
    }
  }
}

fun createTodoStore(
  parentScope: CoroutineScope,
  repository: TodoRepository,
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
): EkamStore<TodoState, TodoIntent, TodoCommand, TodoEffect> = EkamStore(
  name = "TodoStore",
  initialState = TodoState(),
  reducer = createTodoReducer(),
  effectHandler = TodoEffectHandler(repository),
  parentScope = parentScope,
  dispatchers = dispatchers,
  clock = SystemEkamClock,
)

class TodoViewModel(
  repository: TodoRepository,
  savedStateHandle: SavedStateHandle,
) : EkamViewModel<TodoState, TodoIntent, TodoCommand, TodoEffect>(
  storeName = "TodoStore",
  defaultInitialState = TodoState(),
  reducer = createTodoReducer(),
  effectHandler = TodoEffectHandler(repository),
  savedStateHandle = savedStateHandle,
  stateSaver = TodoStateSaver,
  dispatchers = DefaultEkamDispatchers,
  clock = SystemEkamClock,
  bootstrapCommands = listOf(TodoCommand.LoadSaved),
)
