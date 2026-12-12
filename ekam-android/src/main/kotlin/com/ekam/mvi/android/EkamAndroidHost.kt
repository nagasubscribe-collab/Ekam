package com.ekam.mvi.android

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EventSource
import com.ekam.mvi.core.Loadable
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.platform.EkamNavigator
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Bridges pure-Kotlin [StateSaver] maps cleanly onto Android [SavedStateHandle] for process-death resilience (ADR-004).
 */
object SavedStateHandleBridge {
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

  fun <S : EkamState> save(
    handle: SavedStateHandle,
    saver: StateSaver<S>,
    state: S,
    prefix: String = "ekam_",
  ) {
    saver.save(state).forEach { (k, v) ->
      handle["$prefix$k"] = v
    }
  }
}

/**
 * Base Android [ViewModel] hosting an [EkamStore] with automatic [SavedStateHandle] persistence
 * and lifecycle-safe cleanup.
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
  enableInspector: Boolean = true,
  enableStrictMode: Boolean = true,
) : ViewModel() {

  private val restoredState: S = if (savedStateHandle != null && stateSaver != null) {
    SavedStateHandleBridge.restore(savedStateHandle, stateSaver, defaultInitialState)
  } else {
    defaultInitialState
  }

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

  fun dispatch(intent: I) = store.dispatch(intent)

  override fun onCleared() {
    store.close()
    super.onCleared()
  }
}

/**
 * One-line lifecycle-aware state collection for Jetpack Compose (ADR-008).
 */
@Composable
fun <S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> EkamStore<S, I, C, E>.collectState(): State<S> =
  state.collectAsStateWithLifecycle()

/**
 * One-line lifecycle-aware one-shot effect collection on Dispatchers.Main.immediate (ADR-002).
 * Guarantees zero lost events across brief configuration changes and zero leaks in background.
 */
@Composable
fun <S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect> EkamStore<S, I, C, E>.CollectEffects(
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  onEffect: suspend (E) -> Unit,
) {
  val lifecycleOwner = LocalLifecycleOwner.current
  LaunchedEffect(this, lifecycleOwner) {
    lifecycleOwner.lifecycle.repeatOnLifecycle(minActiveState) {
      withContext(Dispatchers.Main.immediate) {
        effects.collect { effect -> onEffect(effect) }
      }
    }
  }
}

/**
 * Exhaustive Compose renderer for [Loadable] preventing impossible loading/error UI states.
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
 * Default [EkamNavigator] backed by Jetpack Navigation Compose, keeping feature modules decoupled.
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

val LocalEkamPlatform = compositionLocalOf<EkamPlatform> {
  error("No EkamPlatform provided. Wrap your root UI with CompositionLocalProvider(LocalEkamPlatform provides platform).")
}
