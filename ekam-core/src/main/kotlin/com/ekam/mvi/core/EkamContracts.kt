package com.ekam.mvi.core

@RequiresOptIn(
  level = RequiresOptIn.Level.WARNING,
  message = "This Ekam MVI API is experimental and may evolve in minor releases.",
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
annotation class EkamExperimentalApi

/** Marker contract for immutable UI state snapshots. Always implement as a Kotlin data class. */
interface EkamState

/** Marker contract for user actions and internal async results fed into the Reducer. */
interface EkamIntent

/** Marker contract for one-shot UI events (navigation, snackbars, haptics). */
interface EkamEffect

/**
 * Concurrency execution policy applied per [EkamCommand.concurrencyKey].
 */
enum class ConcurrencyPolicy {
  /** Cancels any in-flight command sharing the same key and starts the newest one. */
  Latest,
  /** Enqueues commands sharing the same key in strict FIFO order. */
  Sequential,
  /** Ignores incoming commands while another command with the same key is still running. */
  Drop,
  /** Executes all commands immediately in parallel without cancelling or blocking peers. */
  Concurrent,
}

/**
 * Declarative exponential-backoff retry configuration for [EkamCommand]s.
 */
data class RetryPolicy(
  val maxAttempts: Int = 3,
  val initialDelayMs: Long = 200L,
  val backoffMultiplier: Double = 2.0,
  val shouldRetry: (Throwable) -> Boolean = { true },
) {
  init {
    require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
    require(initialDelayMs >= 0L) { "initialDelayMs must be >= 0" }
  }
}

/**
 * Typed async side-effect command emitted by a pure [Reducer] and executed by an [EffectHandler].
 */
interface EkamCommand {
  val concurrencyPolicy: ConcurrencyPolicy
    get() = ConcurrencyPolicy.Concurrent

  val concurrencyKey: String
    get() = this::class.simpleName ?: "default"

  val retryPolicy: RetryPolicy?
    get() = null
}

/**
 * Pure, deterministic transition returned by [Reducer.reduce].
 */
data class Transition<S : EkamState, C : EkamCommand, E : EkamEffect>(
  val state: S,
  val commands: List<C> = emptyList(),
  val effects: List<E> = emptyList(),
)

fun <S : EkamState, C : EkamCommand, E : EkamEffect> transition(
  state: S,
  commands: List<C> = emptyList(),
  effects: List<E> = emptyList(),
): Transition<S, C, E> = Transition(state = state, commands = commands, effects = effects)

fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.withCommand(command: C): Transition<S, C, E> =
  Transition(state = this, commands = listOf(command))

fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.withEffect(effect: E): Transition<S, C, E> =
  Transition(state = this, effects = listOf(effect))

fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.noChange(): Transition<S, C, E> =
  Transition(state = this)

/**
 * 100% pure synchronous state transition function. Never perform IO or coroutine launches here.
 */
fun interface Reducer<S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> {
  fun reduce(state: S, intent: I): Transition<S, C, E>
}

/**
 * Isolated asynchronous command executor with centralized error recovery.
 */
interface EffectHandler<C : EkamCommand, I : EkamIntent> {
  suspend fun handle(command: C, emit: suspend (I) -> Unit)

  /**
   * Centralized recovery hook invoked when [handle] throws after exhausting any [RetryPolicy].
   * Returning an [I] feeds a safe error result back into the [Reducer].
   */
  fun onError(command: C, throwable: Throwable): I? = null
}

/** Empty command type for simple pure stores. */
sealed interface NoCommand : EkamCommand

/** Empty effect type for stores without one-shot UI effects. */
sealed interface NoEffect : EkamEffect

/** Standard typed error model shared across Ekam core and platform ports. */
data class EkamError(
  val code: String,
  val message: String,
  val recoverable: Boolean = true,
  val cause: Throwable? = null,
)

/** Functional result wrapper used across platform ports and repositories. */
sealed interface EkamResult<out T> {
  data class Success<T>(val value: T) : EkamResult<T>
  data class Failure(val error: EkamError) : EkamResult<Nothing>

  fun getOrNull(): T? = (this as? Success)?.value
  fun errorOrNull(): EkamError? = (this as? Failure)?.error

  fun <R> map(transform: (T) -> R): EkamResult<R> = when (this) {
    is Success -> Success(transform(value))
    is Failure -> this
  }
}
