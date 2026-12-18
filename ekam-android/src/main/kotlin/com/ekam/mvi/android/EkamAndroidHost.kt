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
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStoreConfig
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.core.EventSource
import com.ekam.mvi.core.Loadable
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.platform.EkamNavigator
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamRoute
import kotlinx.coroutines.CoroutineDispatcher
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
   * Creates the Android persistence adapter. Restore is synchronous before store construction;
   * writes are dispatched to [dispatcher] by the core persistence worker.
   */
  fun <S : EkamState> persistence(
    handle: SavedStateHandle,
    saver: StateSaver<S>,
    prefix: String = "ekam_",
    maxBytes: Int = DEFAULT_MAX_BYTES,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
  ): StatePersistence<S> = object : StatePersistence<S> {
    override fun restore(defaultState: S): S =
      this@SavedStateHandleBridge.restore(handle, saver, defaultState, prefix, maxBytes)

    override suspend fun persist(state: S) {
      // State serialization and size validation run on the core IO worker, not on Android Main.
      val prepared = this@SavedStateHandleBridge.prepare(saver, state, prefix, maxBytes)
      withContext(dispatcher) {
        this@SavedStateHandleBridge.apply(handle, prepared)
      }
    }
  }

  private const val DEFAULT_MAX_BYTES = 32 * 1024
  private const val LEGACY_SCHEMA_VERSION = 1
  private const val SCHEMA_VERSION_KEY = "__ekam_schema_version"

  /**
   * Restores a state snapshot from [handle] using [saver]. Data without version metadata is treated
   * as schema version 1 for compatibility with existing Ekam releases.
   *
   * Invalid, oversized, unsupported, future-version, or unmigratable data falls back to [fallback].
   * [onRestoreError] is best-effort diagnostics and cannot prevent fallback recovery.
   */
  fun <S : EkamState> restore(
    handle: SavedStateHandle,
    saver: StateSaver<S>,
    fallback: S,
    prefix: String = "ekam_",
    maxBytes: Int = DEFAULT_MAX_BYTES,
    onRestoreError: (Throwable) -> Unit = {},
  ): S {
    require(maxBytes > 0) { "maxBytes must be positive" }
    return try {
      require(saver.schemaVersion >= 1) { "StateSaver.schemaVersion must be >= 1" }
      val versionKey = "$prefix$SCHEMA_VERSION_KEY"
      val hasVersion = handle.contains(versionKey)
      val saved = buildMap<String, Any?> {
        handle.keys()
          .filter { it.startsWith(prefix) && it != versionKey }
          .forEach { fullKey ->
            put(fullKey.removePrefix(prefix), copySavedValue(handle.get<Any?>(fullKey)))
          }
      }
      if (saved.isEmpty() && !hasVersion) return fallback
      val savedBytes = validateSavedValues(saved, maxBytes.toLong(), prefix)
      val storedVersion = if (hasVersion) {
        handle.get<Int>(versionKey)
          ?: throw IllegalArgumentException("Saved Ekam schema version is not an integer.")
      } else {
        LEGACY_SCHEMA_VERSION
      }
      require(storedVersion >= 1) { "Saved Ekam schema version must be >= 1" }
      val metadataBytes = if (hasVersion) estimateEntryBytes(versionKey, storedVersion) else 0L
      require(savedBytes + metadataBytes <= maxBytes.toLong()) {
        "Saved Ekam state exceeds the configured ${maxBytes} byte budget."
      }
      require(storedVersion <= saver.schemaVersion) {
        "Saved Ekam schema version $storedVersion is newer than supported version ${saver.schemaVersion}."
      }
      val migrated = saver.migrate(storedVersion, saved)
        ?: throw IllegalStateException("No migration from Ekam state schema $storedVersion to ${saver.schemaVersion}.")
      val migratedBytes = validateSavedValues(migrated, maxBytes.toLong(), prefix)
      require(migratedBytes + metadataBytes <= maxBytes.toLong()) {
        "Migrated Ekam state exceeds the configured ${maxBytes} byte budget."
      }
      saver.restore(migrated, fallback)
    } catch (failure: Exception) {
      runCatching { onRestoreError(failure) }
      fallback
    }
  }

  /**
   * Persists only the fields selected by [saver], after validating the complete payload. The default
   * 32 KiB budget is intentionally conservative because SavedStateHandle shares Android's Binder
   * transaction budget with navigation and other saved-state providers.
   *
   * Validation happens before mutating [handle], so oversized or unsupported payloads cannot leave
   * a partially updated Ekam namespace. The schema version is written last.
   */
  private data class PreparedSavedState(
    val prefix: String,
    val versionKey: String,
    val schemaVersion: Int,
    val values: Map<String, Any?>,
  )

  private fun <S : EkamState> prepare(
    saver: StateSaver<S>,
    state: S,
    prefix: String,
    maxBytes: Int,
  ): PreparedSavedState {
    require(maxBytes > 0) { "maxBytes must be positive" }
    require(saver.schemaVersion >= 1) { "StateSaver.schemaVersion must be >= 1" }
    val values = saver.save(state)
    val versionKey = "$prefix$SCHEMA_VERSION_KEY"
    val metadataBytes = estimateEntryBytes(versionKey, saver.schemaVersion)
    validateSavedValues(values, maxBytes.toLong() - metadataBytes, prefix)
    return PreparedSavedState(
      prefix = prefix,
      versionKey = versionKey,
      schemaVersion = saver.schemaVersion,
      values = values.mapValues { (_, value) -> copySavedValue(value) }
        .mapKeys { (key, _) -> "$prefix$key" },
    )
  }

  private fun apply(handle: SavedStateHandle, prepared: PreparedSavedState) {
    val staleKeys = handle.keys().filter {
      it.startsWith(prepared.prefix) && it !in prepared.values && it != prepared.versionKey
    }
    prepared.values.forEach { (fullKey, value) ->
      if (!handle.contains(fullKey) || handle.get<Any?>(fullKey) != value) {
        handle[fullKey] = value
      }
    }
    staleKeys.forEach { handle.remove<Any?>(it) }
    if (handle.get<Int>(prepared.versionKey) != prepared.schemaVersion) {
      handle[prepared.versionKey] = prepared.schemaVersion
    }
  }

  fun <S : EkamState> save(
    handle: SavedStateHandle,
    saver: StateSaver<S>,
    state: S,
    prefix: String = "ekam_",
    maxBytes: Int = DEFAULT_MAX_BYTES,
  ) {
    apply(handle, prepare(saver, state, prefix, maxBytes))
  }

  private fun copySavedValue(value: Any?): Any? = when (value) {
    is ByteArray -> value.copyOf()
    is BooleanArray -> value.copyOf()
    is ShortArray -> value.copyOf()
    is CharArray -> value.copyOf()
    is IntArray -> value.copyOf()
    is FloatArray -> value.copyOf()
    is LongArray -> value.copyOf()
    is DoubleArray -> value.copyOf()
    else -> value
  }

  private fun validateSavedValues(values: Map<String, Any?>, maxBytes: Long, keyPrefix: String): Long {
    require(maxBytes > 0L) { "Saved Ekam state exceeds the configured byte budget." }
    require(SCHEMA_VERSION_KEY !in values) { "'$SCHEMA_VERSION_KEY' is reserved for Ekam metadata." }
    var size = 0L
    values.forEach { (key, value) ->
      require(key.isNotBlank()) { "Saved Ekam state keys must not be blank." }
      size += estimateEntryBytes("$keyPrefix$key", value)
      require(size <= maxBytes) {
        "Saved Ekam state exceeds the configured byte budget."
      }
    }
    return size
  }

  private fun estimateEntryBytes(key: String, value: Any?): Long {
    val keyBytes = key.toByteArray(Charsets.UTF_8).size.toLong() + 8L
    val valueBytes = when (value) {
      null -> 1L
      is Boolean, is Byte -> 1L
      is Short, is Char -> 2L
      is Int, is Float -> 4L
      is Long, is Double -> 8L
      is String -> value.toByteArray(Charsets.UTF_8).size.toLong()
      is ByteArray -> value.size.toLong()
      is BooleanArray -> value.size.toLong()
      is ShortArray -> value.size.toLong() * 2L
      is CharArray -> value.size.toLong() * 2L
      is IntArray -> value.size.toLong() * 4L
      is FloatArray -> value.size.toLong() * 4L
      is LongArray -> value.size.toLong() * 8L
      is DoubleArray -> value.size.toLong() * 8L
      else -> throw IllegalArgumentException(
        "Unsupported SavedStateHandle value type for key '$key': ${value::class.java.name}. " +
          "Use primitive values, strings, or primitive arrays.",
      )
    }
    return keyBytes + valueBytes + 8L
  }
}

