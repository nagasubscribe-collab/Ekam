package com.ekam.mvi.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

private val Context.ekamDataStore: DataStore<Preferences> by preferencesDataStore(name = "ekam_platform_prefs")

// ---------------------------------------------------------------------------
// Port 7: Key-Value Preferences (Default: Jetpack DataStore Preferences)
// ---------------------------------------------------------------------------

/**
 * Pluggable Key-Value Preferences port (Port 7). Default: [DataStoreKeyValueStore] (Jetpack DataStore).
 * Swap for EncryptedSharedPreferences, Tink-encrypted DataStore, or MMKV in [EkamPlatform.build].
 */
interface EkamKeyValueStore {
  /** Observes a string preference reactively, emitting [default] when unset. */
  fun observeString(key: String, default: String = ""): Flow<String>

  /** Observes a boolean preference reactively, emitting [default] when unset. */
  fun observeBoolean(key: String, default: Boolean = false): Flow<Boolean>

  /** Observes an integer preference reactively, emitting [default] when unset. */
  fun observeInt(key: String, default: Int = 0): Flow<Int>

  /** Observes a long preference reactively, emitting [default] when unset. */
  fun observeLong(key: String, default: Long = 0L): Flow<Long>

  /** Reads the current string value for [key] or [default]. */
  suspend fun getString(key: String, default: String = ""): String

  /** Reads the current boolean value for [key] or [default]. */
  suspend fun getBoolean(key: String, default: Boolean = false): Boolean

  /** Reads the current integer value for [key] or [default]. */
  suspend fun getInt(key: String, default: Int = 0): Int

  /** Reads the current long value for [key] or [default]. */
  suspend fun getLong(key: String, default: Long = 0L): Long

  /** Persists a string [value] under [key]. */
  suspend fun putString(key: String, value: String)

  /** Persists a boolean [value] under [key]. */
  suspend fun putBoolean(key: String, value: Boolean)

  /** Persists an integer [value] under [key]. */
  suspend fun putInt(key: String, value: Int)

  /** Persists a long [value] under [key]. */
  suspend fun putLong(key: String, value: Long)

  /** Deletes any stored entry associated with [key]. */
  suspend fun remove(key: String)
}

/** Pure JVM in-memory [EkamKeyValueStore] ideal for fast unit tests and ephemeral environments. */
class InMemoryKeyValueStore : EkamKeyValueStore {
  private val data = MutableStateFlow<Map<String, Any>>(emptyMap())

  override fun observeString(key: String, default: String): Flow<String> =
    data.map { (it[key] as? String) ?: default }

  override fun observeBoolean(key: String, default: Boolean): Flow<Boolean> =
    data.map { (it[key] as? Boolean) ?: default }

  override fun observeInt(key: String, default: Int): Flow<Int> =
    data.map { (it[key] as? Int) ?: default }

  override fun observeLong(key: String, default: Long): Flow<Long> =
    data.map { (it[key] as? Long) ?: default }

  override suspend fun getString(key: String, default: String): String =
    (data.value[key] as? String) ?: default

  override suspend fun getBoolean(key: String, default: Boolean): Boolean =
    (data.value[key] as? Boolean) ?: default

  override suspend fun getInt(key: String, default: Int): Int =
    (data.value[key] as? Int) ?: default

  override suspend fun getLong(key: String, default: Long): Long =
    (data.value[key] as? Long) ?: default

  override suspend fun putString(key: String, value: String) {
    data.update { it + (key to value) }
  }

  override suspend fun putBoolean(key: String, value: Boolean) {
    data.update { it + (key to value) }
  }

  override suspend fun putInt(key: String, value: Int) {
    data.update { it + (key to value) }
  }

  override suspend fun putLong(key: String, value: Long) {
    data.update { it + (key to value) }
  }

  override suspend fun remove(key: String) {
    data.update { it - key }
  }
}

/** Production [EkamKeyValueStore] backed by Jetpack Preferences DataStore. */
class DataStoreKeyValueStore(context: Context) : EkamKeyValueStore {
  private val store = context.applicationContext.ekamDataStore

  override fun observeString(key: String, default: String): Flow<String> =
    store.data.map { it[stringPreferencesKey(key)] ?: default }

  override fun observeBoolean(key: String, default: Boolean): Flow<Boolean> =
    store.data.map { it[booleanPreferencesKey(key)] ?: default }

