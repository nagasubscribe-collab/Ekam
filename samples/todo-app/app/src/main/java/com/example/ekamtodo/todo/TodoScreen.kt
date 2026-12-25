package com.example.ekamtodo.todo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ekam.mvi.android.CollectEvents

@Composable
fun TodoRoute(
  viewModel: TodoViewModel,
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  CollectEvents(viewModel.events) { event ->
    when (event) {
      is TodoEvent.ShowMessage -> snackbarHostState.showSnackbar(event.text)
    }
  }

  TodoScreen(
    state = state,
    onAction = viewModel::onAction,
    snackbarHostState = snackbarHostState,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoScreen(
  state: TodoState,
  onAction: (TodoAction) -> Unit,
  snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
  Scaffold(
    topBar = { TopAppBar(title = { Text("Ekam Todo") }) },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(
          value = state.draft,
          onValueChange = { onAction(TodoAction.DraftChanged(it)) },
          label = { Text("New task") },
          singleLine = true,
          enabled = !state.isSaving,
          modifier = Modifier
            .weight(1f)
            .testTag("todo_input"),
        )
        IconButton(
          onClick = { onAction(TodoAction.AddTodo) },
          enabled = !state.isSaving,
          modifier = Modifier.testTag("todo_add_button"),
        ) {
          Icon(Icons.Filled.Add, contentDescription = "Add task")
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TodoFilter.entries.forEach { filter ->
          FilterChip(
            selected = state.filter == filter,
            onClick = { onAction(TodoAction.SelectFilter(filter)) },
            enabled = !state.isSaving,
            label = { Text(filter.name) },
            modifier = Modifier.testTag("todo_filter_${filter.name.lowercase()}"),
          )
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .testTag("todo_list"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        if (state.isLoading || state.isSaving) {
          item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }
        state.errorMessage?.let { message ->
          item {
            Text(
              text = message,
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }
        if (!state.isLoading && state.visibleItems.isEmpty()) {
          item {
            Text(
              text = "No tasks yet. Add one above.",
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.padding(vertical = 16.dp),
            )
          }
        }
        items(state.visibleItems, key = { it.id }) { item ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("todo_item_${item.id}"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Checkbox(
              checked = item.done,
              onCheckedChange = { onAction(TodoAction.ToggleTodo(item.id)) },
              enabled = !state.isSaving,
            )
            Text(
              text = item.title,
              style = MaterialTheme.typography.bodyLarge.copy(
                textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
              ),
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = { onAction(TodoAction.DeleteTodo(item.id)) },
              enabled = !state.isSaving,
            ) {
              Icon(Icons.Filled.Delete, contentDescription = "Delete task")
            }
          }
        }
      }
    }
  }
}
