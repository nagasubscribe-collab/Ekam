package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

/**
 * First-class asynchronous UI data primitive preventing impossible states such as
 * `isLoading == true && error != null`.
 *
 * Both [Loading] and [Failure] optionally preserve [previous] data so screens can render smooth
 * stale-while-revalidate refreshes or non-destructive retry banners.
 *
 * @param T Data payload type rendered in [Success].
 */
sealed interface Loadable<out T> {
  /** Initial state before any load has been triggered. */
  data object Idle : Loadable<Nothing>

  /**
   * Active loading state, optionally retaining [previous] data for pull-to-refresh or search updates.
   *
   * @property previous Last known good value prior to this load, if any.
   */
  data class Loading<T>(val previous: T? = null) : Loadable<T>

  /**
   * Terminal loaded state holding non-null [data].
   *
   * @property data Successfully loaded content.
   */
  data class Success<T>(val data: T) : Loadable<T>

  /**
   * Failed load state carrying a structured [error] and optional [previous] fallback data.
   *
   * @property error Structured [EkamError] describing the failure.
   * @property previous Last known good value before the failure, if any.
   */
  data class Failure<T>(val error: EkamError, val previous: T? = null) : Loadable<T>

  /** `true` when this [Loadable] is currently in the [Loading] state. */
  val isLoading: Boolean
    get() = this is Loading

  /**
   * Returns the best available data snapshot ([Success.data], or [Loading.previous] / [Failure.previous]),
   * or `null` when no data has ever been loaded.
   */
  fun dataOrNull(): T? = when (this) {
    is Idle -> null
    is Loading -> previous
    is Success -> data
    is Failure -> previous
  }

  /** Returns the [EkamError] if this [Loadable] is [Failure], or `null` otherwise. */
  fun errorOrNull(): EkamError? = (this as? Failure)?.error
}

/**
 * Transitions this [Loadable] into [Loadable.Loading] while preserving any existing [Loadable.dataOrNull].
 */
fun <T> Loadable<T>.toLoading(): Loadable.Loading<T> = Loadable.Loading(previous = dataOrNull())

/**
 * Transitions this [Loadable] into [Loadable.Failure] with [error] while preserving any existing [Loadable.dataOrNull].
 *
 * @param error Structured failure details.
 */
fun <T> Loadable<T>.toFailure(error: EkamError): Loadable.Failure<T> =
  Loadable.Failure(error = error, previous = dataOrNull())

/**
 * Pure, immutable cursor-based pagination state primitive designed to pair with
 * [ConcurrencyPolicy.Drop] on append/load-next-page commands.
 *
 * @param T Element type contained in [items].
 * @property items Accumulated immutable list of loaded items across pages.
 * @property nextCursor Opaque server/repository cursor for the next page, or `null` when exhausted.
 * @property initialLoad Load status for the first page / full refresh.
 * @property appendLoad Load status for appending subsequent pages.
 * @property endReached `true` when no further pages exist.
 */
data class PagedState<T>(
  val items: List<T> = emptyList(),
  val nextCursor: String? = null,
  val initialLoad: Loadable<Unit> = Loadable.Idle,
  val appendLoad: Loadable<Unit> = Loadable.Idle,
  val endReached: Boolean = false,
) {
  /** `true` when a next page cursor is available and neither initial nor append loads are running. */
  val canLoadMore: Boolean
    get() = !endReached && nextCursor != null && !appendLoad.isLoading && !initialLoad.isLoading

  /** Marks the start of a first-page load or refresh, resetting [appendLoad] to [Loadable.Idle]. */
  fun beginInitial(): PagedState<T> = copy(
    initialLoad = Loadable.Loading(),
    appendLoad = Loadable.Idle,
  )

  /**
   * Commits the result of an initial page load.
   *
   * @param newItems Replacement list of items from page 1.
   * @param cursor Next-page cursor, or `null` if this was the final page.
   */
  fun onInitialLoaded(newItems: List<T>, cursor: String?): PagedState<T> = copy(
    items = newItems,
    nextCursor = cursor,
    initialLoad = Loadable.Success(Unit),
    appendLoad = Loadable.Idle,
    endReached = cursor == null,
  )

  /** Marks the start of an append (load-more) operation. */
  fun beginAppend(): PagedState<T> = copy(appendLoad = Loadable.Loading())

  /**
   * Appends [moreItems] from a subsequent page and updates [nextCursor] / [endReached].
   *
   * @param moreItems Newly fetched page items to append to [items].
   * @param cursor Next-page cursor, or `null` if no further pages remain.
   */
  fun onAppendLoaded(moreItems: List<T>, cursor: String?): PagedState<T> = copy(
    items = items + moreItems,
    nextCursor = cursor,
    appendLoad = Loadable.Success(Unit),
    endReached = cursor == null || moreItems.isEmpty(),
  )

  /**
   * Records a pagination failure on either [appendLoad] or [initialLoad].
   *
   * @param error Structured failure details.
   * @param isAppend `true` if the failure occurred while appending a next page; `false` for initial load.
   */
  fun onFailure(error: EkamError, isAppend: Boolean): PagedState<T> = if (isAppend) {
    copy(appendLoad = Loadable.Failure(error))
  } else {
    copy(initialLoad = Loadable.Failure(error))
  }
}

