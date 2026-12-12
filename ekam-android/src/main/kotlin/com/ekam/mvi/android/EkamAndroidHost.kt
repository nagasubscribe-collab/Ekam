package com.ekam.mvi.android

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamRuntimeConfig
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EventSource
import com.ekam.mvi.core.Loadable
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.platform.EkamNavigator
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bridges pure-Kotlin [StateSaver] key-value maps cleanly onto Android's [SavedStateHandle] for
 * R8-safe process-death resilience (ADR-004).
 *
 * Uses a namespace [prefix] (default `"ekam_"`) so persisted Ekam keys never collide with Jetpack
 * Navigation route arguments stored in the same [SavedStateHandle].
 */
object SavedStateHandleBridge {
  /**
   * Restores a state snapshot from [handle] using [saver], returning [fallback] if no keys matching
   * [prefix] have been saved yet.
   *
   * @param handle Android [SavedStateHandle] owned by the hosting [ViewModel].
   * @param saver Feature's pure [StateSaver] implementation.
   * @param fallback Clean default initial state when no prior saved data exists.
   * @param prefix Key prefix isolating Ekam state entries from navigation arguments.
   * @return Restored [EkamState] snapshot or [fallback].
   */
  fun <S : EkamState> restore(
    handle: SavedStateHandle,
    saver: StateSaver<S>,
    fallback: S,
    prefix: String = "ekam_",
  ): S {
    val map = buildMap<String, Any?> {
      handle.keys()
        .filter { it.startsWith(prefix) }
        .forEach { fullKey ->
          put(fullKey.removePrefix(prefix), handle.get<Any?>(fullKey))
        }
    }
    return if (map.isEmpty()) fallback else saver.restore(map, fallback)
  }

  /**
   * Writes compact key-value pairs extracted by [saver] from [state] into [handle] under [prefix].
   *
   * @param handle Target [SavedStateHandle].
   * @param saver Feature's [StateSaver] extracting Binder-safe primitive fields.
   * @param state Current immutable state snapshot.
   * @param prefix Key prefix isolating Ekam state entries.
   */
  fun <S : EkamState> save(
    handle: SavedStateHandle,
    saver: StateSaver<S>,
    state: S,
    prefix: String = "ekam_",
  ) {
    val nextPrefixed = saver.save(state).mapKeys { (k, _) -> "$prefix$k" }
    val staleKeys = handle.keys().filter { it.startsWith(prefix) && it !in nextPrefixed }
    staleKeys.forEach { handle.remove<Any?>(it) }
    nextPrefixed.forEach { (fullKey, value) ->
      if (!handle.contains(fullKey) || handle.get<Any?>(fullKey) != value) {
        handle[fullKey] = value
      }
    }
  }
}

/**
 * Base Android [ViewModel] hosting an [EkamStore] bound to [viewModelScope] with automatic
 * [SavedStateHandle] restoration/persistence and lifecycle-safe cleanup in [onCleared].
 *
 * Works seamlessly with Hilt (`@HiltViewModel`), Koin (`viewModel { }`), or manual `viewModelFactory`.
 *
 * @param S Immutable [EkamState] type.
 * @param I [EkamIntent] type.
 * @param C [EkamCommand] type.
 * @param E [EkamEffect] type.
 * @param storeName Unique identifier for Inspector traces, analytics, and crash breadcrumbs.
 * @param defaultInitialState Clean initial state used when no saved state exists.
 * @param reducer Pure synchronous [Reducer].
 * @param effectHandler Isolated asynchronous [EffectHandler].
 * @param savedStateHandle Optional Android [SavedStateHandle] for process-death persistence.
 * @param stateSaver Optional [StateSaver] paired with [savedStateHandle].
 * @param dispatchers Injectable [EkamDispatchers] bundle.
 * @param clock Injectable [EkamClock].
 * @param bootstrapCommands Optional commands executed automatically when the ViewModel is created.
 * @param eventSources External reactive [EventSource] streams.
 * @param observers Cross-cutting [StoreObserver]s (e.g., `platform.defaultObservers()`).
 * @param enableInspector Enables [com.ekam.mvi.core.TimeTravelObserver] registration.
 * @param enableStrictMode Enables [com.ekam.mvi.core.StrictModeValidator] guards.
 */
