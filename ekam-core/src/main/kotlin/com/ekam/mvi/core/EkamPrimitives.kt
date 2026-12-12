package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow

/**
 * First-class async UI data primitive preventing impossible (isLoading && error) states.
 * Preserves [previous] data during refresh or retry for smooth stale-while-revalidate UX.
 */
sealed interface Loadable<out T> {
  data object Idle : Loadable<Nothing>
  data class Loading<T>(val previous: T? = null) : Loadable<T>
  data class Success<T>(val data: T) : Loadable<T>
  data class Failure<T>(val error: EkamError, val previous: T? = null) : Loadable<T>

  val isLoading: Boolean
    get() = this is Loading

  fun dataOrNull(): T? = when (this) {
    is Idle -> null
    is Loading -> previous
    is Success -> data
    is Failure -> previous
  }

  fun errorOrNull(): EkamError? = (this as? Failure)?.error
}

fun <T> Loadable<T>.toLoading(): Loadable.Loading<T> = Loadable.Loading(previous = dataOrNull())

fun <T> Loadable<T>.toFailure(error: EkamError): Loadable.Failure<T> =
  Loadable.Failure(error = error, previous = dataOrNull())

/**
 * Pure, immutable pagination state primitive designed to pair with [ConcurrencyPolicy.Drop]
 * on LoadNextPage commands.
 */
data class PagedState<T>(
  val items: List<T> = emptyList(),
  val nextCursor: String? = null,
  val initialLoad: Loadable<Unit> = Loadable.Idle,
  val appendLoad: Loadable<Unit> = Loadable.Idle,
  val endReached: Boolean = false,
) {
  val canLoadMore: Boolean
    get() = !endReached && nextCursor != null && !appendLoad.isLoading && !initialLoad.isLoading

  fun beginInitial(): PagedState<T> = copy(
    initialLoad = Loadable.Loading(),
    appendLoad = Loadable.Idle,
  )

  fun onInitialLoaded(newItems: List<T>, cursor: String?): PagedState<T> = copy(
    items = newItems,
    nextCursor = cursor,
    initialLoad = Loadable.Success(Unit),
    appendLoad = Loadable.Idle,
    endReached = cursor == null,
  )

  fun beginAppend(): PagedState<T> = copy(appendLoad = Loadable.Loading())

  fun onAppendLoaded(moreItems: List<T>, cursor: String?): PagedState<T> = copy(
    items = items + moreItems,
    nextCursor = cursor,
    appendLoad = Loadable.Success(Unit),
    endReached = cursor == null || moreItems.isEmpty(),
  )

  fun onFailure(error: EkamError, isAppend: Boolean): PagedState<T> = if (isAppend) {
    copy(appendLoad = Loadable.Failure(error))
  } else {
    copy(initialLoad = Loadable.Failure(error))
  }
}

/**
 * Deterministic clock abstraction eliminating hardcoded System.currentTimeMillis() calls.
 */
fun interface EkamClock {
  fun nowEpochMillis(): Long
}

object SystemEkamClock : EkamClock {
  override fun nowEpochMillis(): Long = System.currentTimeMillis()
}

/**
 * Deterministic coroutine dispatcher bundle for zero-flake testing.
 */
interface EkamDispatchers {
  val main: CoroutineDispatcher
  val io: CoroutineDispatcher
  val default: CoroutineDispatcher
}

object DefaultEkamDispatchers : EkamDispatchers {
  override val main: CoroutineDispatcher = Dispatchers.Main
  override val io: CoroutineDispatcher = Dispatchers.IO
  override val default: CoroutineDispatcher = Dispatchers.Default
}

/**
 * Controls when an external [EventSource] stays subscribed.
 */
sealed interface SubscriptionMode {
  /** Active for the full lifetime of the store. */
  data object AlwaysActive : SubscriptionMode

  /**
   * Automatically pauses upstream collection after [stopTimeoutMs] when no UI collector
   * is observing the store's state (battery-safe backgrounding).
   */
  data class WhileSubscribed(val stopTimeoutMs: Long = 5_000L) : SubscriptionMode
}

/**
 * Reactive external stream (database Flow, connectivity monitor, feature flags, WebSocket)
 * feeding typed [EkamIntent]s into an [EkamStore].
 */
interface EventSource<out I : EkamIntent> {
  val name: String
  val mode: SubscriptionMode
    get() = SubscriptionMode.WhileSubscribed()

  fun observe(): Flow<I>
}

fun <I : EkamIntent> eventSource(
  name: String,
  mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(),
  provider: () -> Flow<I>,
): EventSource<I> = object : EventSource<I> {
  override val name: String = name
  override val mode: SubscriptionMode = mode
  override fun observe(): Flow<I> = provider()
}

/**
 * Explicit, R8-safe process-death persistence contract (maps compact user state to/from key-value maps).
 * Bridged directly to Android SavedStateHandle in :ekam-android.
 */
interface StateSaver<S : EkamState> {
  fun save(state: S): Map<String, Any?>
  fun restore(saved: Map<String, Any?>, fallback: S): S
}
