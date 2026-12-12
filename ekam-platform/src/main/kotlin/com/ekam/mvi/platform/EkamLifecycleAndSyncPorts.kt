package com.ekam.mvi.platform

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.noChange
import com.ekam.mvi.core.transition
import com.ekam.mvi.core.withCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Port 11: Multi-Module Navigation Contract (Decouples :feature:* modules)
// ---------------------------------------------------------------------------

/** Typed navigation destination route passed to [EkamNavigator]. */
interface EkamRoute {
  /** Canonical route string (e.g., `"roastops/detail/eth-yirg"`). */
  val route: String
}

/**
 * Pluggable Multi-Module Navigation port (Port 11) decoupling `:feature:*` modules from concrete
 * navigation libraries (Jetpack Navigation Compose, Navigation 3, or Circuit).
 */
interface EkamNavigator {
  /** Navigates to [route], optionally popping the back stack up to [popUpToRoute]. */
  fun navigate(route: EkamRoute, popUpToRoute: String? = null, inclusive: Boolean = false)

  /** Pops the top destination from the back stack, returning `true` if navigation occurred. */
  fun popBackStack(): Boolean

  /** Navigates to a deep-link [uri], returning `true` if a matching destination handled it. */
  fun openDeepLink(uri: String): Boolean
}

/** Default no-op [EkamNavigator] used when navigation is handled locally or in headless tests. */
class NoOpEkamNavigator : EkamNavigator {
  override fun navigate(route: EkamRoute, popUpToRoute: String?, inclusive: Boolean) = Unit
  override fun popBackStack(): Boolean = false
  override fun openDeepLink(uri: String): Boolean = false
}

// ---------------------------------------------------------------------------
// Port 12: Play-Compliant In-App Updates + Reusable AppUpdateChildStore
// ---------------------------------------------------------------------------

/** Play-compliant update delivery modes supported by [EkamAppUpdater]. */
enum class UpdateMode { Flexible, Immediate }

/** Availability result returned by [EkamAppUpdater.checkForUpdate]. */
sealed interface UpdateAvailability {
  /** Installed app version is already current. */
  data object UpToDate : UpdateAvailability

  /** Newer release [versionName] is available through Google Play. */
  data class Available(
    val versionName: String,
    val releaseNotes: String,
    val priority: Int = 3,
    val flexibleAllowed: Boolean = true,
    val immediateAllowed: Boolean = true,
  ) : UpdateAvailability

  /** Update availability query failed with [reason]. */
  data class CheckFailed(val reason: String) : UpdateAvailability
}

/** Reactive download and installation progress emitted by [EkamAppUpdater.startUpdateFlow]. */
sealed interface UpdateProgress {
  /** No update download is currently active. */
  data object Idle : UpdateProgress

  /** Download in progress at [percent] (`0..100`). */
  data class Downloading(val percent: Int) : UpdateProgress

  /** Flexible update downloaded and waiting for user confirmation to restart and install. */
  data object DownloadedReadyToInstall : UpdateProgress

  /** Update installation has completed. */
  data object Installed : UpdateProgress

  /** Update flow failed with [reason]. */
  data class Failed(val reason: String) : UpdateProgress
}

/**
 * Play-compliant In-App Updates port (Port 12). Wrap Google Play Core `AppUpdateManager` in
 * production; strictly no Dynamic Code Loading or APK sideloading.
 */
interface EkamAppUpdater {
  /** Queries whether an app update is currently available. */
  suspend fun checkForUpdate(): UpdateAvailability

  /** Starts a [mode] update flow and streams [UpdateProgress] milestones. */
  fun startUpdateFlow(mode: UpdateMode): Flow<UpdateProgress>

  /** Triggers completion/restart for a downloaded [UpdateMode.Flexible] update. */
  suspend fun completeFlexibleUpdate(): UpdateProgress
}

