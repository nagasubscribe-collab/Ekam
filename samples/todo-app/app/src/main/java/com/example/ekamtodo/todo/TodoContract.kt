package com.example.ekamtodo.todo

import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.platform.AnalyticsEvent
import com.ekam.mvi.platform.TrackableIntent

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
) : EkamState {
  val visibleItems: List<TodoItem>
    get() = when (filter) {
      TodoFilter.All -> items
      TodoFilter.Active -> items.filter { !it.done }
      TodoFilter.Done -> items.filter { it.done }
    }
}

sealed interface TodoIntent : EkamIntent {
  data object Load : TodoIntent
  data class DraftChanged(val text: String) : TodoIntent
  data object AddTodo : TodoIntent, TrackableIntent {
    override fun toAnalyticsEvent(): AnalyticsEvent = AnalyticsEvent("todo_added")
  }
  data class ToggleTodo(val id: String) : TodoIntent
  data class DeleteTodo(val id: String) : TodoIntent
  data class SelectFilter(val filter: TodoFilter) : TodoIntent
  data class Loaded(val items: List<TodoItem>) : TodoIntent
}

sealed interface TodoCommand : EkamCommand {
  data object LoadSaved : TodoCommand {
    override val concurrencyPolicy = ConcurrencyPolicy.Latest
    override val concurrencyKey = "todo_load"
  }
  data class Persist(val items: List<TodoItem>) : TodoCommand {
    override val concurrencyPolicy = ConcurrencyPolicy.Sequential
    override val concurrencyKey = "todo_persist"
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
      isLoading = false,
    )
}
