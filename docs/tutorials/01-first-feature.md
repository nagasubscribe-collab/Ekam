# Tutorial 1: Build Your First Feature

> **New to Ekam?** Complete the [Ekam Fundamentals learning path](../fundamentals/README.md) first. It explains the event loop and each building block used below.

In this tutorial you will build a complete **Task Search & Quick-Add** feature using both Ekam tiers:
- **Part A**: A 12-line **Tier 1** filter store (`ekamStore { }`)
- **Part B**: A full **Tier 2** production feature using Ekam's canonical **3-file layout** (`TasksContract.kt`, `TasksStore.kt`, `TasksScreen.kt`)

---

## Part A: Tier 1 Lightweight Store (`ekamStore { }`)

When a screen or child widget only manages local state (chips, sort order, form steps) with no complex async commands, use `ekamStore`:

```kotlin
package com.myapp.feature.tasks

import com.ekam.mvi.core.*
import kotlinx.coroutines.CoroutineScope

enum class TaskFilter { All, Active, Done }

data class FilterState(
  val selected: TaskFilter = TaskFilter.All,
) : EkamState

sealed interface FilterIntent : EkamIntent {
  data class Select(val filter: TaskFilter) : FilterIntent
}

fun createTaskFilterStore(scope: CoroutineScope) =
  ekamStore<FilterState, FilterIntent, NoEffect>(
    name = "TaskFilterStore",
    initialState = FilterState(),
    scope = scope,
  ) {
    on<FilterIntent.Select> { intent ->
      reduce { copy(selected = intent.filter) }
    }
  }
```

> **Tip:** Need a one-shot toast or haptic from `ekamStore`? Pass a real `Effect` type instead of `NoEffect` and call `emitEffect(MyEffect.HapticTick)` inside `on<...>`.

---

## Part B: Tier 2 Full Production Feature (The 3-File Rule)

For screens with network calls, retries, concurrency rules, analytics, and process-death recovery, organize every feature into **3 predictable files**:

```text
feature/tasks/src/main/kotlin/com/myapp/feature/tasks/
├── TasksContract.kt   # Immutable State, Intents, Commands, Effects, StateSaver
├── TasksStore.kt      # Pure Reducer, EffectHandler, EkamViewModel
└── TasksScreen.kt     # Stateless Jetpack Compose UI + Modifier.testTag(...)
```

### File 1: `TasksContract.kt`

Define all contracts in one sealed namespace so humans and AI assistants can understand the entire feature in a single glance:

```kotlin
package com.myapp.feature.tasks

import com.ekam.mvi.core.*
import com.ekam.mvi.platform.AnalyticsEvent
import com.ekam.mvi.platform.TrackableIntent

data class TaskItem(val id: String, val title: String, val completed: Boolean)

object TasksContract {
  data class State(
    val query: String = "",
    val tasks: Loadable<List<TaskItem>> = Loadable.Idle,
    val isSubmitting: Boolean = false,
  ) : EkamState

  sealed interface Intent : EkamIntent {
    data class QueryChanged(val query: String) : Intent
    data class AddTaskClicked(val title: String) : Intent, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent(
        name = "task_add_clicked",
        params = mapOf("length" to title.length),
      )
    }
    // Internal async result intents emitted by EffectHandler
    data class TasksLoaded(val items: List<TaskItem>) : Intent
    data class LoadFailed(val error: EkamError) : Intent
    data class TaskAdded(val item: TaskItem) : Intent
  }

  sealed interface Command : EkamCommand {
    data class SearchTasks(val query: String) : Command {
      override val concurrencyKey = "tasks_search"
      override val concurrencyPolicy = ConcurrencyPolicy.Latest // Cancel stale typing
      override val retryPolicy = RetryPolicy(maxAttempts = 2, initialDelayMs = 200L)
    }

    data class CreateTask(val title: String) : Command {
      override val concurrencyKey = "tasks_create"
      override val concurrencyPolicy = ConcurrencyPolicy.Drop // Prevent duplicate taps
    }
  }

  sealed interface Effect : EkamEffect {
    data class ShowSnackbar(val message: String) : Effect
  }

  /** Survives OS process death without risking TransactionTooLargeException. */
  object Saver : StateSaver<State> {
    override fun save(state: State): Map<String, Any?> = mapOf(
      "query" to state.query,
    )

    override fun restore(saved: Map<String, Any?>, fallback: State): State =
      fallback.copy(query = saved["query"] as? String ?: fallback.query)
  }
}
```

### File 2: `TasksStore.kt`

Keep the **Reducer 100% pure and synchronous**, and isolate all I/O inside the **EffectHandler**:

```kotlin
package com.myapp.feature.tasks

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.EkamViewModel
import com.ekam.mvi.core.*
import com.ekam.mvi.platform.EkamHttpMethod
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamPlatform

class TasksReducer : Reducer<TasksContract.State, TasksContract.Intent, TasksContract.Command, TasksContract.Effect> {
  override fun reduce(
    state: TasksContract.State,
    intent: TasksContract.Intent,
  ): Transition<TasksContract.State, TasksContract.Command, TasksContract.Effect> = when (intent) {
    is TasksContract.Intent.QueryChanged -> state.copy(
      query = intent.query,
      tasks = state.tasks.toLoading(), // Keeps previous items visible while refreshing!
    ).withCommand(TasksContract.Command.SearchTasks(intent.query))

    is TasksContract.Intent.TasksLoaded -> state.copy(
      tasks = Loadable.Success(intent.items),
    ).noChange()

    is TasksContract.Intent.LoadFailed -> state.copy(
      tasks = state.tasks.toFailure(intent.error),
      isSubmitting = false,
    ).withEffect(TasksContract.Effect.ShowSnackbar(intent.error.message))

    is TasksContract.Intent.AddTaskClicked -> state.copy(
      isSubmitting = true,
    ).withCommand(TasksContract.Command.CreateTask(intent.title))

    is TasksContract.Intent.TaskAdded -> {
      val updated = state.tasks.dataOrNull().orEmpty() + intent.item
      state.copy(
        tasks = Loadable.Success(updated),
        isSubmitting = false,
      ).withEffect(TasksContract.Effect.ShowSnackbar("Added '${intent.item.title}'"))
    }
  }
}

class TasksEffectHandler(
  private val platform: EkamPlatform,
) : EffectHandler<TasksContract.Command, TasksContract.Intent> {

  override suspend fun handle(
    command: TasksContract.Command,
    emit: suspend (TasksContract.Intent) -> Unit,
  ) {
    when (command) {
      is TasksContract.Command.SearchTasks -> {
        val result = platform.httpClient.execute(
          EkamHttpRequest(url = "https://api.myapp.com/tasks?q=${command.query}"),
        )
        when (result) {
          is EkamResult.Success -> emit(TasksContract.Intent.TasksLoaded(parseTasks(result.value.body)))
          is EkamResult.Failure -> emit(TasksContract.Intent.LoadFailed(result.error))
        }
      }

      is TasksContract.Command.CreateTask -> {
        val result = platform.httpClient.execute(
          EkamHttpRequest(
            url = "https://api.myapp.com/tasks",
            method = EkamHttpMethod.POST,
            body = """{"title":"${command.title}"}""",
          ),
        )
        when (result) {
          is EkamResult.Success -> emit(
            TasksContract.Intent.TaskAdded(TaskItem(id = "new", title = command.title, completed = false)),
          )
          is EkamResult.Failure -> emit(TasksContract.Intent.LoadFailed(result.error))
        }
      }
    }
  }

  /** Centralized crash shield: any uncaught exception becomes a safe Intent! */
  override fun onError(command: TasksContract.Command, throwable: Throwable): TasksContract.Intent =
    TasksContract.Intent.LoadFailed(
      EkamError(code = "UNEXPECTED", message = throwable.message ?: "Unexpected error", cause = throwable),
    )

  private fun parseTasks(json: String): List<TaskItem> = emptyList() // Replace with kotlinx.serialization
}

class TasksViewModel(
  platform: EkamPlatform,
  savedStateHandle: SavedStateHandle,
) : EkamViewModel<TasksContract.State, TasksContract.Intent, TasksContract.Command, TasksContract.Effect>(
  storeName = "TasksStore",
  defaultInitialState = TasksContract.State(),
  reducer = TasksReducer(),
  effectHandler = TasksEffectHandler(platform),
  savedStateHandle = savedStateHandle,
  stateSaver = TasksContract.Saver,
  dispatchers = platform.dispatchers,
  clock = platform.clock,
  bootstrapCommands = listOf(TasksContract.Command.SearchTasks("")),
  observers = platform.defaultObservers(),
)
```

### File 3: `TasksScreen.kt`

Bind the store in Jetpack Compose with **two one-liners** (`collectState()` and `CollectEffects`) plus `RenderLoadable`:

```kotlin
package com.myapp.feature.tasks

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ekam.mvi.android.CollectEffects
import com.ekam.mvi.android.RenderLoadable
import com.ekam.mvi.android.collectState
import com.ekam.mvi.core.EkamStore

@Composable
fun TasksScreen(
  store: EkamStore<TasksContract.State, TasksContract.Intent, TasksContract.Command, TasksContract.Effect>,
) {
  val state by store.collectState()
  val snackbarHostState = remember { SnackbarHostState() }

  store.CollectEffects { effect ->
    when (effect) {
      is TasksContract.Effect.ShowSnackbar -> snackbarHostState.showSnackbar(effect.message)
    }
  }

  Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      OutlinedTextField(
        value = state.query,
        onValueChange = { store.dispatch(TasksContract.Intent.QueryChanged(it)) },
        label = { Text("Search tasks") },
        modifier = Modifier
          .fillMaxWidth()
          .testTag("tasks_search_input"),
      )

      RenderLoadable(
        loadable = state.tasks,
        onLoading = { previous ->
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          previous?.let { TaskList(it) }
        },
        onFailure = { error, _ ->
          Text("Error: ${error.message}", color = MaterialTheme.colorScheme.error)
        },
        onSuccess = { items ->
          TaskList(items)
        },
      )
    }
  }
}

@Composable
private fun TaskList(items: List<TaskItem>) {
  LazyColumn(modifier = Modifier.testTag("tasks_list")) {
    items(items, key = { it.id }) { task ->
      ListItem(headlineContent = { Text(task.title) })
    }
  }
}
```

### Working with Pagination (`PagedState<T>`)

For infinite-scroll feeds, replace `Loadable<List<T>>` with Ekam's built-in `PagedState<T>` and pair it with `ConcurrencyPolicy.Drop` on `LoadNextPage`:

```kotlin
// In State:
val feed: PagedState<CoffeeBean> = PagedState()

// In Reducer:
is Intent.LoadMore -> if (state.feed.canLoadMore) {
  state.copy(feed = state.feed.beginAppend())
    .withCommand(Command.FetchPage(cursor = state.feed.nextCursor))
} else {
  state.noChange()
}

is Intent.PageAppended -> state.copy(
  feed = state.feed.onAppendLoaded(intent.items, intent.nextCursor),
).noChange()
```

Next up: **[Tutorial 2: Flows, Concurrency & Child Stores](02-concurrency-and-flows.md)**.