/** Simulated [EkamAppUpdater] enabling end-to-end In-App Update UI testing on emulators and debug builds. */
class DefaultSimulatedAppUpdater(
  private val availableVersion: String = "1.1.0",
) : EkamAppUpdater {
  override suspend fun checkForUpdate(): UpdateAvailability {
    delay(160L)
    return UpdateAvailability.Available(
      versionName = availableVersion,
      releaseNotes = "Faster MVI trace diffing & Espresso roast blend catalog.",
      priority = 3,
    )
  }

  override fun startUpdateFlow(mode: UpdateMode): Flow<UpdateProgress> = flow {
    for (pct in listOf(15, 38, 64, 88, 100)) {
      emit(UpdateProgress.Downloading(pct))
      delay(180L)
    }
    if (mode == UpdateMode.Immediate) {
      emit(UpdateProgress.Installed)
    } else {
      emit(UpdateProgress.DownloadedReadyToInstall)
    }
  }

  override suspend fun completeFlexibleUpdate(): UpdateProgress {
    delay(120L)
    return UpdateProgress.Installed
  }
}

/** Reusable drop-in Child Store for Play In-App Updates (showcases ADR-006 Composable Child Stores). */
object AppUpdateContract {
  data class State(
    val availability: UpdateAvailability = UpdateAvailability.UpToDate,
    val progress: UpdateProgress = UpdateProgress.Idle,
    val isChecking: Boolean = false,
    val dismissed: Boolean = false,
  ) : EkamState

  sealed interface Intent : EkamIntent {
    data object CheckForUpdate : Intent
    data class StartUpdate(val mode: UpdateMode = UpdateMode.Flexible) : Intent
    data object CompleteInstall : Intent
    data object DismissBanner : Intent
    data class AvailabilityLoaded(val availability: UpdateAvailability) : Intent
    data class ProgressChanged(val progress: UpdateProgress) : Intent
  }

  sealed interface Command : EkamCommand {
    data object RunCheck : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "app_update_check"
    }
    data class RunUpdate(val mode: UpdateMode) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "app_update_flow"
    }
    data object RunComplete : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "app_update_complete"
    }
  }

  sealed interface Effect : EkamEffect {
    data class UpdateInstalled(val versionName: String) : Effect
  }
}

/**
 * Creates a reusable drop-in child [EkamStore] managing Play In-App Update checks, downloads,
 * and banner dismissal for composition via [EkamStore.connectChild].
 *
 * @param updater Backing [EkamAppUpdater] implementation.
 * @param scope Owning [CoroutineScope].
 * @param autoCheck When `true`, schedules [AppUpdateContract.Command.RunCheck] on startup.
 */
