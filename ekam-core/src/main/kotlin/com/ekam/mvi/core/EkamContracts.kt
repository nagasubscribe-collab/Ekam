package com.ekam.mvi.core

/**
 * Opt-in marker for Ekam MVI APIs that are still incubating and may evolve in minor releases
 * (such as [TimeTravelObserver], [EkamInspectorRegistry], and [OnDeviceAiContract]).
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
 * (`List`, `Set`, `Map`) so Jetpack Compose stability, structural diffing, and [TimeTravelObserver]
 * scrubbing remain deterministic.
 *
 * @see StrictModeValidator
 */
interface EkamState

/**
 * Marker contract for inputs fed into an [EkamStore]'s [Reducer].
 *
 * Intents represent both external user interactions (e.g., `SearchQueryChanged`, `SubmitClicked`)
 * and internal asynchronous result events emitted back by an [EffectHandler] or [EventSource].
 */
interface EkamIntent

/**
 * Marker contract for ephemeral one-shot UI events (navigation, snackbars, toasts, haptics)
 * delivered at-most-once via a buffered `Channel`.
 *
 * Persistent visual prompts (alert dialogs, offline banners, inline errors) should be modeled in
 * [EkamState] rather than [EkamEffect].
 */
interface EkamEffect

/**
 * Declarative concurrency scheduling strategy applied per [EkamCommand.concurrencyKey] inside
 * [EkamStore].
 *
 * Eliminates manual `Job?` cancellation variables and `AtomicBoolean` double-tap locks.
 */
enum class ConcurrencyPolicy {
  /** Cancels any currently running command sharing the same key and starts the newest one (ideal for search/filters). */
  Latest,

  /** Enqueues commands sharing the same key in a strict FIFO queue without dropping or cancelling peers (ideal for cart quantity mutations). */
  Sequential,

  /** Ignores incoming commands while another command with the same key is in flight (ideal for checkout submission and pagination append). */
  Drop,

  /** Executes all commands immediately in parallel without cancelling or blocking peers (ideal for independent telemetry or reads). */
  Concurrent,
}

/**
 * Declarative exponential-backoff retry configuration attached to an [EkamCommand].
 *
 * When [EffectHandler.handle] throws a non-cancellation exception, [EkamStore] automatically retries
 * up to [maxAttempts] times using [initialDelayMs] multiplied by [backoffMultiplier] on each retry,
 * provided [shouldRetry] returns `true`.
 *
 * @property maxAttempts Total execution attempts including the initial attempt (must be `>= 1`).
 * @property initialDelayMs Delay in milliseconds before the first retry (must be `>= 0`).
 * @property backoffMultiplier Multiplier applied to the delay after each failed attempt.
 * @property shouldRetry Predicate controlling whether a given [Throwable] is eligible for retry.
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
 * Typed asynchronous side-effect command emitted by a pure [Reducer] and executed by an [EffectHandler].
 *
 * Every command declares its own [concurrencyPolicy], grouping [concurrencyKey], and optional [retryPolicy]
 * so concurrency semantics live next to the feature contract and are auditable in the live Inspector.
 */
interface EkamCommand {
  /** Scheduling policy applied among commands sharing the same [concurrencyKey]. Defaults to [ConcurrencyPolicy.Concurrent]. */
  val concurrencyPolicy: ConcurrencyPolicy
    get() = ConcurrencyPolicy.Concurrent

  /** Logical mutex/lane identifier grouping related commands (e.g., `"search"`, `"checkout_submit"`). */
  val concurrencyKey: String
    get() = this::class.simpleName ?: "default"

  /** Optional exponential-backoff retry policy executed automatically by [EkamStore]. Defaults to `null` (no retries). */
  val retryPolicy: RetryPolicy?
    get() = null
}

/**
 * Pure, deterministic output of [Reducer.reduce], atomically combining the next UI [state] with
 * zero or more asynchronous [commands] and one-shot [effects].
 *
 * @param S Immutable [EkamState] type.
 * @param C [EkamCommand] type scheduled on the [EffectHandler].
 * @param E [EkamEffect] type emitted to the UI's buffered effect channel.
 * @property state Next immutable UI state snapshot.
 * @property commands Ordered list of commands to schedule after [state] is committed.
 * @property effects Ordered list of one-shot effects to emit to the UI.
 */