/**
 * Deterministic wall-clock abstraction eliminating hardcoded `System.currentTimeMillis()` calls
 * so cooldowns, trace timestamps, and TTLs remain 100% testable with `TestClock`.
 */
fun interface EkamClock {
  /** Returns the current epoch timestamp in milliseconds. */
  fun nowEpochMillis(): Long
}

/** Production [EkamClock] delegating to [System.currentTimeMillis]. */
object SystemEkamClock : EkamClock {
  override fun nowEpochMillis(): Long = System.currentTimeMillis()
}

/**
 * Injectable coroutine dispatcher bundle enabling zero-flake virtual-time tests via `TestEkamDispatchers`.
 */
interface EkamDispatchers {
  /** Main/UI thread dispatcher. */
  val main: CoroutineDispatcher

  /** Blocking I/O dispatcher. */
  val io: CoroutineDispatcher

  /** CPU-bound / default background dispatcher used for command execution. */
  val default: CoroutineDispatcher
}

/** Production [EkamDispatchers] backed by standard `kotlinx.coroutines.Dispatchers`. */
object DefaultEkamDispatchers : EkamDispatchers {
  override val main: CoroutineDispatcher = Dispatchers.Main
  override val io: CoroutineDispatcher = Dispatchers.IO
  override val default: CoroutineDispatcher = Dispatchers.Default
}

/**
 * Lifecycle subscription strategy controlling when an [EventSource] stays connected inside [EkamStore].
 */
sealed interface SubscriptionMode {
  /** Keeps the upstream [Flow] active for the entire lifetime of the store until [EkamStore.close]. */
  data object AlwaysActive : SubscriptionMode

  /**
   * Automatically pauses upstream collection after [stopTimeoutMs] once no UI collectors observe
   * [EkamStore.state], saving battery and network resources while backgrounded.
   *
   * @property stopTimeoutMs Grace period in milliseconds before cancelling upstream collection
   *   (defaults to `5_000L` to survive brief configuration changes).
   */
  data class WhileSubscribed(val stopTimeoutMs: Long = 5_000L) : SubscriptionMode
}

/**
 * Bounded retry configuration for reconnecting an [EventSource] after an upstream failure or normal completion. Supplying a policy treats normal completion as a disconnect signal.
 *
 * [maxAttempts] includes the initial collection attempt. A policy is opt-in; without one,
 * EventSource retains its existing fail-once behavior. Cancellation is never retried.
 */
data class EventSourceRetryPolicy(
  val maxAttempts: Int = 3,
  val initialDelayMs: Long = 500L,
  val backoffMultiplier: Double = 2.0,
  val maxDelayMs: Long = 30_000L,
  val shouldRetry: (Throwable) -> Boolean = { true },
) {
  init {
    require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
    require(initialDelayMs >= 0L) { "initialDelayMs must be >= 0" }
    require(backoffMultiplier >= 1.0) { "backoffMultiplier must be >= 1.0" }
    require(maxDelayMs >= 0L) { "maxDelayMs must be >= 0" }
  }

  /** Returns the capped delay before [retryNumber], where the first retry is number 1. */
  fun computeDelayMs(retryNumber: Int): Long {
    require(retryNumber >= 1) { "retryNumber must be >= 1" }
    var delay = initialDelayMs
    repeat(retryNumber - 1) {
      delay = (delay.toDouble() * backoffMultiplier)
        .coerceAtMost(maxDelayMs.toDouble())
        .toLong()
    }
    return delay.coerceAtMost(maxDelayMs)
  }
}

/**
 * Reactive external stream that continuously feeds typed [EkamIntent]s into an [EkamStore].
 */
