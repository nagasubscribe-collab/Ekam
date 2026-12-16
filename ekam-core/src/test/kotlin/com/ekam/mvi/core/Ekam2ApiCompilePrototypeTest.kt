package com.ekam.mvi.core

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Compile-only API spike for the ratified Ekam 2.0 authoring model.
 *
 * This stays in test sources: it checks Kotlin inference and DSL ergonomics without publishing
 * a placeholder API or pretending this prototype is backed by the production runtime.
 */
class Ekam2ApiCompilePrototypeTest {
  @Test
  fun progressiveDslInfersStateIntentAndEffectTypes() {
    val store = prototypeStore<CounterState, CounterIntent, CounterEffect>(
      initialState = CounterState(),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
      on<CounterIntent.LoadRequested> {
        reduce { copy(loading = true) }
        runAsync(key = "counter-load", policy = PrototypeConcurrency.Latest) {
          send(CounterIntent.Loaded(42))
        }
      }
      on<CounterIntent.Loaded> { intent ->
        reduce { copy(value = intent.value, loading = false) }
        effect(CounterEffect.Updated)
      }
    }
    assertEquals(CounterState(), store.initialState)
    assertEquals(3, store.registeredHandlerCount)
  }

  @Test
  fun oneFactorySignatureAvoidsErasedOverloadCollisions() {
    val withoutEffects = prototypeStore<CounterState, CounterIntent, CounterEffect>(
      initialState = CounterState(),
    ) {
      on<CounterIntent.Increment> { reduce { copy(value = value + 1) } }
    }
    assertEquals(1, withoutEffects.registeredHandlerCount)
  }
}

private data class CounterState(val value: Int = 0, val loading: Boolean = false)
private sealed interface CounterIntent {
  data object Increment : CounterIntent
  data object LoadRequested : CounterIntent
  data class Loaded(val value: Int) : CounterIntent
}
private sealed interface CounterEffect { data object Updated : CounterEffect }
private enum class PrototypeConcurrency { Latest, Sequential, Drop, Concurrent }
private class PrototypeTaskScope<I> { fun send(intent: I) = Unit }
private class PrototypeTransitionScope<S, I, E>(initial: S) {
  var state: S = initial
    private set
  fun reduce(transform: S.() -> S) { state = state.transform() }
  fun effect(value: E) = Unit
  fun runAsync(
    key: String,
    policy: PrototypeConcurrency,
    block: suspend PrototypeTaskScope<I>.() -> Unit,
  ) = Unit
}
private class PrototypeStore<S, I, E>(val initialState: S, val registeredHandlerCount: Int)
private class PrototypeStoreBuilder<S, I, E> {
  @PublishedApi
  internal val handlers = mutableListOf<(PrototypeTransitionScope<S, I, E>, I) -> Unit>()
  inline fun <reified SubIntent : I> on(
    noinline block: PrototypeTransitionScope<S, I, E>.(SubIntent) -> Unit,
  ) {
    handlers += { scope, intent -> if (intent is SubIntent) scope.block(intent) }
  }
  fun build(initialState: S): PrototypeStore<S, I, E> =
    PrototypeStore(initialState, handlers.size)
}
private fun <S, I, E> prototypeStore(
  initialState: S,
  block: PrototypeStoreBuilder<S, I, E>.() -> Unit,
): PrototypeStore<S, I, E> {
  val builder = PrototypeStoreBuilder<S, I, E>().apply(block)
  return builder.build(initialState)
}
