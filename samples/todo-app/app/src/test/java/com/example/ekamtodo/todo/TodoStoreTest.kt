package com.example.ekamtodo.todo

import com.ekam.mvi.testing.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodoStoreTest {

  @Test
  fun `create update filter and delete use the injected repository`() = runTest {
    var nextId = 0
    val repository = InMemoryTodoRepository(
      idGenerator = { "id_${++nextId}" },
    )
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createTodoStore(
      parentScope = this,
      repository = repository,
      dispatchers = com.ekam.mvi.core.EkamDispatchers(
        main = dispatcher,
        io = dispatcher,
        default = dispatcher,
      ),
    )

    store.test(this) {
      send(TodoIntent.Load)
      advanceUntilIdle()
      assertState { !it.isLoading && it.items.isEmpty() }

      send(TodoIntent.DraftChanged("Buy coffee beans"))
      send(TodoIntent.AddTodo)
      advanceUntilIdle()
      assertState {
        it.items.size == 1 && it.items.first().title == "Buy coffee beans" &&
          it.draft.isEmpty() && !it.isSaving
      }
      assertEffects(TodoEffect.ShowMessage("Added \"Buy coffee beans\""))

      send(TodoIntent.ToggleTodo("id_1"))
      advanceUntilIdle()
      assertState { it.items.single().done }

      send(TodoIntent.SelectFilter(TodoFilter.Active))
      assertState { it.visibleItems.isEmpty() }

      send(TodoIntent.SelectFilter(TodoFilter.Done))
      assertState { it.visibleItems.size == 1 }

      send(TodoIntent.DeleteTodo("id_1"))
      advanceUntilIdle()
      assertState { it.items.isEmpty() && !it.isSaving }
      assertEffects(TodoEffect.ShowMessage("Task deleted"))
    }

    assertTrue(repository.getTodos().isEmpty())
  }

  @Test
  fun `repository failures become state and effects without crashing the store`() = runTest {
    val repository = InMemoryTodoRepository().apply {
      failNext(TodoRepositoryOperation.LOAD, IllegalStateException("load unavailable"))
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = createTodoStore(
      parentScope = this,
      repository = repository,
      dispatchers = com.ekam.mvi.core.EkamDispatchers(
        main = dispatcher,
        io = dispatcher,
        default = dispatcher,
      ),
    )

    store.test(this) {
      send(TodoIntent.Load)
      advanceUntilIdle()
      assertState { !it.isLoading && it.errorMessage == "load unavailable" }
      assertEffects(TodoEffect.ShowMessage("load unavailable"))

      repository.failNext(TodoRepositoryOperation.CREATE, IllegalStateException("write unavailable"))
      send(TodoIntent.DraftChanged("Task"))
      send(TodoIntent.AddTodo)
      advanceUntilIdle()
      assertState {
        it.items.isEmpty() && !it.isSaving && it.errorMessage == "write unavailable"
      }
      assertEffects(TodoEffect.ShowMessage("write unavailable"))
    }
  }

  @Test
  fun `in memory repository supports seeded data and deterministic failures`() = runTest {
    val seeded = TodoItem("seed", "Seeded")
    val repository = InMemoryTodoRepository(initialTodos = listOf(seeded))
    assertEquals(listOf(seeded), repository.getTodos())

    repository.failNext(TodoRepositoryOperation.UPDATE, IllegalStateException("update failed"))
    val failure = runCatching { repository.updateTodo(seeded.copy(done = true)) }.exceptionOrNull()
    assertTrue(failure is IllegalStateException)
    assertFalse(repository.getTodos().single().done)
  }
}