  override fun observeInt(key: String, default: Int): Flow<Int> =
    store.data.map { it[intPreferencesKey(key)] ?: default }

  override fun observeLong(key: String, default: Long): Flow<Long> =
    store.data.map { it[longPreferencesKey(key)] ?: default }

  override suspend fun getString(key: String, default: String): String =
    observeString(key, default).first()

  override suspend fun getBoolean(key: String, default: Boolean): Boolean =
    observeBoolean(key, default).first()

  override suspend fun getInt(key: String, default: Int): Int =
    observeInt(key, default).first()

  override suspend fun getLong(key: String, default: Long): Long =
    observeLong(key, default).first()

  override suspend fun putString(key: String, value: String) {
    store.edit { it[stringPreferencesKey(key)] = value }
  }

  override suspend fun putBoolean(key: String, value: Boolean) {
    store.edit { it[booleanPreferencesKey(key)] = value }
  }

  override suspend fun putInt(key: String, value: Int) {
    store.edit { it[intPreferencesKey(key)] = value }
  }

  override suspend fun putLong(key: String, value: Long) {
    store.edit { it[longPreferencesKey(key)] = value }
  }

  override suspend fun remove(key: String) {
    store.edit {
      it.remove(stringPreferencesKey(key))
      it.remove(booleanPreferencesKey(key))
      it.remove(intPreferencesKey(key))
      it.remove(longPreferencesKey(key))
    }
  }
}

// ---------------------------------------------------------------------------
// Port 8: Feature Flags & Remote Config (Swappable for Firebase Remote Config, LaunchDarkly, Statsig)
// ---------------------------------------------------------------------------

/**
 * Typed definition of a boolean feature flag evaluated through [EkamFeatureFlags].
 *
 * @property key Remote/local flag identifier (e.g., `"roastops_ai_barista_notes"`).
 * @property defaultValue Safe fallback value used when no remote config or QA override is set.
 * @property description Optional human-readable description surfaced in debug QA tooling.
 */
data class BooleanFlag(
  val key: String,
  val defaultValue: Boolean,
  val description: String = "",
)

/**
 * Pluggable Feature Flags & Remote Config port (Port 8). Swap [DefaultFeatureFlags] for Firebase
 * Remote Config, LaunchDarkly, or Statsig inside [EkamPlatform.build].
 */
interface EkamFeatureFlags {
  /** Active local QA overrides keyed by [BooleanFlag.key]. */
  val overrides: StateFlow<Map<String, Boolean>>

  /** Evaluates [flag] synchronously, respecting any active local QA override first. */
  fun isEnabled(flag: BooleanFlag): Boolean

  /** Emits updates whenever the effective value of [flag] changes (suitable for [com.ekam.mvi.core.EventSource]). */
  fun observeFlag(flag: BooleanFlag): Flow<Boolean>

  /** Forces [key] to [value] locally for QA or developer testing. */
  fun setOverride(key: String, value: Boolean)

  /** Removes a local QA override for [key], reverting to remote/default evaluation. */
  fun clearOverride(key: String)
}

/** Default in-memory [EkamFeatureFlags] supporting initial values and live QA overrides. */
class DefaultFeatureFlags(
  initialValues: Map<String, Boolean> = emptyMap(),
) : EkamFeatureFlags {
  private val _overrides = MutableStateFlow(initialValues)
  override val overrides: StateFlow<Map<String, Boolean>> = _overrides.asStateFlow()

  override fun isEnabled(flag: BooleanFlag): Boolean =
    _overrides.value[flag.key] ?: flag.defaultValue

  override fun observeFlag(flag: BooleanFlag): Flow<Boolean> =
    _overrides.map { it[flag.key] ?: flag.defaultValue }

  override fun setOverride(key: String, value: Boolean) {
    _overrides.update { it + (key to value) }
  }

  override fun clearOverride(key: String) {
    _overrides.update { it - key }
  }
}

// ---------------------------------------------------------------------------
// Port 9: A/B Testing & Experimentation (Swappable for Firebase A/B, Statsig, LaunchDarkly, Optimizely)
// ---------------------------------------------------------------------------

/**
 * Strongly typed A/B experiment descriptor parameterized by a closed enum of variants [V].
 *
 * @param V Enum representing all possible experiment treatments.
 * @property key Canonical experiment key used in bucketing and `experiment_exposure` analytics.
 * @property variants Ordered list of eligible variants.
 * @property defaultVariant Safe fallback variant when evaluation cannot determine a bucket.
 * @property description Optional human-readable description for QA tooling.
 */
