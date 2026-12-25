package com.ekam.mvi.core

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Opt-in marker for Ekam MVI APIs that are still incubating and may evolve in minor releases
 * such as optional tooling and integration-module APIs.
 */
@RequiresOptIn(
  level = RequiresOptIn.Level.WARNING,
  message = "This Ekam MVI API is experimental and may evolve in minor releases.",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
annotation class EkamExperimentalApi

/**
 * Compile-time DSL scope fence for Ekam store authoring.
 *
 * Prevents accidentally calling outer builder verbs (`on`, `onStart`, `observe`) inside handlers
 * or tasks, and prevents calling `task` or `emitEvent` inside pure synchronous `update { ... }`
 * blocks.
 */
@DslMarker
@Target(AnnotationTarget.CLASS, AnnotationTarget.TYPE)
annotation class EkamDsl

/**
 * Declarative concurrency scheduling mode applied to `task(...)` blocks sharing a key inside
 * an [EkamStore].
 */
enum class TaskMode {
  /**
   * Cancels active work for the same key and starts the newest task.
   * Cancellation propagates through the task coroutine; underlying I/O stops when cooperative.
   */
  Latest,

  /**
   * Queues tasks sharing the same key in FIFO order and runs them one at a time.
   * Closing the store cancels the worker and discards queued tasks.
   */
  Sequential,

  /** Ignores incoming tasks while another task with the same key is active. */
  Drop,

  /** Executes every task immediately in an independent coroutine; no ordering is guaranteed. */
  Concurrent,
}

/**
 * Declarative exponential-backoff retry configuration attached to a `task(...)` block.
 *
 * When task work throws a non-cancellation exception, the store retries up to [maxAttempts] times
 * using [initialDelay] multiplied by [backoffMultiplier] (capped at [maxDelay] with optional
 * [jitterFactor]), provided [shouldRetry] returns `true`.
 *
 * `CancellationException` is never retried and always propagates immediately.
 */
data class TaskRetryPolicy(
  val maxAttempts: Int = 3,
  val initialDelay: Duration = 200.milliseconds,
  val backoffMultiplier: Double = 2.0,
  val maxDelay: Duration = 30.seconds,
  val jitterFactor: Double = 0.0,
  val shouldRetry: (Throwable) -> Boolean = { (it as? EkamErrorException)?.error?.recoverable == true },
) {
  init {
    require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
    require(!initialDelay.isNegative()) { "initialDelay must be >= 0" }
    require(backoffMultiplier >= 1.0) { "backoffMultiplier must be >= 1.0" }
    require(!maxDelay.isNegative()) { "maxDelay must be >= 0" }
    require(jitterFactor in 0.0..1.0) { "jitterFactor must be in 0.0..1.0" }
  }

  /**
   * Computes the effective retry delay capped at [maxDelay] with optional symmetric [jitterFactor].
   */
  fun computeDelay(
    baseDelay: Duration,
    randomUnit: Double = kotlin.random.Random.nextDouble(),
  ): Duration {
    val maxMs = maxDelay.inWholeMilliseconds.coerceAtLeast(0L)
    val capped = baseDelay.inWholeMilliseconds.coerceIn(0L, maxMs)
    if (capped == 0L || jitterFactor == 0.0) return capped.milliseconds
    val factor = 1.0 + (((randomUnit.coerceIn(0.0, 1.0) * 2.0) - 1.0) * jitterFactor)
    return (capped * factor).toLong().coerceIn(0L, maxMs).milliseconds
  }

  companion object {
    /** Default no-retry policy: executes the task at most once. */
    val None: TaskRetryPolicy = TaskRetryPolicy(
      maxAttempts = 1,
      initialDelay = Duration.ZERO,
    )
  }
}

/**
 * Standard structured error model shared across `:ekam-core`, `:ekam-platform`, and feature contracts.
 */
data class EkamError(
  val code: String,
  val message: String,
  val recoverable: Boolean = true,
  val cause: Throwable? = null,
)

/**
 * Exception wrapper carrying a structured [EkamError] so `task(...)` blocks can opt into
 * [TaskRetryPolicy] and handle terminal failures cleanly in `onError`.
 */
class EkamErrorException(
  val error: EkamError,
) : RuntimeException(error.message, error.cause)

/**
 * Functional success/failure wrapper used across platform ports and repositories to make failure
 * handling explicit and exhaustive at compile time.
 */
sealed interface EkamResult<out T> {
  /** Successful outcome containing [value]. */
  data class Success<T>(val value: T) : EkamResult<T>

  /** Failed outcome carrying a structured [EkamError]. */
  data class Failure(val error: EkamError) : EkamResult<Nothing>

  /** Returns the wrapped value if [Success], or `null` if [Failure]. */
  fun getOrNull(): T? = (this as? Success)?.value

  /** Returns the wrapped [EkamError] if [Failure], or `null` if [Success]. */
  fun errorOrNull(): EkamError? = (this as? Failure)?.error

  /** Returns [Success.value] or throws an [EkamErrorException] wrapping [Failure.error]. */
  fun getOrThrow(): T = when (this) {
    is Success -> value
    is Failure -> throw EkamErrorException(error)
  }

  /**
   * Throws [EkamErrorException] only when this result is a **recoverable** [Failure], allowing
   * [TaskRetryPolicy] to retry transient errors while letting non-recoverable failures pass through.
   */
  fun throwIfRecoverable(): EkamResult<T> = when (this) {
    is Success -> this
    is Failure -> if (error.recoverable) throw EkamErrorException(error) else this
  }

  /** Transforms the success value using [transform] while propagating [Failure] unchanged. */
  fun <R> map(transform: (T) -> R): EkamResult<R> = when (this) {
    is Success -> Success(transform(value))
    is Failure -> this
  }
}
