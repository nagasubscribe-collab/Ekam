package com.ekam.mvi.core

import kotlinx.coroutines.CoroutineScope

/**
 * Ergonomic builder scope for lightweight [SimpleEkamStore] screens (ADR-008 Two-Tier Ergonomics).
 * Compiles down to the exact same pure [Transition] & [EkamStore] runtime with ~60% less ceremony.
 */
class SimpleTransitionScope<S : EkamState, E : EkamEffect>(
  private var currentState: S,
) {
  private val emittedEffects = mutableListOf<E>()

  val state: S
    get() = currentState

  fun reduce(transform: S.() -> S) {
    currentState = currentState.transform()
  }

  fun emitEffect(effect: E) {
    emittedEffects += effect
  }

  internal fun build(): Transition<S, NoCommand, E> =
    Transition(state = currentState, commands = emptyList(), effects = emittedEffects.toList())
}

class SimpleStoreBuilder<S : EkamState, I : EkamIntent, E : EkamEffect> {
  @PublishedApi
  internal val handlers = mutableMapOf<Class<out I>, SimpleTransitionScope<S, E>.(I) -> Unit>()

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
 * Lightweight two-tier MVI store for simple screens (settings, configurators, forms)
 * that still inherit Time-Travel, Analytics, StrictMode, and SavedStateHandle automatically.
 */
fun <S : EkamState, I : EkamIntent, E : EkamEffect> ekamStore(
  name: String,
  initialState: S,
  scope: CoroutineScope,
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  clock: EkamClock = SystemEkamClock,
  eventSources: List<EventSource<I>> = emptyList(),
  observers: List<StoreObserver> = emptyList(),
  enableInspector: Boolean = true,
  enableStrictMode: Boolean = true,
  onStatePersisted: ((S) -> Unit)? = null,
  block: SimpleStoreBuilder<S, I, E>.() -> Unit,
): EkamStore<S, I, NoCommand, E> {
  val builder = SimpleStoreBuilder<S, I, E>().apply(block)
  return EkamStore(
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