data class EkamExperiment<V : Enum<V>>(
  val key: String,
  val variants: List<V>,
  val defaultVariant: V,
  val description: String = "",
)

/**
 * Outcome of evaluating an [EkamExperiment] for the current user session.
 *
 * @property experimentKey Key of the evaluated experiment.
 * @property variant Assigned enum treatment.
 * @property isOverridden `true` if forced locally via [EkamExperiments.forceVariant].
 * @property bucketingId Stable anonymous/user ID hashed during assignment.
 */
data class ExperimentAssignment<V : Enum<V>>(
  val experimentKey: String,
  val variant: V,
  val isOverridden: Boolean,
  val bucketingId: String,
)

/**
 * Pluggable A/B Testing & Experimentation port (Port 9). Swap [DefaultEkamExperiments] for Statsig,
 * Optimizely, GrowthBook, LaunchDarkly, or Firebase A/B Testing inside [EkamPlatform.build].
 */
interface EkamExperiments {
  /** Active local QA variant overrides keyed by [EkamExperiment.key]. */
  val overrides: StateFlow<Map<String, String>>

  /**
   * Evaluates [experiment] for the current session and optionally records a deduplicated
   * `experiment_exposure` analytics event when [trackExposure] is `true`.
   */
  fun <V : Enum<V>> evaluate(
    experiment: EkamExperiment<V>,
    trackExposure: Boolean = true,
  ): ExperimentAssignment<V>

  /**
   * Observes [experiment] reactively, re-evaluating whenever the user session or QA overrides change.
   */
  fun <V : Enum<V>> observe(
    experiment: EkamExperiment<V>,
    trackExposure: Boolean = false,
  ): Flow<ExperimentAssignment<V>>

  /** Forces [experiment] to [variant] locally for QA or Compose preview verification. */
  fun <V : Enum<V>> forceVariant(experiment: EkamExperiment<V>, variant: V)

  /** Clears any forced QA override for [experimentKey]. */
  fun clearOverride(experimentKey: String)

  /** Resets in-memory exposure deduplication (useful after sign-out or in tests). */
  fun resetExposureDeduplication()
}

/**
 * Default A/B experimentation engine implementing:
 * - Deterministic FNV-1a sticky hash bucketing on (stableBucketingId + experimentKey)
 * - Automatic deduplicated `experiment_exposure` emission to [EkamAnalytics]
 * - Live QA variant overrides
 */
class DefaultEkamExperiments(
  private val sessionProvider: EkamSessionProvider,
  private val analytics: EkamAnalytics,
) : EkamExperiments {

  private val _overrides = MutableStateFlow<Map<String, String>>(emptyMap())
  override val overrides: StateFlow<Map<String, String>> = _overrides.asStateFlow()

  private val exposedKeys = ConcurrentHashMap.newKeySet<String>()

  override fun <V : Enum<V>> evaluate(
    experiment: EkamExperiment<V>,
    trackExposure: Boolean,
  ): ExperimentAssignment<V> {
    val bucketingId = sessionProvider.session.value.stableBucketingId
    val forcedName = _overrides.value[experiment.key]
    val forced = forcedName?.let { name -> experiment.variants.firstOrNull { it.name == name } }

    val chosen = forced ?: computeStickyVariant(bucketingId, experiment)
    val assignment = ExperimentAssignment(
      experimentKey = experiment.key,
      variant = chosen,
      isOverridden = forced != null,
      bucketingId = bucketingId,
    )

    if (trackExposure) {
      val dedupKey = "${experiment.key}:${chosen.name}:$bucketingId"
      if (exposedKeys.add(dedupKey)) {
        analytics.trackEvent(
          AnalyticsEvent(
            name = "experiment_exposure",
            params = mapOf(
              "experiment_key" to experiment.key,
              "variant" to chosen.name,
              "overridden" to (forced != null),
              "bucketing_id" to bucketingId,
            ),
          ),
        )
      }
    }
    return assignment
  }

  override fun <V : Enum<V>> observe(
    experiment: EkamExperiment<V>,
    trackExposure: Boolean,
  ): Flow<ExperimentAssignment<V>> = combine(
    sessionProvider.session,
    _overrides,
  ) { _, _ ->
    evaluate(experiment, trackExposure = trackExposure)
  }

  override fun <V : Enum<V>> forceVariant(experiment: EkamExperiment<V>, variant: V) {
    _overrides.update { it + (experiment.key to variant.name) }
  }

  override fun clearOverride(experimentKey: String) {
    _overrides.update { it - experimentKey }
  }

  override fun resetExposureDeduplication() {
    exposedKeys.clear()
  }

  private fun <V : Enum<V>> computeStickyVariant(
    bucketingId: String,
    experiment: EkamExperiment<V>,
  ): V {
    if (experiment.variants.isEmpty()) return experiment.defaultVariant
    val input = "$bucketingId:${experiment.key}"
    var hash = 0x811c9dc5.toInt()
    for (ch in input) {
      hash = hash xor ch.code
      hash *= 0x01000193
    }
    val bucket = (hash and 0x7fffffff) % experiment.variants.size
    return experiment.variants[bucket]
  }
}

