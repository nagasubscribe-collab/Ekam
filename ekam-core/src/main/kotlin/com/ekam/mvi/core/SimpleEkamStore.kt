package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineScope

/**
 * Receiver DSL scope passed to [SimpleStoreBuilder.on] handlers inside Tier-1 [legacyEkamStore] definitions.
 *
 * Accumulates synchronous state reductions via [reduce] and one-shot UI effects via [emitEffect],
 * compiling down to the exact same pure [Transition] executed by [EkamStore].
 *
 * @param S Immutable [EkamState] type.
 * @param E One-shot [EkamEffect] type.
 */
internal class SimpleTransitionScope<S : EkamState, E : EkamEffect>(
  private var currentState: S,
) {
  private val emittedEffects = mutableListOf<E>()

  /** Current immutable state snapshot within this handler block (reflects prior [reduce] calls). */
  val state: S
    get() = currentState

  /**
   * Updates the transition's state by applying a pure [transform] function to [state].
   *
   * @param transform Pure receiver lambda returning the next immutable state.
   */
  fun reduce(transform: S.() -> S) {
    currentState = currentState.transform()
  }

  /**
   * Enqueues a one-shot [effect] to be emitted on the store's buffered effect channel.
   *
   * @param effect One-shot UI event to deliver once.
   */
  fun emitEffect(effect: E) {
    emittedEffects += effect
  }

  internal fun build(): Transition<S, NoCommand, E> =
    Transition(state = currentState, commands = emptyList(), effects = emittedEffects.toList())
}

/**
 * Declarative intent-handler registry backing the Tier-1 [legacyEkamStore] DSL (ADR-008).
 *
 * @param S Immutable [EkamState] type.
 * @param I Base [EkamIntent] sealed hierarchy.
 * @param E One-shot [EkamEffect] type.
 */
internal class SimpleStoreBuilder<S : EkamState, I : EkamIntent, E : EkamEffect> {
  @PublishedApi
  internal val handlers = mutableMapOf<Class<out I>, SimpleTransitionScope<S, E>.(I) -> Unit>()

  /**
   * Registers a synchronous transition handler for intents of type [SubIntent].
   *
   * @param SubIntent Specific [EkamIntent] subtype handled by [block].
   * @param block Transition block invoking [SimpleTransitionScope.reduce] and/or [SimpleTransitionScope.emitEffect].
   */
  @Suppress("UNCHECKED_CAST")
  inline fun <reified SubIntent : I> on(
    noinline block: SimpleTransitionScope<S, E>.(SubIntent) -> Unit,
  ) {
    handlers[SubIntent::class.java] = { intent -> block(intent as SubIntent) }
  }

  internal fun buildReducer(): Reducer<S, I, NoCommand, E> {
    val snapshot = handlers.toMap()
    return Reducer { state, intent ->
      val scope = SimpleTransitionScope<S, E>(state)
      val handler = snapshot[intent::class.java]
        ?: snapshot.entries.firstOrNull { (key, _) -> key.isInstance(intent) }?.value
      handler?.invoke(scope, intent)
      scope.build()
    }
  }
}

/**
 * Tier-1 lightweight MVI store builder for simple screens, filters, toggles, and reusable child
 * widgets with ~60% less boilerplate than a full `Reducer` + `EffectHandler` setup.
 *
 * Returns a standard [EkamStore] (`C = NoCommand`), so it seamlessly inherits Time-Travel
 * inspection, [StrictModeValidator], [EventSource]s, [EkamStore.connectChildStore], and `StateSaver`.
 *
 * @param name Unique store identifier for Inspector and telemetry hooks.
 * @param initialState Initial immutable state snapshot.
 * @param scope Owning [CoroutineScope] (e.g., `viewModelScope`).
 * @param dispatchers Injectable [EkamDispatchers] bundle.
 * @param clock Injectable [EkamClock] for deterministic timestamps.
 * @param eventSources Optional reactive [EventSource] streams feeding intents into the store.
 * @param observers Optional read-only [StoreObserver] hooks.
 * @param enableInspector Enables [TimeTravelObserver] and [EkamInspectorRegistry] registration.
 * @param enableStrictMode Enables [StrictModeValidator] immutability checks.
 * @param onStatePersisted Optional persistence callback invoked after every state update.
 * @param block DSL block registering intent handlers via [SimpleStoreBuilder.on].
 * @return A configured [EkamStore] ready to collect in Compose or compose via [EkamStore.connectChildStore].
 */
internal fun <S : EkamState, I : EkamIntent, E : EkamEffect> legacyEkamStore(
  name: String,
  initialState: S,
  scope: CoroutineScope,
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  clock: EkamClock = SystemEkamClock,
  eventSources: List<EventSource<I>> = emptyList(),
  observers: List<StoreObserver> = emptyList(),
  enableInspector: Boolean = EkamRuntimeConfig.enableInspectorByDefault,
  enableStrictMode: Boolean = EkamRuntimeConfig.enableStrictModeByDefault,
  onStatePersisted: ((S) -> Unit)? = null,
  block: SimpleStoreBuilder<S, I, E>.() -> Unit,
): LegacyEkamStore<S, I, NoCommand, E> {
  val builder = SimpleStoreBuilder<S, I, E>().apply(block)
  return LegacyEkamStore(
    name = name,
    initialState = initialState,
    reducer = builder.buildReducer(),
    parentScope = scope,
    dispatchers = dispatchers,
    clock = clock,
    eventSources = eventSources,
    observers = observers,
    enableInspector = enableInspector,
    enableStrictMode = enableStrictMode,
    onStatePersisted = onStatePersisted,
  )
}