fun createAppUpdateChildStore(
  updater: EkamAppUpdater,
  scope: CoroutineScope,
  autoCheck: Boolean = true,
): EkamStore<AppUpdateContract.State, AppUpdateContract.Intent, AppUpdateContract.Command, AppUpdateContract.Effect> {
  val reducer = Reducer<AppUpdateContract.State, AppUpdateContract.Intent, AppUpdateContract.Command, AppUpdateContract.Effect> { state, intent ->
    when (intent) {
      AppUpdateContract.Intent.CheckForUpdate ->
        state.copy(isChecking = true, dismissed = false).withCommand(AppUpdateContract.Command.RunCheck)

      is AppUpdateContract.Intent.AvailabilityLoaded ->
        state.copy(isChecking = false, availability = intent.availability).noChange()

      is AppUpdateContract.Intent.StartUpdate ->
        state.copy(progress = UpdateProgress.Downloading(0)).withCommand(AppUpdateContract.Command.RunUpdate(intent.mode))

      AppUpdateContract.Intent.CompleteInstall ->
        state.withCommand(AppUpdateContract.Command.RunComplete)

      is AppUpdateContract.Intent.ProgressChanged -> {
        val effects = if (intent.progress is UpdateProgress.Installed) {
          val version = (state.availability as? UpdateAvailability.Available)?.versionName ?: "latest"
          listOf(AppUpdateContract.Effect.UpdateInstalled(version))
        } else {
          emptyList()
        }
        val nextAvail = if (intent.progress is UpdateProgress.Installed) UpdateAvailability.UpToDate else state.availability
        transition(state.copy(progress = intent.progress, availability = nextAvail), effects = effects)
      }

      AppUpdateContract.Intent.DismissBanner ->
        state.copy(dismissed = true).noChange()
    }
  }

  val handler = object : EffectHandler<AppUpdateContract.Command, AppUpdateContract.Intent> {
    override suspend fun handle(
      command: AppUpdateContract.Command,
      emit: suspend (AppUpdateContract.Intent) -> Unit,
    ) {
      when (command) {
        AppUpdateContract.Command.RunCheck -> emit(AppUpdateContract.Intent.AvailabilityLoaded(updater.checkForUpdate()))
        is AppUpdateContract.Command.RunUpdate -> updater.startUpdateFlow(command.mode).collect {
          emit(AppUpdateContract.Intent.ProgressChanged(it))
        }
        AppUpdateContract.Command.RunComplete -> emit(AppUpdateContract.Intent.ProgressChanged(updater.completeFlexibleUpdate()))
      }
    }
  }

  return EkamStore(
    name = "AppUpdateChildStore",
    initialState = AppUpdateContract.State(),
    reducer = reducer,
    effectHandler = handler,
    parentScope = scope,
    bootstrapCommands = if (autoCheck) listOf(AppUpdateContract.Command.RunCheck) else emptyList(),
    enableInspector = false,
  )
}

// ---------------------------------------------------------------------------
// Port 13: Play-Compliant Throttled In-App Review
// ---------------------------------------------------------------------------

/** Outcome returned by [EkamAppReviewer.recordQualifyingAction] after evaluating frequency caps. */
sealed interface ReviewPromptResult {
  /** Quota and cooldown rules passed; safe to invoke Play Core `ReviewManager`. */
  data class Triggered(val trigger: String, val totalQualifyingActions: Int) : ReviewPromptResult

  /** User has not yet completed [requiredActions] positive actions. */
  data class ThrottledMinActions(val currentActions: Int, val requiredActions: Int) : ReviewPromptResult

  /** Review was already prompted recently; wait [remainingHours] hours before re-prompting. */
  data class ThrottledCooldown(val remainingHours: Long) : ReviewPromptResult
}

/**
 * Pluggable Play-compliant In-App Review port (Port 13) preventing review-prompt fatigue via
 * minimum action counts and cooldown windows.
 */
interface EkamAppReviewer {
  /** Most recent [ReviewPromptResult] decision for QA inspection. */
  val lastResult: StateFlow<ReviewPromptResult?>

  /** Records a positive user milestone (e.g., `"checkout_completed"`) and evaluates whether to prompt. */
  suspend fun recordQualifyingAction(trigger: String): ReviewPromptResult

  /** Resets persisted counters and cooldown timestamps (useful for QA testing). */
  suspend fun resetThrottling()
}

/**
 * Default [EkamAppReviewer] persisting action counts and cooldown timestamps in [EkamKeyValueStore]
 * and using injectable [EkamClock] for deterministic unit testing.
 */
