package com.example.ekamtodo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ekamtodo.todo.TodoRepository
import com.example.ekamtodo.todo.TodoRoute
import com.example.ekamtodo.todo.TodoStore
import com.example.ekamtodo.todo.TodoViewModel

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val repository = (application as TodoApp).todoRepository

    setContent {
      androidx.compose.material3.MaterialTheme {
        val vm: TodoViewModel = viewModel(factory = todoViewModelFactory(repository))
        TodoRoute(viewModel = vm)
      }
    }
  }
}

private fun todoViewModelFactory(
  repository: TodoRepository,
): ViewModelProvider.Factory =
  object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
      TodoViewModel(
        todoStore = TodoStore(repository),
        savedStateHandle = extras.createSavedStateHandle(),
      ) as T
  }
