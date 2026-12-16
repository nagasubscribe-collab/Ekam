package com.example.ekamtodo

import android.app.Application
import com.ekam.mvi.core.EkamRuntimeConfig
import com.example.ekamtodo.todo.InMemoryTodoRepository
import com.example.ekamtodo.todo.TodoRepository

/** Application composition root. Replace this binding to use a persistent production repository. */
class TodoApp : Application() {
  val todoRepository: TodoRepository by lazy { InMemoryTodoRepository() }

  override fun onCreate() {
    super.onCreate()
    EkamRuntimeConfig.configure(isDebug = BuildConfig.DEBUG)
  }
}