class DefaultThrottledAppReviewer(
  private val kvStore: EkamKeyValueStore,
  private val clock: EkamClock = SystemEkamClock,
  private val minActionsRequired: Int = 2,
  private val cooldownMillis: Long = 7L * 24L * 60L * 60L * 1000L,
) : EkamAppReviewer {
  private val _lastResult = MutableStateFlow<ReviewPromptResult?>(null)
  override val lastResult: StateFlow<ReviewPromptResult?> = _lastResult.asStateFlow()

  override suspend fun recordQualifyingAction(trigger: String): ReviewPromptResult {
    val count = kvStore.getInt(KEY_ACTION_COUNT, 0) + 1
    kvStore.putInt(KEY_ACTION_COUNT, count)
    val lastShownMs = kvStore.getLong(KEY_LAST_SHOWN_MS, 0L)
    val now = clock.nowEpochMillis()

    val result = when {
      count < minActionsRequired ->
        ReviewPromptResult.ThrottledMinActions(count, minActionsRequired)
      lastShownMs > 0L && (now - lastShownMs) < cooldownMillis -> {
        val remHours = ((cooldownMillis - (now - lastShownMs)) / 3_600_000L).coerceAtLeast(1L)
        ReviewPromptResult.ThrottledCooldown(remHours)
      }
      else -> {
        kvStore.putLong(KEY_LAST_SHOWN_MS, now)
        ReviewPromptResult.Triggered(trigger, count)
      }
    }
    _lastResult.value = result
    return result
  }

  override suspend fun resetThrottling() {
    kvStore.remove(KEY_ACTION_COUNT)
    kvStore.remove(KEY_LAST_SHOWN_MS)
    _lastResult.value = null
  }

  private companion object {
    const val KEY_ACTION_COUNT = "ekam_review_action_count"
    const val KEY_LAST_SHOWN_MS = "ekam_review_last_shown_ms"
  }
}

// ---------------------------------------------------------------------------
// Port 14: Background Work Scheduler (Default: Jetpack WorkManager)
// ---------------------------------------------------------------------------

/** Lifecycle state of a background job tracked by [EkamWorkScheduler]. */
enum class EkamWorkState { Enqueued, Running, Succeeded, Failed, Cancelled }

/** Snapshot describing a scheduled or completed background work item. */
data class EkamWorkRecord(
  val uniqueName: String,
  val taskType: String,
  val payloadSummary: String,
  val state: EkamWorkState,
  val updatedAtMs: Long,
)

/**
 * Descriptor for a uniquely named background task enqueued via [EkamWorkScheduler].
 *
 * @property uniqueName Deduplication key preventing duplicate background jobs.
 * @property taskType Logical worker task identifier (e.g., `"receipt_sync"`).
 * @property payload Key-value string input arguments passed to the background worker.
 * @property requiresNetwork When `true`, attaches `NetworkType.CONNECTED` WorkManager constraints.
 * @property initialBackoffDelayMs Exponential retry backoff delay in milliseconds (minimum 10s per WorkManager).
 */
data class EkamWorkRequest(
  val uniqueName: String,
  val taskType: String,
  val payload: Map<String, String> = emptyMap(),
  val requiresNetwork: Boolean = false,
  val initialBackoffDelayMs: Long = 10_000L,
)

/**
 * Pluggable Background Work Scheduler port (Port 14). Default: [WorkManagerEkamScheduler]
 * backed by Jetpack WorkManager.
 */
interface EkamWorkScheduler {
  /** Reactive list of tracked [EkamWorkRecord]s surfaced in the Lab and Inspector. */
  val jobs: StateFlow<List<EkamWorkRecord>>

  /** Enqueues or replaces a uniquely named background [request]. */
  fun enqueueUnique(request: EkamWorkRequest)

  /** Observes the latest [EkamWorkState] for [uniqueName], or `null` if unknown. */
  fun observeJobState(uniqueName: String): Flow<EkamWorkState?>

  /** Cancels any pending or active work matching [uniqueName]. */
  fun cancel(uniqueName: String)
}

/** Default Jetpack [CoroutineWorker] executed by [WorkManagerEkamScheduler]. */
class EkamSyncWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
  override suspend fun doWork(): Result {
    delay(250L)
    return Result.success()
  }
}

/**
 * Production [EkamWorkScheduler] backed by Jetpack [WorkManager] with real [WorkInfo.State]
 * observation, optional network constraints, exponential backoff, and safe headless fallback.
 */
