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
 * Global runtime configuration controlling default debug tooling across all newly constructed
 * [EkamStore] and `EkamViewModel` instances.
 *
 * Call `EkamRuntimeConfig.configure(isDebug = BuildConfig.DEBUG)` once in `Application.onCreate()`
 * so release builds incur zero Time-Travel snapshot retention, diff parsing, or StrictMode reflection
 * overhead while debug builds keep full live observability enabled.
 */
internal object EkamRuntimeConfig {
  /** Default value for [EkamStore]'s `enableInspector` parameter when not explicitly overridden. */
  @Volatile
  var enableInspectorByDefault: Boolean = true

  /** Default value for [EkamStore]'s `enableStrictMode` parameter when not explicitly overridden. */
  @Volatile
  var enableStrictModeByDefault: Boolean = true

  /**
   * Configures both debug flags together from the host app's build type (e.g. `BuildConfig.DEBUG`).
   *
   * @param isDebug `true` to enable Inspector & StrictMode by default; `false` for zero-overhead release builds.
   */
  fun configure(isDebug: Boolean) {
    enableInspectorByDefault = isDebug
    enableStrictModeByDefault = isDebug
  }
}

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
 * delivered at-most-once through the store's lossless in-process effect queue.
 *
 * Effects are queued until consumed or until the store is closed. The queue is intentionally
 * single-consumer: multiple collectors compete for events rather than each receiving a broadcast
 * copy. Applications should install one lifecycle-aware collector (for example,
 * `store.CollectEffects { ... }`) and should not use effects for durable application data.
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
  /**
   * Cancels the active coroutine for the same key and starts the newest command.
   * Cancellation propagates through the EffectHandler coroutine; underlying I/O is stopped only
   * when its client or adapter cooperates with coroutine cancellation.
   */
  Latest,

  /**
   * Queues commands sharing the same key in the order their transitions are processed and runs
   * them one at a time (FIFO). Closing the store cancels the worker and discards queued commands.
   */
  Sequential,

  /** Ignores incoming commands while another command with the same key is active; dropped commands are not queued. */
  Drop,

  /** Executes every command immediately in an independent coroutine; no ordering is guaranteed. */
  Concurrent,
}

/**
 * Declarative exponential-backoff retry configuration attached to an [EkamCommand].
 *
 * When [EffectHandler.handle] throws a non-cancellation exception, [EkamStore] automatically retries
 * up to [maxAttempts] times using [initialDelayMs] multiplied by [backoffMultiplier] (capped at
 * [maxDelayMs] with optional [jitterFactor]) on each retry, provided [shouldRetry] returns `true`.
 *
 * By default, [shouldRetry] retries only [EkamErrorException] instances explicitly marked
 * `recoverable = true`. Other exceptions (including programming errors) are not retried unless
 * an application supplies a custom [shouldRetry] predicate.
 *
 * Migration note: applications that previously retried transport exceptions by default must
 * now provide a custom predicate (for example, retrying selected `IOException` or timeout types).
 * Keep the predicate narrow so non-idempotent commands are not repeated accidentally.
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
 * Typed asynchronous side-effect command emitted by a pure [Reducer] and executed by an [EffectHandler].
 *
 * Every command declares its own [concurrencyPolicy], grouping [concurrencyKey], and optional [retryPolicy]
 * so concurrency semantics live next to the feature contract and are auditable in the live Inspector.
 */
internal interface EkamCommand {
  /** Scheduling policy applied among commands sharing the same [concurrencyKey]. Defaults to [ConcurrencyPolicy.Concurrent]. */
  val concurrencyPolicy: ConcurrencyPolicy
    get() = ConcurrencyPolicy.Concurrent

  /**
   * Logical mutex/lane identifier grouping related commands (e.g., `"search"`, `"checkout_submit"`).
   *
   * Defaults to the fully-qualified runtime class name (`this::class.java.name`) so distinct
   * commands remain collision-free even under aggressive R8 obfuscation without requiring `-keep` rules.
   */
  val concurrencyKey: String
    get() = this::class.java.name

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
internal data class Transition<S : EkamState, C : EkamCommand, E : EkamEffect>(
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
internal fun <S : EkamState, C : EkamCommand, E : EkamEffect> transition(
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
internal fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.withCommand(command: C): Transition<S, C, E> =
  Transition(state = this, commands = listOf(command))

/**
 * Creates a [Transition] containing this state and a single one-shot [effect].
 *
 * @param effect One-shot UI effect to emit to the buffered channel.
 * @return A [Transition] with `this` as [Transition.state] and `[effect]` as [Transition.effects].
 */
internal fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.withEffect(effect: E): Transition<S, C, E> =
  Transition(state = this, effects = listOf(effect))

/**
 * Creates a pure state-only [Transition] with no scheduled commands and no emitted effects.
 *
 * @return A [Transition] carrying only `this` state.
 */
internal fun <S : EkamState, C : EkamCommand, E : EkamEffect> S.noChange(): Transition<S, C, E> =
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
internal fun interface Reducer<S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> {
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
internal interface EffectHandler<C : EkamCommand, I : EkamIntent> {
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
internal sealed interface NoCommand : EkamCommand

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
 * Exception wrapper carrying a structured [EkamError] so [EffectHandler]s consuming [EkamResult]
 * can opt into [EkamStore]'s declarative [RetryPolicy] and [EffectHandler.onError] pipeline.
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
   * Ideal inside [EffectHandler.handle] when you want [EkamCommand.retryPolicy] and
   * [EffectHandler.onError] to handle recoverable failures automatically.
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
