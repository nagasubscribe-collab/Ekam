package com.ekam.mvi.core

/**
 * Test-only compatibility fixtures for exercising the superseded internal runtime. These types
 * are deliberately absent from the published :ekam-core artifact.
 */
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
internal sealed interface NoEffect : EkamEffect
