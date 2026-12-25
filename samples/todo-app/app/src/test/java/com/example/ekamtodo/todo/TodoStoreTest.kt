package com.example.ekamtodo.todo

import com.ekam.mvi.testing.TestEkamDispatchers
import com.ekam.mvi.testing.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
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
    val store = TodoStore(
      repository = repository,
      dispatchers = TestEkamDispatchers(dispatcher),
    ).create(scope = this)

    store.test(this) {
      send(TodoAction.Load)
      advanceUntilIdle()
      assertState { !it.isLoading && it.items.isEmpty() }

      send(TodoAction.DraftChanged("Buy coffee beans"))
      send(TodoAction.AddTodo)
      advanceUntilIdle()
      assertState {
        it.items.size == 1 && it.items.first().title == "Buy coffee beans" &&
          it.draft.isEmpty() && !it.isSaving
      }
      assertEvents(TodoEvent.ShowMessage("Added \"Buy coffee beans\""))

      send(TodoAction.ToggleTodo("id_1"))
      advanceUntilIdle()
      assertState { it.items.single().done }

      send(TodoAction.SelectFilter(TodoFilter.Active))
      assertState { it.visibleItems.isEmpty() }

      send(TodoAction.SelectFilter(TodoFilter.Done))
      assertState { it.visibleItems.size == 1 }

      send(TodoAction.DeleteTodo("id_1"))
      advanceUntilIdle()
      assertState { it.items.isEmpty() && !it.isSaving }
      assertEvents(TodoEvent.ShowMessage("Task deleted"))
    }

    assertTrue(repository.getTodos().isEmpty())
  }

  @Test
  fun `repository failures become state and events without crashing the store`() = runTest {
    val repository = InMemoryTodoRepository().apply {
      failNext(TodoRepositoryOperation.LOAD, IllegalStateException("load unavailable"))
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = TodoStore(
      repository = repository,
      dispatchers = TestEkamDispatchers(dispatcher),
    ).create(scope = this)

    store.test(this) {
      send(TodoAction.Load)
      advanceUntilIdle()
      assertState { !it.isLoading && it.errorMessage == "load unavailable" }
      assertEvents(TodoEvent.ShowMessage("load unavailable"))

      repository.failNext(TodoRepositoryOperation.CREATE, IllegalStateException("write unavailable"))
      send(TodoAction.DraftChanged("Task"))
      send(TodoAction.AddTodo)
      advanceUntilIdle()
      assertState {
        it.items.isEmpty() && !it.isSaving && it.errorMessage == "write unavailable"
      }
      assertEvents(TodoEvent.ShowMessage("write unavailable"))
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

  @Test
  fun `sequential repository mutations preserve submission order`() = runTest {
    var nextId = 0
    val repository = InMemoryTodoRepository(idGenerator = { "id_${++nextId}" })
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = TodoStore(
      repository = repository,
      dispatchers = TestEkamDispatchers(dispatcher),
    ).create(scope = this)

    store.test(this) {
      send(TodoAction.DraftChanged("First"))
      send(TodoAction.AddTodo)
      send(TodoAction.DraftChanged("Second"))
      send(TodoAction.AddTodo)
      advanceUntilIdle()

      assertState { it.items.map(TodoItem::title) == listOf("Second", "First") }
      assertEvents(
        TodoEvent.ShowMessage("Added \"First\""),
        TodoEvent.ShowMessage("Added \"Second\""),
      )
    }
    assertEquals(listOf("Second", "First"), repository.getTodos().map(TodoItem::title))
  }

  @Test
  fun `cancelling the store cancels an in flight repository operation`() = runTest {
    val operationStarted = CompletableDeferred<Unit>()
    val operationCancelled = CompletableDeferred<Unit>()
    val repository = object : TodoRepository {
      override suspend fun getTodos(): List<TodoItem> {
        operationStarted.complete(Unit)
        try {
          awaitCancellation()
        } finally {
          operationCancelled.complete(Unit)
        }
      }

      override suspend fun createTodo(title: String): TodoItem = error("Not used")
      override suspend fun updateTodo(todo: TodoItem) = error("Not used")
      override suspend fun deleteTodo(id: String) = error("Not used")
    }
    val dispatcher = StandardTestDispatcher(testScheduler)
    val store = TodoStore(
      repository = repository,
      dispatchers = TestEkamDispatchers(dispatcher),
    ).create(scope = this)

    store.test(this) {
      send(TodoAction.Load)
      runCurrent()
      assertTrue(operationStarted.isCompleted)

      store.close()
      runCurrent()
      assertTrue(operationCancelled.isCompleted)
      assertNoEvents()
    }
  }
}