interface EventSource<out I : EkamIntent> {
  /** Human-readable name used for diagnostics and logging. */
  val name: String

  /** Subscription policy controlling when [observe] is actively collected. Defaults to [SubscriptionMode.WhileSubscribed]. */
  val mode: SubscriptionMode
    get() = SubscriptionMode.WhileSubscribed()

  /**
   * Optional error recovery mapper invoked if [observe] throws a non-cancellation exception.
   * Returning a non-null intent feeds it back into the store's [Reducer] so failures never fail silently.
   */
  val onError: ((Throwable) -> I?)?
    get() = null

  /** Optional bounded reconnection policy. `null` preserves fail-once collection behavior. */
  val retryPolicy: EventSourceRetryPolicy?
    get() = null

  /** Creates or returns the upstream cold/hot [Flow] emitting intents. */
  fun observe(): Flow<I>
}

/**
 * Convenience builder creating an [EventSource] from a lambda [provider].
 *
 * @param name Human-readable identifier for this event source.
 * @param mode Subscription lifecycle mode (defaults to [SubscriptionMode.WhileSubscribed]).
 * @param onError Optional recovery intent mapper if [provider]'s flow throws an exception.
 * @param provider Lambda returning the upstream [Flow] of intents.
 * @return A configured [EventSource] ready to pass into [EkamStore].
 */
fun <I : EkamIntent> eventSource(
  name: String,
  mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(),
  onError: ((Throwable) -> I?)? = null,
  provider: () -> Flow<I>,
): EventSource<I> = eventSourceContract(name, mode, onError, null, provider)

/**
 * Creates an [EventSource] with an explicit bounded [retryPolicy].
 *
 * This overload preserves the original builder signature for existing positional provider arguments.
 */
fun <I : EkamIntent> eventSource(
  name: String,
  mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(),
  onError: ((Throwable) -> I?)? = null,
  retryPolicy: EventSourceRetryPolicy,
  provider: () -> Flow<I>,
): EventSource<I> = eventSourceContract(name, mode, onError, retryPolicy, provider)

private fun <I : EkamIntent> eventSourceContract(
  name: String,
  mode: SubscriptionMode,
  onError: ((Throwable) -> I?)?,
  retryPolicy: EventSourceRetryPolicy?,
  provider: () -> Flow<I>,
): EventSource<I> = object : EventSource<I> {
  override val name: String = name
  override val mode: SubscriptionMode = mode
  override val onError: ((Throwable) -> I?)? = onError
  override val retryPolicy: EventSourceRetryPolicy? = retryPolicy
  override fun observe(): Flow<I> = provider()
}

/**
 * Explicit, R8-safe process-death persistence contract mapping compact user draft state to and from
 * primitive key-value maps.
 *
 * Bridged onto Android's `SavedStateHandle` by `SavedStateHandleBridge` in `:ekam-android`, keeping
 * `:ekam-core` free of Android dependencies while preventing `TransactionTooLargeException`.
 *
 * @param S Immutable [EkamState] type being persisted.
 */
interface StateSaver<S : EkamState> {
  /**
   * Current persisted schema version. Increment when the shape or meaning of saved keys changes.
   * Version 1 is assumed for data written before version metadata was introduced.
   */
  val schemaVersion: Int
    get() = 1

  /**
   * Migrates saved values from [fromVersion] into the current [schemaVersion].
   *
   * Return `null` when the data cannot be migrated. Implementations may migrate directly from
   * any older version; the bridge invokes this once before [restore]. The default supports only
   * data already at the current version.
   */
  fun migrate(fromVersion: Int, saved: Map<String, Any?>): Map<String, Any?>? =
    if (fromVersion == schemaVersion) saved else null

  /**
   * Extracts a small, Binder-safe map of explicitly selected values to persist across process death.
   *
   * Persist durable user/application data only. Do not persist transient presentation state such as
   * loading indicators, snackbars, animations, or temporary progress flags.
   *
   * @param state Current immutable state snapshot.
   * @return Map of key names to supported primitive values and primitive arrays.
   */
  fun save(state: S): Map<String, Any?>

  /**
   * Reconstructs an initial state from migrated [saved] values, falling back to [fallback] for
   * missing keys or transient flags.
   *
   * @param saved Previously saved and, when needed, migrated key-value entries.
   * @param fallback Clean default initial state.
   * @return Restored [EkamState] instance.
   */
  fun restore(saved: Map<String, Any?>, fallback: S): S
}
