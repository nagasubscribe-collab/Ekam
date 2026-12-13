package com.example.ekamtodo.todo

import com.ekam.mvi.testing.FakeEkamPlatform
import com.ekam.mvi.testing.TestClock
import com.ekam.mvi.testing.TestEkamDispatchers
import com.ekam.mvi.testing.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodoStoreTest {

  @Test
  fun `adding, toggling, filtering, and deleting todos persists via EkamPlatform keyValueStore`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val clock = TestClock()
    val platform = FakeEkamPlatform.create(
      clock = clock,
      dispatchers = TestEkamDispatchers(dispatcher),
    )
    var counter = 0
    val store = createTodoStore(
      parentScope = this,
      platform = platform,
      dispatchers = platform.dispatchers,
      nextId = { "id_${++counter}" },
    )

    store.test(this) {
      send(TodoIntent.Load)
      advanceUntilIdle()
      assertState { !it.isLoading && it.items.isEmpty() }

      send(TodoIntent.DraftChanged("Buy coffee beans"))
      send(TodoIntent.AddTodo)
      advanceUntilIdle()

      assertState { it.items.size == 1 && it.items.first().title == "Buy coffee beans" && it.draft.isEmpty() }
      assertEffects(TodoEffect.ShowMessage("Added \"Buy coffee beans\""))

      send(TodoIntent.ToggleTodo("id_1"))
      advanceUntilIdle()
      assertState { it.items.first().done }

      send(TodoIntent.SelectFilter(TodoFilter.Active))
      advanceUntilIdle()
      assertState { it.visibleItems.isEmpty() }

      send(TodoIntent.SelectFilter(TodoFilter.Done))
      advanceUntilIdle()
      assertState { it.visibleItems.size == 1 }

      send(TodoIntent.DeleteTodo("id_1"))
      advanceUntilIdle()
      assertState { it.items.isEmpty() }
      assertEffects(TodoEffect.ShowMessage("Task deleted"))
    }

    assertTrue(platform.analytics.recentEvents.value.any { it.name == "todo_added" })
  }

  @Test
  fun `empty draft shows validation effect without mutating items`() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    val platform = FakeEkamPlatform.create(dispatchers = TestEkamDispatchers(dispatcher))
    val store = createTodoStore(
      parentScope = this,
      platform = platform,
      dispatchers = platform.dispatchers,
    )

    store.test(this) {
      send(TodoIntent.DraftChanged("   "))
      send(TodoIntent.AddTodo)
      advanceUntilIdle()
      assertState { it.items.isEmpty() }
      assertEffects(TodoEffect.ShowMessage("Enter a task first"))
    }
    assertEquals(1, platform.analytics.recentEvents.value.size)
  }
}
