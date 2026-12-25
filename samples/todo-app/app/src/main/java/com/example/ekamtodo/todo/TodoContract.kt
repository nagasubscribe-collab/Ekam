package com.example.ekamtodo.todo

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
) {
  val visibleItems: List<TodoItem>
    get() = when (filter) {
      TodoFilter.All -> items
      TodoFilter.Active -> items.filter { !it.done }
      TodoFilter.Done -> items.filter { it.done }
    }

  val isSaving: Boolean get() = pendingMutations > 0
}

sealed interface TodoAction {
  data object Load : TodoAction
  data class DraftChanged(val text: String) : TodoAction
  data object AddTodo : TodoAction
  data class ToggleTodo(val id: String) : TodoAction
  data class DeleteTodo(val id: String) : TodoAction
  data class SelectFilter(val filter: TodoFilter) : TodoAction
}

sealed interface TodoEvent {
  data class ShowMessage(val text: String) : TodoEvent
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
