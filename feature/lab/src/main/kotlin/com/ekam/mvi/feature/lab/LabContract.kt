package com.ekam.mvi.feature.lab

import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.platform.NetworkSimulationMode
import com.ekam.mvi.platform.OnDeviceAiContract

enum class LabBench(val label: String) {
  Concurrency("Concurrency"),
  ProcessDeath("Process Death"),
  ChildStores("Child Stores"),
  PlatformPorts("15 Ports"),
  OnDeviceAi("On-Device AI"),
}

enum class JobRunStatus { Running, Completed, Cancelled, Dropped }

data class ConcurrencyRunItem(
  val id: Int,
  val policy: ConcurrencyPolicy,
  val status: JobRunStatus,
  val note: String,
)

/**
 * Intentionally holds a mutable ArrayList ONLY when triggered via the StrictMode demo
 * so developers can see StrictModeValidator catch state-immutability bugs live.
 */
data class StrictModeDemoState(
  val badList: ArrayList<String> = arrayListOf("mutated-in-place"),
) : EkamState

data class ProcessDeathDraftState(
  val draftTitle: String = "RoastOps v1.0 launch spec",
  val persistedCounter: Int = 3,
  val transientBannerVisible: Boolean = true,
  val transientSessionTicks: Int = 7,
  val restoreCount: Int = 0,
) : EkamState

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

@OptIn(EkamExperimentalApi::class)
object LabContract {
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

  sealed interface Command : EkamCommand {
    data class RunSimulatedJob(
      val jobId: Int,
      override val concurrencyPolicy: ConcurrencyPolicy,
    ) : Command {
      override val concurrencyKey: String = "lab_track_${concurrencyPolicy.name}"
    }

    data object ExecuteHttpProbe : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val concurrencyKey = "lab_http_probe"
    }

    data object ExecuteCrashingCommand : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val concurrencyKey = "lab_crash_demo"
    }

    data object ExecuteReviewCheck : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "lab_review"
    }

    data object ExecuteBackgroundSync : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Sequential
      override val concurrencyKey = "lab_work"
    }
  }

  sealed interface Effect : EkamEffect {
    data class ShowMessage(val text: String) : Effect
  }
}
