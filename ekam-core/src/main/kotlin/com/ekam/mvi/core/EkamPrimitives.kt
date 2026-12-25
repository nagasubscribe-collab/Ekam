package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * First-class asynchronous UI data primitive preventing impossible states such as
 * `isLoading == true && error != null`.
 *
 * Both [Loading] and [Failure] optionally preserve [previous] data so screens can render smooth
 * stale-while-revalidate refreshes or non-destructive retry banners.
 */
sealed interface Loadable<out T> {
  /** Initial state before any load has been triggered. */
  data object Idle : Loadable<Nothing>

  /** Active loading state, optionally retaining [previous] data for pull-to-refresh or search updates. */
  data class Loading<T>(val previous: T? = null) : Loadable<T>

  /** Terminal loaded state holding non-null [data]. */
  data class Success<T>(val data: T) : Loadable<T>

  /** Failed load state carrying a structured [error] and optional [previous] fallback data. */
  data class Failure<T>(val error: EkamError, val previous: T? = null) : Loadable<T>

  /** `true` when this [Loadable] is currently in the [Loading] state. */
  val isLoading: Boolean
    get() = this is Loading

  /** Returns the best available data snapshot, or `null` when no data has ever been loaded. */
  fun dataOrNull(): T? = when (this) {
    is Idle -> null
    is Loading -> previous
    is Success -> data
    is Failure -> previous
  }

  /** Returns the [EkamError] if this [Loadable] is [Failure], or `null` otherwise. */
  fun errorOrNull(): EkamError? = (this as? Failure)?.error
}

/** Transitions this [Loadable] into [Loadable.Loading] while preserving any existing [Loadable.dataOrNull]. */
fun <T> Loadable<T>.toLoading(): Loadable.Loading<T> = Loadable.Loading(previous = dataOrNull())

/** Transitions this [Loadable] into [Loadable.Failure] with [error] while preserving any existing [Loadable.dataOrNull]. */
fun <T> Loadable<T>.toFailure(error: EkamError): Loadable.Failure<T> =
  Loadable.Failure(error = error, previous = dataOrNull())

/**
 * Pure, immutable cursor-based pagination state primitive designed to pair with
 * [TaskMode.Drop] on append/load-next-page tasks.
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

  /** Commits the result of an initial page load. */
  fun onInitialLoaded(newItems: List<T>, cursor: String?): PagedState<T> = copy(
    items = newItems,
    nextCursor = cursor,
    initialLoad = Loadable.Success(Unit),
    appendLoad = Loadable.Idle,
    endReached = cursor == null,
  )

  /** Marks the start of an append (load-more) operation. */
  fun beginAppend(): PagedState<T> = copy(appendLoad = Loadable.Loading())

  /** Appends [moreItems] from a subsequent page and updates [nextCursor] / [endReached]. */
  fun onAppendLoaded(moreItems: List<T>, cursor: String?): PagedState<T> = copy(
    items = items + moreItems,
    nextCursor = cursor,
    appendLoad = Loadable.Success(Unit),
    endReached = cursor == null || moreItems.isEmpty(),
  )

  /** Records a pagination failure on either [appendLoad] or [initialLoad]. */
  fun onFailure(error: EkamError, isAppend: Boolean): PagedState<T> = if (isAppend) {
    copy(appendLoad = Loadable.Failure(error))
  } else {
    copy(initialLoad = Loadable.Failure(error))
  }
}

/** Deterministic wall-clock abstraction for virtual-time unit tests. */
fun interface EkamClock {
  /** Returns the current epoch timestamp in milliseconds. */
  fun nowEpochMillis(): Long
}

/** Production [EkamClock] delegating to [System.currentTimeMillis]. */
object SystemEkamClock : EkamClock {
  override fun nowEpochMillis(): Long = System.currentTimeMillis()
}

/** Injectable coroutine dispatcher bundle enabling zero-flake virtual-time tests. */
interface EkamDispatchers {
  /** Main/UI thread dispatcher. */
  val main: CoroutineDispatcher

  /** Blocking I/O dispatcher. */
  val io: CoroutineDispatcher

  /** CPU-bound / default background dispatcher used for task execution. */
  val default: CoroutineDispatcher
}

/** Production [EkamDispatchers] backed by standard `kotlinx.coroutines.Dispatchers`. */
object DefaultEkamDispatchers : EkamDispatchers {
  override val main: CoroutineDispatcher = Dispatchers.Main
  override val io: CoroutineDispatcher = Dispatchers.IO
  override val default: CoroutineDispatcher = Dispatchers.Default
}

/**
 * Lifecycle subscription strategy controlling when an `observe(...)` stream stays connected
 * inside an [EkamStore].
 */
sealed interface ObserveMode {
  /** Keeps upstream collection active for the entire lifetime of the store until [EkamStore.close]. */
  data object AlwaysActive : ObserveMode

  /**
   * Automatically pauses upstream collection after [stopTimeout] once no collectors observe
   * [EkamStore.state], saving battery and network resources while backgrounded.
   */
  data class WhileSubscribed(val stopTimeout: Duration = 5.seconds) : ObserveMode
}

/**
 * Bounded retry configuration for reconnecting an `observe(...)` stream after an upstream failure.
 *
 * [maxAttempts] includes the initial collection attempt. Cancellation is never retried.
 */
data class ObserveRetryPolicy(
  val maxAttempts: Int = 3,
  val initialDelay: Duration = 500.milliseconds,
  val backoffMultiplier: Double = 2.0,
  val maxDelay: Duration = 30.seconds,
  val shouldRetry: (Throwable) -> Boolean = { true },
) {
  init {
    require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
    require(!initialDelay.isNegative()) { "initialDelay must be >= 0" }
    require(backoffMultiplier >= 1.0) { "backoffMultiplier must be >= 1.0" }
    require(!maxDelay.isNegative()) { "maxDelay must be >= 0" }
  }

  /** Returns the capped delay before [retryNumber], where the first retry is number 1. */
  fun computeDelay(retryNumber: Int): Duration {
    require(retryNumber >= 1) { "retryNumber must be >= 1" }
    val maxMs = maxDelay.inWholeMilliseconds
    var delayMs = initialDelay.inWholeMilliseconds
    repeat(retryNumber - 1) {
      delayMs = (delayMs.toDouble() * backoffMultiplier)
        .coerceAtMost(maxMs.toDouble())
        .toLong()
    }
    return delayMs.coerceAtMost(maxMs).milliseconds
  }
}

/**
 * Explicit, R8-safe process-death persistence contract mapping compact user draft state to and from
 * primitive key-value maps.
 *
 * Bridged onto Android's `SavedStateHandle` by `SavedStateHandleBridge` in `:ekam-android`, keeping
 * `:ekam-core` free of Android dependencies while preventing `TransactionTooLargeException`.
 */
interface StateSaver<S : Any> {
  /** Current persisted schema version. Increment when the shape or meaning of saved keys changes. */
  val schemaVersion: Int
    get() = 1

  /** Migrates saved values from [fromVersion] into the current [schemaVersion], or returns `null`. */
  fun migrate(fromVersion: Int, saved: Map<String, Any?>): Map<String, Any?>? =
    if (fromVersion == schemaVersion) saved else null

  /** Extracts a small, Binder-safe map of explicitly selected values to persist across process death. */
  fun save(state: S): Map<String, Any?>

  /** Reconstructs an initial state from migrated [saved] values, falling back to [fallback]. */
  fun restore(saved: Map<String, Any?>, fallback: S): S
}
