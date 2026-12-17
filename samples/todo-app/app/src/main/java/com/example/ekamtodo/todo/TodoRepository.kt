package com.example.ekamtodo.todo

/** Data operations required by the Todo feature. Implementations own storage and identity policy. */
interface TodoRepository {
  suspend fun getTodos(): List<TodoItem>
  suspend fun createTodo(title: String): TodoItem
  suspend fun updateTodo(todo: TodoItem)
  suspend fun deleteTodo(id: String)
}

/** Operations exposed by the deterministic in-memory repository for failure-path tests. */
enum class TodoRepositoryOperation { LOAD, CREATE, UPDATE, DELETE }