data class Transition<S : EkamState, C : EkamCommand, E : EkamEffect>(
  val state: S,
  val commands: List<C> = emptyList(),
  val effects: List<E> = emptyList(),
)

/**
 * Factory helper constructing a [Transition] with multiple optional [commands] and [effects].
 *
 * @param state Next immutable UI state.
 * @param commands Asynchronous commands to schedule.
 * @param effects One-shot UI effects to emit.
 * @return A new [Transition] combining [state], [commands], and [effects].
 */
fun <S : EkamState, C : EkamCommand, E : EkamEffect> transition(
  state: S,
  commands: List<C> = emptyList(),
  effects: List<E> = emptyList(),
): Transition<S, C, E> = Transition(state = state, commands = commands, effects = effects)

/**
 * Creates a [Transition] containing this state and a single asynchronous [command].
 *
 * @param command Command to schedule on the store's [EffectHandler].
 * @return A [Transition] with `this` as [Transition.state] and `[command]` as [Transition.commands].
 */
fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.withCommand(command: C): Transition<S, C, E> =
  Transition(state = this, commands = listOf(command))

/**
 * Creates a [Transition] containing this state and a single one-shot [effect].
 *
 * @param effect One-shot UI effect to emit to the buffered channel.
 * @return A [Transition] with `this` as [Transition.state] and `[effect]` as [Transition.effects].
 */
fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.withEffect(effect: E): Transition<S, C, E> =
  Transition(state = this, effects = listOf(effect))

/**
 * Creates a pure state-only [Transition] with no scheduled commands and no emitted effects.
 *
 * @return A [Transition] carrying only `this` state.
 */
fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.noChange(): Transition<S, C, E> =
  Transition(state = this)

/**
 * 100% pure, synchronous state transition function at the heart of Ekam MVI.
 *
 * Implementations MUST NOT launch coroutines, perform I/O, read wall-clock time directly, or mutate
 * external objects. Express all side effects declaratively via [Transition.commands] and
 * [Transition.effects].
 *
 * @param S Immutable [EkamState] type.
 * @param I [EkamIntent] type.
 * @param C [EkamCommand] type.
 * @param E [EkamEffect] type.
 */
fun interface Reducer<S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> {
  /**
   * Computes the next [Transition] purely from the current [state] and incoming [intent].
   *
   * @param state Current immutable state snapshot.
   * @param intent Incoming user action or async result intent.
   * @return Deterministic [Transition] holding the next state, commands, and effects.
   */
  fun reduce(state: S, intent: I): Transition<S, C, E>
}

/**
 * Isolated asynchronous command executor invoked by [EkamStore] outside the pure [Reducer].
 *
 * Perform networking, database access, platform port calls, and on-device AI streaming inside
 * [handle], reporting results back into the unidirectional loop via `emit(resultIntent)`.
 *
 * @param C [EkamCommand] type handled by this executor.
 * @param I [EkamIntent] type emitted back to the store.
 */
interface EffectHandler<C : EkamCommand, I : EkamIntent> {
  /**
   * Executes a single asynchronous [command] and sends zero or more result intents via [emit].
   *
   * @param command Command emitted by the [Reducer].
   * @param emit Suspending callback feeding result [EkamIntent]s back into the store.
   */
  suspend fun handle(command: C, emit: suspend (I) -> Unit)

  /**
   * Centralized crash-shield recovery hook invoked when [handle] throws an uncaught [Throwable]
   * after exhausting any configured [EkamCommand.retryPolicy].
   *
   * @param command Command that failed.
   * @param throwable Terminal uncaught exception.
   * @return An optional recovery [EkamIntent] fed back into the [Reducer], or `null` to ignore.
   */
  fun onError(command: C, throwable: Throwable): I? = null
}

/** Marker empty command type for pure synchronous stores such as Tier-1 [ekamStore]. */
sealed interface NoCommand : EkamCommand

/** Marker empty effect type for stores that do not emit one-shot UI effects. */
sealed interface NoEffect : EkamEffect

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
