# Ekam MVI 1.0 — LLM Feature Playbook

Copy this exact 3-file blueprint whenever building a new feature in Ekam MVI.

## Step 1: Create the Module (`feature/<name>/build.gradle.kts`)

```kotlin
plugins {
  id("ekam.android.feature")
}

android {
  namespace = "com.ekam.mvi.feature.<name>"
}
```

Add `include(":feature:<name>")` to `settings.gradle.kts`.

## Step 2: File 1 — `<Name>Contract.kt`

```kotlin
package com.ekam.mvi.feature.notes

import com.ekam.mvi.core.*
import com.ekam.mvi.platform.AnalyticsEvent
import com.ekam.mvi.platform.TrackableIntent

object NotesContract {
  data class State(
    val query: String = "",
    val notes: Loadable<List<String>> = Loadable.Idle,
    val isSubmitting: Boolean = false,
  ) : EkamState

  sealed interface Intent : EkamIntent {
    data class QueryChanged(val query: String) : Intent
    data class NotesLoaded(val items: List<String>) : Intent
    data class LoadFailed(val error: EkamError) : Intent
    data class AddClicked(val text: String) : Intent, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("note_add_clicked")
    }
    data object NoteSaved : Intent
  }

  sealed interface Command : EkamCommand {
    data class Search(val query: String) : Command {
      override val concurrencyKey = "notes_search"
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val retryPolicy = RetryPolicy(maxAttempts = 2)
    }
    data class SaveNote(val text: String) : Command {
      override val concurrencyKey = "notes_save"
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
    }
  }

  sealed interface Effect : EkamEffect {
    data class ShowMessage(val message: String) : Effect
  }
}
```

## Step 3: File 2 — `<Name>Store.kt`

```kotlin
class NotesReducer : Reducer<NotesContract.State, NotesContract.Intent, NotesContract.Command, NotesContract.Effect> {
  override fun reduce(
    state: NotesContract.State,
    intent: NotesContract.Intent,
  ): Transition<NotesContract.State, NotesContract.Command, NotesContract.Effect> = when (intent) {
    is NotesContract.Intent.QueryChanged ->
      state.copy(query = intent.query, notes = state.notes.toLoading())
        .withCommand(NotesContract.Command.Search(intent.query))
    is NotesContract.Intent.NotesLoaded ->
      state.copy(notes = Loadable.Success(intent.items)).noChange()
    is NotesContract.Intent.LoadFailed ->
      state.copy(notes = state.notes.toFailure(intent.error))
        .withEffect(NotesContract.Effect.ShowMessage(intent.error.message))
    is NotesContract.Intent.AddClicked ->
      state.copy(isSubmitting = true).withCommand(NotesContract.Command.SaveNote(intent.text))
    NotesContract.Intent.NoteSaved ->
      state.copy(isSubmitting = false).withEffect(NotesContract.Effect.ShowMessage("Saved!"))
  }
}
```

## Step 4: File 3 — `<Name>Screen.kt`

```kotlin
@Composable
fun NotesFeatureRoot(store: EkamStore<NotesContract.State, NotesContract.Intent, NotesContract.Command, NotesContract.Effect>) {
  val state by store.collectState()
  store.CollectEffects { effect -> /* Handle one-shot effects */ }
  // Render state purely and assign Modifier.testTag(...) to interactive nodes
}
```

## Step 5: Verify with Layer 1 + Layer 2 Tests

1. Test `NotesReducer` and `NotesStore` in pure JVM with `StoreTestHarness`.
2. Add a BDD Robot extending `EkamComposeRobot` for the happy path and error state.