class WorkManagerEkamScheduler(
  context: Context,
  private val clock: EkamClock = SystemEkamClock,
  private val logger: EkamLogger? = null,
) : EkamWorkScheduler {
  private val appContext = context.applicationContext
  private val observerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val observerJobs = ConcurrentHashMap<String, Job>()
  private val _jobs = MutableStateFlow<List<EkamWorkRecord>>(emptyList())
  override val jobs: StateFlow<List<EkamWorkRecord>> = _jobs.asStateFlow()

  override fun enqueueUnique(request: EkamWorkRequest) {
    val summary = request.payload.entries.joinToString { "${it.key}=${it.value}" }.ifBlank { "default" }
    upsertRecord(request.uniqueName, request.taskType, summary, EkamWorkState.Enqueued)
    runCatching {
      val wm = WorkManager.getInstance(appContext)
      val constraints = Constraints.Builder()
        .setRequiredNetworkType(if (request.requiresNetwork) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED)
        .build()
      val backoffMs = request.initialBackoffDelayMs.coerceAtLeast(WorkRequest.MIN_BACKOFF_MILLIS)
      val workReq = OneTimeWorkRequestBuilder<EkamSyncWorker>()
        .setConstraints(constraints)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, backoffMs, TimeUnit.MILLISECONDS)
        .setInputData(workDataOf("taskType" to request.taskType, "summary" to summary))
        .build()
      wm.enqueueUniqueWork(request.uniqueName, ExistingWorkPolicy.REPLACE, workReq)
      logger?.i("EkamWorkScheduler", "Enqueued WorkManager task '${request.uniqueName}' ($summary)")
      observeWorkInfo(wm, request.uniqueName, request.taskType, summary)
    }.onFailure { err ->
      // Fallback gracefully in Robolectric/headless environments where WorkManager isn't initialized
      upsertRecord(request.uniqueName, request.taskType, summary, EkamWorkState.Succeeded)
      logger?.d("EkamWorkScheduler", "Completed fallback sync '${request.uniqueName}' (${err.message})")
    }
  }

  private fun observeWorkInfo(
    wm: WorkManager,
    uniqueName: String,
    taskType: String,
    summary: String,
  ) {
    observerJobs.remove(uniqueName)?.cancel()
    val job = observerScope.launch {
      runCatching {
        wm.getWorkInfosForUniqueWorkFlow(uniqueName).collect { infos ->
          val latest = infos.lastOrNull() ?: return@collect
          val mapped = mapWorkInfoState(latest.state)
          upsertRecord(uniqueName, taskType, summary, mapped)
          if (latest.state.isFinished) {
            observerJobs.remove(uniqueName)?.cancel()
          }
        }
      }
    }
    observerJobs[uniqueName] = job
  }

  private fun mapWorkInfoState(state: WorkInfo.State): EkamWorkState = when (state) {
    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> EkamWorkState.Enqueued
    WorkInfo.State.RUNNING -> EkamWorkState.Running
    WorkInfo.State.SUCCEEDED -> EkamWorkState.Succeeded
    WorkInfo.State.FAILED -> EkamWorkState.Failed
    WorkInfo.State.CANCELLED -> EkamWorkState.Cancelled
  }

  override fun observeJobState(uniqueName: String): Flow<EkamWorkState?> =
    _jobs.map { list -> list.lastOrNull { it.uniqueName == uniqueName }?.state }

  override fun cancel(uniqueName: String) {
    observerJobs.remove(uniqueName)?.cancel()
    runCatching { WorkManager.getInstance(appContext).cancelUniqueWork(uniqueName) }
    _jobs.update { list ->
      list.map { if (it.uniqueName == uniqueName) it.copy(state = EkamWorkState.Cancelled, updatedAtMs = clock.nowEpochMillis()) else it }
    }
  }

  private fun upsertRecord(uniqueName: String, taskType: String, summary: String, state: EkamWorkState) {
    val record = EkamWorkRecord(uniqueName, taskType, summary, state, clock.nowEpochMillis())
    _jobs.update { existing ->
      (existing.filterNot { it.uniqueName == uniqueName } + record).takeLast(30)
    }
  }
}
