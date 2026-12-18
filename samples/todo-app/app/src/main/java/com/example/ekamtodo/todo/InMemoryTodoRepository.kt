package com.example.ekamtodo.todo

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * Deterministic, thread-safe fake repository for the sample and JVM tests.
 *
 * Initial data and ID generation are injectable. Tests can schedule a failure for the next
 * invocation of an operation with [failNext], without relying on a database or network.
 */
class InMemoryTodoRepository(
  initialTodos: List<TodoItem> = emptyList(),
  private val idGenerator: () -> String = {
    "todo-${nextId.incrementAndGet()}"
  },
) : TodoRepository {
  private val mutex = Mutex()
  private val todos = initialTodos.toMutableList()
  private val failures = ConcurrentHashMap<TodoRepositoryOperation, ConcurrentLinkedQueue<Throwable>>()

  override suspend fun getTodos(): List<TodoItem> = mutex.withLock {
    throwPendingFailure(TodoRepositoryOperation.LOAD)
    todos.toList()
  }

  override suspend fun createTodo(title: String): TodoItem = mutex.withLock {
    throwPendingFailure(TodoRepositoryOperation.CREATE)
    require(title.isNotBlank()) { "Todo title must not be blank." }
    val todo = TodoItem(id = idGenerator(), title = title.trim())
    todos.add(0, todo)
    todo
  }

  override suspend fun updateTodo(todo: TodoItem) {
    mutex.withLock {
      throwPendingFailure(TodoRepositoryOperation.UPDATE)
      val index = todos.indexOfFirst { it.id == todo.id }
      check(index >= 0) { "Todo '${todo.id}' does not exist." }
      todos[index] = todo
    }
  }

  override suspend fun deleteTodo(id: String) {
    mutex.withLock {
      throwPendingFailure(TodoRepositoryOperation.DELETE)
      todos.removeAll { it.id == id }
    }
  }

  /** Makes the next call to [operation] fail with [failure]. */
  fun failNext(operation: TodoRepositoryOperation, failure: Throwable) {
    failures.computeIfAbsent(operation) { ConcurrentLinkedQueue() }.add(failure)
  }

  private fun throwPendingFailure(operation: TodoRepositoryOperation) {
    failures[operation]?.poll()?.let { throw it }
  }

  private companion object {
    val nextId = AtomicLong(0)
  }
}
