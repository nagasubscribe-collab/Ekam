package com.example.ekamtodo.todo

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.EkamViewModel
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.Transition
import com.ekam.mvi.platform.EkamPlatform
import kotlinx.coroutines.CoroutineScope

private const val STORAGE_KEY_TODOS = "ekam_todo_items"

fun createTodoReducer(nextId: () -> String): Reducer<TodoState, TodoIntent, TodoCommand, TodoEffect> =
  Reducer { state, intent ->
    when (intent) {
      TodoIntent.Load -> Transition(
        state = state.copy(isLoading = true),
        commands = listOf(TodoCommand.LoadSaved),
      )

      is TodoIntent.Loaded -> Transition(
        state = state.copy(items = intent.items, isLoading = false),
      )

      is TodoIntent.DraftChanged -> Transition(
        state = state.copy(draft = intent.text),
      )

      TodoIntent.AddTodo -> {
        val trimmed = state.draft.trim()
        if (trimmed.isEmpty()) {
          Transition(
            state = state,
            effects = listOf(TodoEffect.ShowMessage("Enter a task first")),
          )
        } else {
          val updated = listOf(TodoItem(id = nextId(), title = trimmed)) + state.items
          Transition(
            state = state.copy(items = updated, draft = ""),
            commands = listOf(TodoCommand.Persist(updated)),
            effects = listOf(TodoEffect.ShowMessage("Added \"$trimmed\"")),
          )
        }
      }

      is TodoIntent.ToggleTodo -> {
        val updated = state.items.map { item ->
          if (item.id == intent.id) item.copy(done = !item.done) else item
        }
        Transition(
          state = state.copy(items = updated),
          commands = listOf(TodoCommand.Persist(updated)),
        )
      }

      is TodoIntent.DeleteTodo -> {
        val updated = state.items.filterNot { it.id == intent.id }
        Transition(
          state = state.copy(items = updated),
          commands = listOf(TodoCommand.Persist(updated)),
          effects = listOf(TodoEffect.ShowMessage("Task deleted")),
        )
      }

      is TodoIntent.SelectFilter -> Transition(
        state = state.copy(filter = intent.filter),
      )
    }
  }

class TodoEffectHandler(
  private val platform: EkamPlatform,
) : EffectHandler<TodoCommand, TodoIntent> {
  override suspend fun handle(
    command: TodoCommand,
    emit: suspend (TodoIntent) -> Unit,
  ) {
    when (command) {
      TodoCommand.LoadSaved -> {
        val raw = platform.keyValueStore.getString(STORAGE_KEY_TODOS).orEmpty()
        val parsed = deserializeTodos(raw)
        emit(TodoIntent.Loaded(parsed))
      }

      is TodoCommand.Persist -> {
        platform.keyValueStore.putString(STORAGE_KEY_TODOS, serializeTodos(command.items))
      }
    }
  }
}

internal fun serializeTodos(items: List<TodoItem>): String =
  items.joinToString(separator = "\n") { item ->
    val safeTitle = item.title.replace("\n", " ").replace("|", "/")
    "${item.id}|${if (item.done) "1" else "0"}|$safeTitle"
  }

internal fun deserializeTodos(raw: String): List<TodoItem> =
  raw.lineSequence()
    .mapNotNull { line ->
      val parts = line.split("|", limit = 3)
      if (parts.size == 3 && parts[0].isNotBlank()) {
        TodoItem(id = parts[0], done = parts[1] == "1", title = parts[2])
      } else {
        null
      }
    }
    .toList()

fun createTodoStore(
  parentScope: CoroutineScope,
  platform: EkamPlatform,
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  nextId: () -> String = { "todo_${platform.clock.nowEpochMillis()}" },
): EkamStore<TodoState, TodoIntent, TodoCommand, TodoEffect> = EkamStore(
  name = "TodoStore",
  initialState = TodoState(),
  reducer = createTodoReducer(nextId),
  effectHandler = TodoEffectHandler(platform),
  parentScope = parentScope,
  dispatchers = dispatchers,
  observers = platform.defaultObservers(),
  clock = platform.clock,
)

class TodoViewModel(
  platform: EkamPlatform,
  savedStateHandle: SavedStateHandle,
) : EkamViewModel<TodoState, TodoIntent, TodoCommand, TodoEffect>(
  storeName = "TodoStore",
  defaultInitialState = TodoState(),
  reducer = createTodoReducer { "todo_${platform.clock.nowEpochMillis()}" },
  effectHandler = TodoEffectHandler(platform),
  savedStateHandle = savedStateHandle,
  stateSaver = TodoStateSaver,
  dispatchers = platform.dispatchers,
  clock = platform.clock,
  bootstrapCommands = listOf(TodoCommand.LoadSaved),
  observers = platform.defaultObservers(),
)
