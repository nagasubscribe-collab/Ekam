package com.ekam.mvi.core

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
 * Marker contract for immutable UI state snapshots emitted by an [EkamStore].
 *
 * Implementations MUST be immutable Kotlin `data class` types using read-only collections
 * (`List`, `Set`, `Map`) so Jetpack Compose stability, structural diagnostics, and optional
 * tooling history projections remain deterministic.
 */
interface EkamState

/**
 * Marker contract for inputs handled by an [EkamStore]'s matching `on<Intent>` DSL handler.
 *
 * Intents represent external user interactions (e.g., `SearchQueryChanged`, `SubmitClicked`)
 * and typed results sent back by asynchronous `runAsync` tasks or [EventSource] streams.
 */
interface EkamIntent

/**
 * Marker contract for ephemeral one-shot UI events (navigation, snackbars, toasts, haptics)
 * delivered at-most-once through the store's bounded in-process effect queue.
 *
 * The queue is intentionally single-consumer: multiple collectors compete for events rather than
 * each receiving a broadcast copy. When the bounded queue is full, new effects are dropped and
 * reported to [StoreObserver.onEffectDropped] and [EkamStore.droppedEffectCount]. Applications
 * should install one lifecycle-aware collector and should not use effects for durable data.
 *
 * Persistent visual prompts (alert dialogs, offline banners, inline errors) belong in [EkamState].
 */
interface EkamEffect

/**
 * Declarative concurrency scheduling strategy applied to `runAsync` tasks sharing a key inside
 * [EkamStore].
 *
 * Eliminates manual `Job?` cancellation variables and `AtomicBoolean` double-tap locks.
 */
enum class ConcurrencyPolicy {
  /**
   * Cancels active work for the same key and starts the newest task.
   * Cancellation propagates through the task coroutine; underlying I/O is stopped only
   * when its client or adapter cooperates with coroutine cancellation.
   */
  Latest,

  /**
   * Queues tasks sharing the same key in the order their transitions are processed and runs
   * them one at a time (FIFO). Closing the store cancels the worker and discards queued tasks.
   */
  Sequential,

  /** Ignores incoming tasks while another task with the same key is active; dropped tasks are not queued. */
  Drop,

  /** Executes every task immediately in an independent coroutine; no ordering is guaranteed. */
  Concurrent,
}

/**
 * Declarative exponential-backoff retry configuration attached to a `runAsync` task.
 *
 * When task work throws a non-cancellation exception, [EkamStore] automatically retries
 * up to [maxAttempts] times using [initialDelayMs] multiplied by [backoffMultiplier] (capped at
 * [maxDelayMs] with optional [jitterFactor]) on each retry, provided [shouldRetry] returns `true`.
 *
 * By default, [shouldRetry] retries only [EkamErrorException] instances explicitly marked
 * `recoverable = true`. Other exceptions (including programming errors) are not retried unless
 * an application supplies a custom [shouldRetry] predicate.
 *
 * Migration note: applications that previously retried transport exceptions by default must
 * now provide a custom predicate (for example, retrying selected `IOException` or timeout types).
 * Keep the predicate narrow so non-idempotent tasks are not repeated accidentally.
 *
 * @property maxAttempts Total execution attempts including the initial attempt (must be `>= 1`).
 * @property initialDelayMs Delay in milliseconds before the first retry (must be `>= 0`).
 * @property backoffMultiplier Multiplier applied to the delay after each failed attempt (must be `>= 1.0`).
 * @property maxDelayMs Upper ceiling on backoff delay in milliseconds (default `30_000L`).
 * @property jitterFactor Optional symmetric jitter fraction in `0.0..1.0` (e.g., `0.2` applies ±20% jitter to avoid thundering-herd retry storms; defaults to `0.0` for deterministic tests).
 * @property shouldRetry Predicate controlling whether a given [Throwable] is eligible for retry.
 */
