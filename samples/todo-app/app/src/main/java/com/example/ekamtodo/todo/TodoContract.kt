package com.example.ekamtodo.todo

import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateSaver

enum class TodoFilter { All, Active, Done }

data class TodoItem(
  val id: String,
  val title: String,
  val done: Boolean = false,
)

data class TodoState(
  val items: List<TodoItem> = emptyList(),
  val draft: String = "",
  val filter: TodoFilter = TodoFilter.All,
  val isLoading: Boolean = true,
  val pendingMutations: Int = 0,
  val errorMessage: String? = null,
) : EkamState {
  val visibleItems: List<TodoItem>
    get() = when (filter) {
      TodoFilter.All -> items
      TodoFilter.Active -> items.filter { !it.done }
      TodoFilter.Done -> items.filter { it.done }
    }

  val isSaving: Boolean get() = pendingMutations > 0
}

sealed interface TodoIntent : EkamIntent {
  data object Load : TodoIntent
  data class DraftChanged(val text: String) : TodoIntent
  data object AddTodo : TodoIntent
  data class ToggleTodo(val id: String) : TodoIntent
  data class DeleteTodo(val id: String) : TodoIntent
  data class SelectFilter(val filter: TodoFilter) : TodoIntent

  data class Loaded(val items: List<TodoItem>) : TodoIntent
  data class Created(val todo: TodoItem) : TodoIntent
  data class Updated(val todo: TodoItem) : TodoIntent
  data class Deleted(val id: String) : TodoIntent
  data class OperationFailed(val operation: TodoRepositoryOperation, val message: String) : TodoIntent
}

sealed interface TodoCommand : EkamCommand {
  data object LoadSaved : TodoCommand {
    override val concurrencyPolicy = ConcurrencyPolicy.Latest
    override val concurrencyKey = "todo_load"
  }

  data class Create(val title: String) : TodoCommand {
    override val concurrencyPolicy = ConcurrencyPolicy.Sequential
    override val concurrencyKey = "todo_mutations"
  }

  data class Update(val todo: TodoItem) : TodoCommand {
    override val concurrencyPolicy = ConcurrencyPolicy.Sequential
    override val concurrencyKey = "todo_mutations"
  }

  data class Delete(val id: String) : TodoCommand {
    override val concurrencyPolicy = ConcurrencyPolicy.Sequential
    override val concurrencyKey = "todo_mutations"
  }
}

sealed interface TodoEffect : EkamEffect {
  data class ShowMessage(val text: String) : TodoEffect
}

object TodoStateSaver : StateSaver<TodoState> {
  override fun save(state: TodoState): Map<String, Any?> = mapOf(
    "draft" to state.draft,
    "filter" to state.filter.name,
  )

  override fun restore(saved: Map<String, Any?>, fallback: TodoState): TodoState =
    fallback.copy(
      draft = (saved["draft"] as? String).orEmpty(),
      filter = runCatching {
        TodoFilter.valueOf(saved["filter"] as? String ?: TodoFilter.All.name)
      }.getOrDefault(TodoFilter.All),
      isLoading = true,
      pendingMutations = 0,
    )
}