// ---------------------------------------------------------------------------
// Port 10: Connectivity Monitor (Real ConnectivityManager + Offline Simulator Override)
// ---------------------------------------------------------------------------

/** Active physical network transport reported by [ConnectivityStatus.Online]. */
enum class NetworkTransport { Wifi, Cellular, Ethernet, Other }

/** Current network reachability snapshot emitted by [EkamConnectivity.status]. */
sealed interface ConnectivityStatus {
  /** Device has validated internet capability over [transport]. */
  data class Online(
    val transport: NetworkTransport = NetworkTransport.Wifi,
    val isMetered: Boolean = false,
  ) : ConnectivityStatus

  /** Device is offline (either physically or via [EkamConnectivity.setSimulatedOffline]). */
  data object Offline : ConnectivityStatus
}

/**
 * Pluggable Connectivity Monitor port (Port 10) combining real OS reachability with an optional
 * simulated-offline switch for QA and Lab testing.
 */
interface EkamConnectivity {
  /** Reactive effective connectivity state (respects [isSimulatedOffline]). */
  val status: StateFlow<ConnectivityStatus>

  /** `true` when offline mode is actively simulated via [setSimulatedOffline]. */
  val isSimulatedOffline: StateFlow<Boolean>

  /** Toggles simulated offline mode for testing offline banners and retry flows. */
  fun setSimulatedOffline(offline: Boolean)
}

/** Production [EkamConnectivity] backed by Android's [ConnectivityManager.NetworkCallback]. */
class AndroidConnectivityMonitor(context: Context) : EkamConnectivity {
  private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
  private val _realStatus = MutableStateFlow(readCurrentStatus())
  private val _simulatedOffline = MutableStateFlow(false)
  override val isSimulatedOffline: StateFlow<Boolean> = _simulatedOffline.asStateFlow()

  private val _status = MutableStateFlow(computeEffectiveStatus())
  override val status: StateFlow<ConnectivityStatus> = _status.asStateFlow()

  init {
    runCatching {
      val request = NetworkRequest.Builder()
        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .build()
      cm?.registerNetworkCallback(
        request,
        object : ConnectivityManager.NetworkCallback() {
          override fun onAvailable(network: Network) {
            _realStatus.value = readCurrentStatus()
            _status.value = computeEffectiveStatus()
          }

          override fun onLost(network: Network) {
            _realStatus.value = readCurrentStatus()
            _status.value = computeEffectiveStatus()
          }

          override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _realStatus.value = mapCapabilities(networkCapabilities)
            _status.value = computeEffectiveStatus()
          }
        },
      )
    }
  }

  override fun setSimulatedOffline(offline: Boolean) {
    _simulatedOffline.value = offline
    _status.value = computeEffectiveStatus()
  }

  private fun computeEffectiveStatus(): ConnectivityStatus =
    if (_simulatedOffline.value) ConnectivityStatus.Offline else _realStatus.value

  private fun readCurrentStatus(): ConnectivityStatus {
    val active = cm?.activeNetwork ?: return ConnectivityStatus.Online(NetworkTransport.Wifi, false)
    val caps = cm.getNetworkCapabilities(active) ?: return ConnectivityStatus.Offline
    return mapCapabilities(caps)
  }

  private fun mapCapabilities(caps: NetworkCapabilities): ConnectivityStatus {
    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
      return ConnectivityStatus.Offline
    }
    val transport = when {
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransport.Wifi
      caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransport.Cellular
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransport.Ethernet
      else -> NetworkTransport.Other
    }
    val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    return ConnectivityStatus.Online(transport = transport, isMetered = metered)
  }
}