data class RetryPolicy(
  val maxAttempts: Int = 3,
  val initialDelayMs: Long = 200L,
  val backoffMultiplier: Double = 2.0,
  val maxDelayMs: Long = 30_000L,
  val jitterFactor: Double = 0.0,
  val shouldRetry: (Throwable) -> Boolean = { (it as? EkamErrorException)?.error?.recoverable == true },
) {
  init {
    require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
    require(initialDelayMs >= 0L) { "initialDelayMs must be >= 0" }
    require(backoffMultiplier >= 1.0) { "backoffMultiplier must be >= 1.0" }
    require(maxDelayMs >= 0L) { "maxDelayMs must be >= 0" }
    require(jitterFactor in 0.0..1.0) { "jitterFactor must be in 0.0..1.0" }
  }

  /**
   * Computes the effective retry delay capped at [maxDelayMs] with optional symmetric [jitterFactor].
   *
   * @param baseDelayMs Uncapped backoff delay for the current attempt.
   * @param randomUnit Uniform random sample in `0.0..1.0` (injectable for deterministic tests).
   */
  fun computeDelayMs(
    baseDelayMs: Long,
    randomUnit: Double = kotlin.random.Random.nextDouble(),
  ): Long {
    val capped = baseDelayMs.coerceAtMost(maxDelayMs).coerceAtLeast(0L)
    if (capped == 0L || jitterFactor == 0.0) return capped
    val factor = 1.0 + (((randomUnit.coerceIn(0.0, 1.0) * 2.0) - 1.0) * jitterFactor)
    return (capped * factor).toLong().coerceIn(0L, maxDelayMs)
  }
}

/**
 * Standard structured error model shared across `:ekam-core`, `:ekam-platform`, and feature contracts.
 *
 * @property code Machine-readable error code (e.g., `"HTTP_500"`, `"OFFLINE"`, `"AI_UNAVAILABLE"`).
 * @property message Human-readable error message safe for logging or UI display.
 * @property recoverable Whether the user or store can meaningfully retry the failed operation.
 * @property cause Optional underlying [Throwable] for diagnostics and crash reporting.
 */
data class EkamError(
  val code: String,
  val message: String,
  val recoverable: Boolean = true,
  val cause: Throwable? = null,
)

/**
 * Exception wrapper carrying a structured [EkamError] so `runAsync` tasks can opt into
 * [EkamStore]'s declarative [RetryPolicy] and map terminal failures to typed result intents.
 *
 * @property error Underlying structured [EkamError].
 */
class EkamErrorException(
  val error: EkamError,
) : RuntimeException(error.message, error.cause)

/**
 * Functional success/failure wrapper used across platform ports and repositories to make failure
 * handling explicit and exhaustive at compile time.
 *
 * @param T Payload type wrapped by [Success].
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

  /**
   * Returns [Success.value] or throws an [EkamErrorException] wrapping [Failure.error].
   *
   * Use inside `runAsync` when a recoverable failure should be evaluated by the task's
   * [RetryPolicy] and terminal failures should be mapped to typed intents.
   */
  fun getOrThrow(): T = when (this) {
    is Success -> value
    is Failure -> throw EkamErrorException(error)
  }

  /**
   * Throws [EkamErrorException] only when this result is a **recoverable** [Failure], allowing
   * [EkamStore]'s [RetryPolicy] to retry transient errors while letting non-recoverable failures
   * pass straight through to local `when` handling.
   */
  fun throwIfRecoverable(): EkamResult<T> = when (this) {
    is Success -> this
    is Failure -> if (error.recoverable) throw EkamErrorException(error) else this
  }

  /**
   * Transforms the success value using [transform] while propagating [Failure] unchanged.
   *
   * @param transform Mapping function applied to [Success.value].
   * @return A mapped [EkamResult].
   */
  fun <R> map(transform: (T) -> R): EkamResult<R> = when (this) {
    is Success -> Success(transform(value))
    is Failure -> this
  }
}


/** Canonical concise name for an Ekam store when the concrete implementation is not relevant. */
typealias StateStore<S : EkamState, I : EkamIntent, E : EkamEffect> = EkamStore<S, I, E>