abstract class EkamViewModel<S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect>(
  storeName: String,
  defaultInitialState: S,
  reducer: Reducer<S, I, C, E>,
  effectHandler: EffectHandler<C, I>,
  savedStateHandle: SavedStateHandle? = null,
  stateSaver: StateSaver<S>? = null,
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  clock: EkamClock = SystemEkamClock,
  bootstrapCommands: List<C> = emptyList(),
  eventSources: List<EventSource<I>> = emptyList(),
  observers: List<StoreObserver> = emptyList(),
  enableInspector: Boolean = EkamRuntimeConfig.enableInspectorByDefault,
  enableStrictMode: Boolean = EkamRuntimeConfig.enableStrictModeByDefault,
) : ViewModel() {

  private val restoredState: S = if (savedStateHandle != null && stateSaver != null) {
    SavedStateHandleBridge.restore(savedStateHandle, stateSaver, defaultInitialState)
  } else {
    defaultInitialState
  }

  /** Hosted [EkamStore] instance surviving configuration changes across the [ViewModel] lifecycle. */
  val store: EkamStore<S, I, C, E> = EkamStore(
    name = storeName,
    initialState = restoredState,
    reducer = reducer,
    effectHandler = effectHandler,
    parentScope = viewModelScope,
    dispatchers = dispatchers,
    clock = clock,
    bootstrapCommands = bootstrapCommands,
    eventSources = eventSources,
    observers = observers,
    enableInspector = enableInspector,
    enableStrictMode = enableStrictMode,
    onStatePersisted = if (savedStateHandle != null && stateSaver != null) {
      { nextState -> SavedStateHandleBridge.save(savedStateHandle, stateSaver, nextState) }
    } else {
      null
    },
  )

  /** Convenience delegate forwarding [intent] directly to [EkamStore.dispatch]. */
  fun dispatch(intent: I) = store.dispatch(intent)

  override fun onCleared() {
    store.close()
    super.onCleared()
  }
}

/**
 * One-line lifecycle-aware state collection helper for Jetpack Compose (ADR-008).
 *
 * Delegates to `collectAsStateWithLifecycle()` so upstream [com.ekam.mvi.core.SubscriptionMode.WhileSubscribed]
 * event sources pause cleanly when the UI enters the background.
 *
 * @return Compose [State] holding the latest immutable [EkamState] snapshot.
 */
@Composable
fun <S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> EkamStore<S, I, C, E>.collectState(): State<S> =
  state.collectAsStateWithLifecycle()

/**
 * One-line lifecycle-aware one-shot effect collector running on [Dispatchers.Main.immediate] (ADR-002).
 *
 * Guarantees at-most-once delivery with zero lost events across brief configuration changes and
 * zero emissions while the Activity/Fragment is stopped in the background.
 *
 * @param minActiveState Minimum [Lifecycle.State] required to collect effects (defaults to [Lifecycle.State.STARTED]).
 * @param onEffect Suspending handler invoked once per emitted [EkamEffect].
 */
@Composable
fun <S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> EkamStore<S, I, C, E>.CollectEffects(
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  onEffect: suspend (E) -> Unit,
) {
  val lifecycleOwner = LocalLifecycleOwner.current
  val currentOnEffect by rememberUpdatedState(onEffect)
  LaunchedEffect(this, lifecycleOwner) {
    lifecycleOwner.lifecycle.repeatOnLifecycle(minActiveState) {
      withContext(Dispatchers.Main.immediate) {
        effects.collect { effect -> currentOnEffect(effect) }
      }
    }
  }
}

/**
 * Exhaustive Jetpack Compose renderer for [Loadable] preventing impossible loading/error UI states
 * while exposing stale-while-revalidate `previous` data during refresh or retry.
 *
 * @param T Loaded content type.
 * @param loadable Current [Loadable] state from the store.
 * @param onIdle Composable displayed when [loadable] is [Loadable.Idle].
 * @param onLoading Composable displayed when [loadable] is [Loadable.Loading], receiving optional `previous` data.
 * @param onFailure Composable displayed when [loadable] is [Loadable.Failure], receiving the [EkamError] and optional `previous` data.
 * @param onSuccess Composable displayed when [loadable] is [Loadable.Success].
 */
@Composable
fun <T> RenderLoadable(
  loadable: Loadable<T>,
  onIdle: @Composable () -> Unit = {},
  onLoading: @Composable (previous: T?) -> Unit,
  onFailure: @Composable (error: EkamError, previous: T?) -> Unit,
  onSuccess: @Composable (data: T) -> Unit,
) {
  when (loadable) {
    Loadable.Idle -> onIdle()
    is Loadable.Loading -> onLoading(loadable.previous)
    is Loadable.Failure -> onFailure(loadable.error, loadable.previous)
    is Loadable.Success -> onSuccess(loadable.data)
  }
}

/**
 * Default [EkamNavigator] implementation backed by Jetpack Navigation Compose ([NavHostController]),
 * decoupling `:feature:*` modules from direct `NavHostController` references.
 *
 * @property navController Underlying Jetpack Navigation controller managed by `:app`.
 */
class ComposeEkamNavigator(
  private val navController: NavHostController,
) : EkamNavigator {
  override fun navigate(route: EkamRoute, popUpToRoute: String?, inclusive: Boolean) {
    navController.navigate(route.route) {
      launchSingleTop = true
      if (popUpToRoute != null) {
        popUpTo(popUpToRoute) { this.inclusive = inclusive }
      }
    }
  }

  override fun popBackStack(): Boolean = navController.popBackStack()

  override fun openDeepLink(uri: String): Boolean = runCatching {
    navController.navigate(Uri.parse(uri))
    true
  }.getOrDefault(false)
}

/**
 * CompositionLocal providing the active [EkamPlatform] service registry to Jetpack Compose trees.
 *
 * Wrap your root Composable with `CompositionLocalProvider(LocalEkamPlatform provides platform) { ... }`.
 */
val LocalEkamPlatform = compositionLocalOf<EkamPlatform> {
  error("No EkamPlatform provided. Wrap your root UI with CompositionLocalProvider(LocalEkamPlatform provides platform).")
}
