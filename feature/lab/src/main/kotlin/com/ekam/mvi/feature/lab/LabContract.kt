package com.ekam.mvi.feature.lab

import android.annotation.SuppressLint
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.platform.NetworkSimulationMode
import com.ekam.mvi.platform.OnDeviceAiContract

/** Interactive diagnostic benches available inside the Ekam Architecture Lab screen. */
enum class LabBench(val label: String) {
  Concurrency("Concurrency"),
  ProcessDeath("Process Death"),
  ChildStores("Child Stores"),
  PlatformPorts("15 Ports"),
  OnDeviceAi("On-Device AI"),
}

/** Terminal or active execution status of a simulated job on the Concurrency Race Track. */
enum class JobRunStatus { Running, Completed, Cancelled, Dropped }

/**
 * Single row displayed in the Concurrency Race Track swimlane list.
 *
 * @property id Monotonic job identifier assigned when dispatched.
 * @property policy [ConcurrencyPolicy] active when this job was launched.
 * @property status Current [JobRunStatus] (`Running`, `Completed`, `Cancelled`, or `Dropped`).
 * @property note Human-readable explanation of the job's outcome.
 */
data class ConcurrencyRunItem(
  val id: Int,
  val policy: ConcurrencyPolicy,
  val status: JobRunStatus,
  val note: String,
)

/**
 * Intentionally holds a mutable [ArrayList] ONLY when triggered via the StrictMode demo
 * so developers can observe `StrictModeValidator` catching state-immutability bugs live.
 */
@SuppressLint("EkamStateImmutability") // Deliberately invalid state used to demonstrate the runtime StrictMode validator.
data class StrictModeDemoState(
  val badList: ArrayList<String> = arrayListOf("mutated-in-place"),
) : EkamState

/**
 * Sample state demonstrating the split between persisted fields (surviving OS process death via
 * [ProcessDeathDraftSaver]) and transient UI fields (resetting cleanly upon restore).
 *
 * @property draftTitle User-entered title persisted into `SavedStateHandle`.
 * @property persistedCounter Durable counter preserved across simulated process death.
 * @property transientBannerVisible Ephemeral UI flag intentionally excluded from persistence.
 * @property transientSessionTicks Ephemeral session counter reset to `0` on restore.
 * @property restoreCount Number of simulated kill-and-restore cycles executed.
 */
data class ProcessDeathDraftState(
  val draftTitle: String = "RoastOps v1.0 launch spec",
  val persistedCounter: Int = 3,
  val transientBannerVisible: Boolean = true,
  val transientSessionTicks: Int = 7,
  val restoreCount: Int = 0,
) : EkamState

/**
 * Explicit [StateSaver] for [ProcessDeathDraftState] that preserves [ProcessDeathDraftState.draftTitle],
 * [ProcessDeathDraftState.persistedCounter], and [ProcessDeathDraftState.restoreCount] while
 * resetting transient fields upon restoration.
 */
object ProcessDeathDraftSaver : StateSaver<ProcessDeathDraftState> {
  override fun save(state: ProcessDeathDraftState): Map<String, Any?> = mapOf(
    "draftTitle" to state.draftTitle,
    "persistedCounter" to state.persistedCounter,
    "restoreCount" to state.restoreCount,
  )

  override fun restore(saved: Map<String, Any?>, fallback: ProcessDeathDraftState): ProcessDeathDraftState =
    fallback.copy(
      draftTitle = saved["draftTitle"] as? String ?: fallback.draftTitle,
      persistedCounter = saved["persistedCounter"] as? Int ?: fallback.persistedCounter,
      restoreCount = (saved["restoreCount"] as? Int ?: 0) + 1,
      transientBannerVisible = false,
      transientSessionTicks = 0,
    )
}

/**
 * Self-contained MVI contract for the Ekam Interactive Architecture Lab screen.
 *
 * Unifies state, intents, commands, and effects across all five diagnostic benches: Concurrency,
 * Process Death, Child Stores, Platform Ports, and On-Device AI.
 */
