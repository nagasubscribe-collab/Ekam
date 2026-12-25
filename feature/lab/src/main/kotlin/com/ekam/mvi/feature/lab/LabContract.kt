package com.ekam.mvi.feature.lab

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.core.TaskMode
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
enum class JobRunStatus { Running, Completed, Cancelled, Dropped, Failed }

/** Single row displayed in the Concurrency Race Track swimlane list. */
data class ConcurrencyRunItem(
  val id: Int,
  val mode: TaskMode,
  val status: JobRunStatus,
  val note: String,
)

/**
 * Intentionally holds a mutable [ArrayList] ONLY when triggered via the StrictMode demo
 * so developers can observe `StrictModeValidator` catching state-immutability bugs live.
 */
data class StrictModeDemoState(
  val badList: ArrayList<String> = arrayListOf("mutated-in-place"),
)

/** Sample state demonstrating the split between persisted fields and transient UI fields. */
data class ProcessDeathDraftState(
  val draftTitle: String = "RoastOps v1.0 launch spec",
  val persistedCounter: Int = 3,
  val transientBannerVisible: Boolean = true,
  val transientSessionTicks: Int = 7,
  val restoreCount: Int = 0,
)

/** Explicit [StateSaver] for [ProcessDeathDraftState]. */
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

/** Self-contained MVI contract for the Ekam Interactive Architecture Lab screen. */
@OptIn(EkamExperimentalApi::class)
object LabContract {
  /** Immutable state snapshot backing all five benches of the Architecture Lab. */
  data class State(
    val activeBench: LabBench = LabBench.Concurrency,
    // Bench 1: Concurrency Race Track
    val selectedMode: TaskMode = TaskMode.Latest,
    val nextJobId: Int = 1,
    val runs: List<ConcurrencyRunItem> = emptyList(),
    // Bench 2: Process Death Simulator
    val draft: ProcessDeathDraftState = ProcessDeathDraftState(),
    val lastSavedBundleKeys: List<String> = emptyList(),
    // Bench 3: Child Stores & Observe Stream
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
  )

  /** User actions handled by the Lab store. */
  sealed interface Action {
    data class SelectBench(val bench: LabBench) : Action

    // Bench 1
    data class SelectMode(val mode: TaskMode) : Action
    data object FireSingleJob : Action
    data object FireBurstFiveJobs : Action
    data object ClearRuns : Action
    data class JobFinished(val jobId: Int, val mode: TaskMode, val status: JobRunStatus, val note: String) : Action

    // Bench 2
    data class UpdateDraftTitle(val title: String) : Action
    data object IncrementDraftCounter : Action
    data object IncrementTransientTicks : Action
    data object SimulateProcessDeath : Action

    // Bench 3
    data object ToggleTicker : Action

    // Bench 4
    data object RunHttpProbe : Action
    data object TriggerHandledCrash : Action
    data object TriggerReviewCheck : Action
    data object EnqueueBackgroundSync : Action
    data object TriggerStrictModeCheck : Action

    // Bench 5
    data class ClassifyInputChanged(val text: String) : Action
  }

  /** One-shot UI events emitted by the Lab store. */
  sealed interface Event {
    /** Displays a transient snackbar message in [LabFeatureRoot]. */
    data class ShowMessage(val text: String) : Event
  }
}