/**
 * Base Android ViewModel hosting the canonical Ekam store with lifecycle-bound execution and
 * optional process-death persistence through [SavedStateHandle].
 *
 * @param S Immutable state snapshot type.
 * @param I Intent hierarchy.
 * @param E One-shot effect hierarchy.
 * @param storeName Stable store identifier.
 * @param defaultInitialState Fallback state when no saved snapshot is available.
 * @param savedStateHandle Optional Android saved-state owner.
 * @param stateSaver Platform-neutral persistence contract.
 * @param runtime Immutable, injectable execution environment.
 * @param config Immutable per-store runtime policy.
 * @param eventSources Optional reactive intent sources.
 * @param block Progressive Ekam DSL registering intent handlers.
 */
abstract class EkamViewModel<S : EkamState, I : EkamIntent, E : EkamEffect>(
  storeName: String,
  defaultInitialState: S,
  savedStateHandle: SavedStateHandle? = null,
  stateSaver: StateSaver<S>? = null,
  runtime: EkamRuntime = EkamRuntime(),
  config: EkamStoreConfig = runtime.defaultStoreConfig,
  eventSources: List<EventSource<I>> = emptyList(),
  block: EkamStoreBuilder<S, I, E>.() -> Unit,
) : ViewModel() {

  private val persistence: StatePersistence<S>? =
    if (savedStateHandle != null && stateSaver != null) {
      savedStateHandle.persist(stateSaver, dispatcher = runtime.dispatchers.main)
    } else {
      null
    }

  /** Store instance owned by this ViewModel's lifecycle. */
  val store: EkamStore<S, I, E> = ekamStore(
    name = storeName,
    initialState = defaultInitialState,
    scope = viewModelScope,
    runtime = runtime,
    config = config,
    eventSources = eventSources,
    persistence = persistence,
    block = block,
  )

  /** Convenience delegate forwarding an intent to the store. */
  fun dispatch(intent: I) = store.dispatch(intent)

  override fun onCleared() {
    store.close()
    super.onCleared()
  }
}

/**
 * Creates a StatePersistence adapter backed by this SavedStateHandle.
 *
 * Restore is synchronous; writes are performed on [dispatcher] by the core persistence worker.
 */
fun <S : EkamState> SavedStateHandle.persist(
  saver: StateSaver<S>,
  prefix: String = "ekam_",
  maxBytes: Int = 32 * 1024,
  dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
): StatePersistence<S> = SavedStateHandleBridge.persistence(
  handle = this,
  saver = saver,
  prefix = prefix,
  maxBytes = maxBytes,
  dispatcher = dispatcher,
)

/** Lifecycle-aware Compose state collection helper. */
@Composable
fun <S : EkamState, I : EkamIntent, E : EkamEffect> EkamStore<S, I, E>.collectState(): State<S> =
  state.collectAsStateWithLifecycle()

/** Lifecycle-aware one-shot effect collector. */
@Composable
fun <S : EkamState, I : EkamIntent, E : EkamEffect> EkamStore<S, I, E>.CollectEffects(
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
