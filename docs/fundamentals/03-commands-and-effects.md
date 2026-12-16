# Fundamentals 3: Commands, EffectHandlers, and Effects

A reducer should be quick and deterministic. Real features still need network calls, database access, timers, and platform APIs. Ekam keeps that work outside the reducer by using typed commands and an EffectHandler.

## 1. A command describes work

A command is a typed request for asynchronous work. It can also declare how it should be scheduled.

```kotlin
data class SearchState(
  val query: String = "",
  val results: Loadable<List<String>> = Loadable.Idle,
) : EkamState

sealed interface SearchIntent : EkamIntent {
  data class SearchRequested(val query: String) : SearchIntent
  data class ResultsLoaded(val items: List<String>) : SearchIntent
  data class SearchFailed(val error: EkamError) : SearchIntent
}

sealed interface SearchCommand : EkamCommand {
  data class Load(val query: String) : SearchCommand {
    override val concurrencyKey = "search"
    override val concurrencyPolicy = ConcurrencyPolicy.Latest
  }
}

sealed interface SearchEffect : EkamEffect {
  data class ShowMessage(val message: String) : SearchEffect
}
```

The concurrency key groups related commands into a scheduling lane. The policy determines what happens when another command with that key is already running.

| Policy | Behavior | Common use |
|---|---|---|
| `Latest` | Cancel the active command and start the newest | Search as the query changes |
| `Drop` | Ignore new commands while one is active | Prevent duplicate submit taps |
| `Sequential` | Queue commands FIFO and run one at a time | Ordered cart updates |
| `Concurrent` | Run independently in parallel | Independent reads |

A command may also declare a `RetryPolicy`. Retries are for eligible failures, not a substitute for deciding whether an operation is safe to repeat. Keep retry predicates narrow, especially for non-idempotent writes.

## 2. EffectHandler performs the work

The EffectHandler receives the command and an `emit` callback. It performs I/O and reports the outcome by emitting a new intent.

```kotlin
interface SearchRepository {
  suspend fun search(query: String): EkamResult<List<String>>
}

class SearchReducer :
  Reducer<SearchState, SearchIntent, SearchCommand, SearchEffect> {

  override fun reduce(
    state: SearchState,
    intent: SearchIntent,
  ): Transition<SearchState, SearchCommand, SearchEffect> =
    when (intent) {
      is SearchIntent.SearchRequested -> state.copy(
        query = intent.query,
        results = state.results.toLoading(),
      ).withCommand(SearchCommand.Load(intent.query))

      is SearchIntent.ResultsLoaded -> state.copy(
        results = Loadable.Success(intent.items),
      ).noChange()

      is SearchIntent.SearchFailed -> state.copy(
        results = state.results.toFailure(intent.error),
      ).withEffect(SearchEffect.ShowMessage(intent.error.message))
    }
}

class SearchEffectHandler(
  private val repository: SearchRepository,
) : EffectHandler<SearchCommand, SearchIntent> {

  override suspend fun handle(
    command: SearchCommand,
    emit: suspend (SearchIntent) -> Unit,
  ) {
    when (command) {
      is SearchCommand.Load -> when (val result = repository.search(command.query)) {
        is EkamResult.Success -> emit(SearchIntent.ResultsLoaded(result.value))
        is EkamResult.Failure -> emit(SearchIntent.SearchFailed(result.error))
      }
    }
  }
}
```

The emitted result intent goes back through the same Store and reducer. That means success and failure outcomes update state through the same predictable path as user actions. In this example, the repository returns Ekam's typed `EkamResult`, so expected failures are converted into a result intent instead of escaping as exceptions.

In production, define how repository failures are represented and handled. You can emit a typed failure intent, or use the EffectHandler error hook and Ekam's retry policy for exceptions. Do not let an unhandled exception silently become a success state.

## 3. Distinguish State from Effect

This distinction is fundamental:

- **State** is durable screen information that should still be true when the UI is recreated. Examples: current search results, validation errors, whether a dialog is visible.
- **Effect** is a one-shot UI event. Examples: show a snackbar, trigger haptic feedback, or request navigation.

A persistent error banner belongs in state. A “Saved!” snackbar belongs in effects.

Ekam delivers effects through a buffered in-process channel with a single-consumer flow. The delivery contract is **at-most-once**, not durable storage or broadcast to every collector. Install one lifecycle-aware collector for a Store. If an event must survive process death or be observed by multiple screens, model the underlying fact in state or persist it separately.

## 4. The full request/result loop

```text
User taps Search
      |
      v
SearchRequested intent
      |
      v
Reducer returns:
  - state = Loading (keep previous results)
  - command = SearchCommand.Load(query)
      |
      v
Store commits state and schedules command
      |
      v
SearchEffectHandler calls repository
      |
      v
ResultsLoaded intent
      |
      v
Reducer returns Success(results)
      |
      v
Store publishes the new state
```

## 5. Common mistakes to avoid

- Calling the repository directly from the reducer.
- Launching a coroutine inside `reduce()`.
- Treating a command as if it were the result; the result should return as an intent.
- Using an effect for information that must remain visible after recreation.
- Assuming `Latest` can stop a non-cancellable third-party operation; cancellation cooperation depends on the underlying client.
- Retrying non-idempotent work without an idempotency strategy.

Next: [Compose, ViewModel, and lifecycle](04-compose-and-lifecycle.md).