@OptIn(EkamExperimentalApi::class)
object LabContract {
  /** Immutable state snapshot backing all five benches of the Architecture Lab. */
  data class State(
    val activeBench: LabBench = LabBench.Concurrency,
    // Bench 1: Concurrency Race Track
    val selectedPolicy: ConcurrencyPolicy = ConcurrencyPolicy.Latest,
    val nextJobId: Int = 1,
    val runs: List<ConcurrencyRunItem> = emptyList(),
    // Bench 2: Process Death Simulator
    val draft: ProcessDeathDraftState = ProcessDeathDraftState(),
    val lastSavedBundleKeys: List<String> = emptyList(),
    // Bench 3: Child Stores & EventSource
    val childMetricValue: Int = 42,
    val childFilterTag: String = "All",
    val tickerEnabled: Boolean = true,
    val tickerCount: Int = 0,
    val childEventLog: List<String> = emptyList(),
    // Bench 4: Platform Ports
    val lastNetworkTestResult: String = "Tap 'Run HTTP Probe' to test OkHttp/Demo adapter",
    val lastReviewStatus: String = "Not triggered yet",
    val lastStrictModeWarning: String? = null,
    // Bench 5: On-Device AI
    val aiState: OnDeviceAiContract.State = OnDeviceAiContract.State(
      promptInput = "Recommend a pour-over recipe for Ethiopia Yirgacheffe floral light roast",
    ),
    val classifyInput: String = "Checkout crashed with HTTP 500 error on slow network",
  ) : EkamState

  /** User actions and projected child-store/event-source intents for the Lab screen. */
  sealed interface Intent : EkamIntent {
    data class SelectBench(val bench: LabBench) : Intent

    // Bench 1
    data class SelectPolicy(val policy: ConcurrencyPolicy) : Intent
    data object FireSingleJob : Intent
    data object FireBurstFiveJobs : Intent
    data object ClearRuns : Intent
    data class JobFinished(val jobId: Int, val policy: ConcurrencyPolicy, val status: JobRunStatus, val note: String) : Intent

    // Bench 2
    data class UpdateDraftTitle(val title: String) : Intent
    data object IncrementDraftCounter : Intent
    data object IncrementTransientTicks : Intent
    data object SimulateProcessDeath : Intent

    // Bench 3
    data class ChildMetricUpdated(val value: Int) : Intent
    data class ChildFilterUpdated(val tag: String) : Intent
    data object ToggleTicker : Intent
    data class TickerBeat(val tick: Int) : Intent

    // Bench 4
    data object RunHttpProbe : Intent
    data class HttpProbeResult(val summary: String) : Intent
    data object TriggerHandledCrash : Intent
    data object TriggerReviewCheck : Intent
    data class ReviewCheckResult(val summary: String) : Intent
    data object EnqueueBackgroundSync : Intent
    data object TriggerStrictModeCheck : Intent
    data class StrictModeDetected(val message: String) : Intent

    // Bench 5
    data class AiStateChanged(val aiState: OnDeviceAiContract.State) : Intent
    data class ClassifyInputChanged(val text: String) : Intent
  }

  /** Asynchronous diagnostic commands executed by `LabStoreHolder`'s effect handler. */
  sealed interface Command : EkamCommand {
    /** Simulates timed async work under the chosen [concurrencyPolicy] on a policy-scoped key. */
    data class RunSimulatedJob(
      val jobId: Int,
      override val concurrencyPolicy: ConcurrencyPolicy,
    ) : Command {
      override val concurrencyKey: String = "lab_track_${concurrencyPolicy.name}"
    }

    /** Executes a GET probe against `EkamPlatform.httpClient` using [ConcurrencyPolicy.Latest]. */
    data object ExecuteHttpProbe : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val concurrencyKey = "lab_http_probe"
    }

    /** Intentionally throws inside `EffectHandler` to demonstrate crash breadcrumb & `onError` recovery. */
    data object ExecuteCrashingCommand : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val concurrencyKey = "lab_crash_demo"
    }

    /** Records a qualifying action against `EkamAppReviewer` using [ConcurrencyPolicy.Drop]. */
    data object ExecuteReviewCheck : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "lab_review"
    }

    /** Enqueues a demo background sync job via `EkamWorkScheduler` using [ConcurrencyPolicy.Sequential]. */
    data object ExecuteBackgroundSync : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Sequential
      override val concurrencyKey = "lab_work"
    }
  }

  /** One-shot UI effects emitted by the Lab store. */
  sealed interface Effect : EkamEffect {
    /** Displays a transient snackbar message in [LabFeatureRoot]. */
    data class ShowMessage(val text: String) : Effect
  }
}
