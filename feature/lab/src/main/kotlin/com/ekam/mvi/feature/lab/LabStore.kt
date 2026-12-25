package com.ekam.mvi.feature.lab

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.SavedStateHandleBridge
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.ObserveMode
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.TaskLifecycleEvent
import com.ekam.mvi.core.TaskLifecycleOutcome
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.createStateStore
import com.ekam.mvi.core.createStore
import com.ekam.mvi.platform.EkamHttpMethod
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.ReviewPromptResult
import com.ekam.mvi.platform.createOnDeviceAiChildStore
import com.ekam.mvi.platform.toEkamRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.milliseconds

/** State for the Lab's metric child store. */
data class LabMetricChildState(val metric: Int = 42)

/** Actions accepted by [LabStoreHolder.metricChildStore]. */
sealed interface LabMetricChildAction {
  data object Bump : LabMetricChildAction
  data object Reset : LabMetricChildAction
}

/** State for the Lab's filter tag child store. */
data class LabFilterChildState(val activeTag: String = "All")

/** Actions accepted by [LabStoreHolder.filterChildStore]. */
sealed interface LabFilterChildAction {
  data class SelectTag(val tag: String) : LabFilterChildAction
}

/**
 * Holds and wires `EkamLabStore` together with three composable child stores (`metricChildStore`,
 * `filterChildStore`, and `onDeviceAiStore`) using `observe` + `onClose`.
 */
@OptIn(EkamExperimentalApi::class)
class LabStoreHolder(
  val platform: EkamPlatform,
  scope: CoroutineScope,
  observers: List<StoreObserver> = emptyList(),
) {
  private val runtime = platform.toEkamRuntime(additionalObservers = observers)
  private val simulatedHandle = SavedStateHandle()

  val metricChildStore = createStateStore<LabMetricChildState, LabMetricChildAction>(
    name = "LabMetricChild",
    initialState = LabMetricChildState(),
    scope = scope,
    runtime = runtime,
  ) {
    on<LabMetricChildAction.Bump> { update { copy(metric = metric + 5) } }
    on<LabMetricChildAction.Reset> { update { copy(metric = 0) } }
  }

  val filterChildStore = createStateStore<LabFilterChildState, LabFilterChildAction>(
    name = "LabFilterChild",
    initialState = LabFilterChildState(),
    scope = scope,
  ) {
    on<LabFilterChildAction.SelectTag> { action -> update { copy(activeTag = action.tag) } }
  }

  val onDeviceAiStore = createOnDeviceAiChildStore(
    ai = platform.onDeviceAi,
    scope = scope,
    name = "LabOnDeviceAiStore",
    runtime = runtime,
  )

  private val pendingTaskJobIds = ConcurrentLinkedQueue<Int>()
  private val taskJobIds = ConcurrentHashMap<String, Int>()

  val store: EkamStore<LabContract.State, LabContract.Action, LabContract.Event> =
    createStore(
      name = "EkamLabStore",
      initialState = LabContract.State(),
      scope = scope,
      runtime = runtime,
      onStatePersisted = { next -> SavedStateHandleBridge.save(simulatedHandle, ProcessDeathDraftSaver, next.draft) },
      onClose = {
        metricChildStore.close()
        filterChildStore.close()
        onDeviceAiStore.close()
      },
    ) {
      observe(
        flow = flow {
          var tick = 0
          while (true) {
            delay(1_200L)
            emit(++tick)
          }
        },
        name = "lab_while_subscribed_ticker",
        mode = ObserveMode.WhileSubscribed(1_500.milliseconds),
      ) {
        if (currentState.tickerEnabled) update { copy(tickerCount = tickerCount + 1) }
      }

      observe(metricChildStore.state, name = "metric_child") { childState ->
        update {
          copy(
            childMetricValue = childState.metric,
            childEventLog = (childEventLog + "MetricChild -> ${childState.metric}").takeLast(8),
          )
        }
      }

      observe(filterChildStore.state, name = "filter_child") { childState ->
        update {
          copy(
            childFilterTag = childState.activeTag,
            childEventLog = (childEventLog + "FilterChild -> ${childState.activeTag}").takeLast(8),
          )
        }
      }

      observe(onDeviceAiStore.state, name = "on_device_ai_child") { childState ->
        update { copy(aiState = childState) }
      }

      on<LabContract.Action.SelectBench> { action ->
        update { copy(activeBench = action.bench) }
      }
      on<LabContract.Action.SelectMode> { action ->
        update { copy(selectedMode = action.mode) }
      }
      on<LabContract.Action.FireSingleJob> {
        val id = currentState.nextJobId
        val mode = currentState.selectedMode
        pendingTaskJobIds.add(id)
        update {
          copy(
            nextJobId = id + 1,
            runs = (runs + ConcurrencyRunItem(
              id, mode, JobRunStatus.Running, "Started (${mode.name})",
            )).takeLast(14),
          )
        }
        task(key = "lab_track_${mode.name}", mode = mode) {
          val workMs = when (mode) {
            TaskMode.Latest -> 450L
            TaskMode.Sequential -> 260L
            TaskMode.Drop -> 520L
            TaskMode.Concurrent -> 320L
          }
          delay(workMs)
          update {
            copy(runs = runs.map { item ->
              if (item.id == id) item.copy(status = JobRunStatus.Completed, note = "Completed in ${workMs}ms") else item
            })
          }
        }
      }
      on<LabContract.Action.FireBurstFiveJobs> {
        val mode = currentState.selectedMode
        val firstId = currentState.nextJobId
        val ids = (firstId until firstId + 5).toList()
        ids.forEach { pendingTaskJobIds.add(it) }
        update {
          copy(
            nextJobId = firstId + 5,
            runs = (runs + ids.map { id ->
              ConcurrencyRunItem(id, mode, JobRunStatus.Running, "Burst #$id queued")
            }).takeLast(16),
          )
        }
        ids.forEach { id ->
          task(key = "lab_track_${mode.name}", mode = mode) {
            val workMs = when (mode) {
              TaskMode.Latest -> 450L
              TaskMode.Sequential -> 260L
              TaskMode.Drop -> 520L
              TaskMode.Concurrent -> 320L
            }
            delay(workMs)
            update {
              copy(runs = runs.map { item ->
                if (item.id == id) item.copy(status = JobRunStatus.Completed, note = "Completed in ${workMs}ms") else item
              })
            }
          }
        }
      }
      on<LabContract.Action.ClearRuns> { update { copy(runs = emptyList()) } }
      on<LabContract.Action.JobFinished> { action ->
        update {
          copy(runs = runs.map { item ->
            if (item.id == action.jobId) item.copy(status = action.status, note = action.note) else item
          })
        }
      }
      on<LabContract.Action.UpdateDraftTitle> { action ->
        update { copy(draft = draft.copy(draftTitle = action.title)) }
      }
      on<LabContract.Action.IncrementDraftCounter> {
        update { copy(draft = draft.copy(persistedCounter = draft.persistedCounter + 1)) }
      }
      on<LabContract.Action.IncrementTransientTicks> {
        update {
          copy(draft = draft.copy(
            transientSessionTicks = draft.transientSessionTicks + 1,
            transientBannerVisible = true,
          ))
        }
      }
      on<LabContract.Action.SimulateProcessDeath> {
        val draftSnapshot = currentState.draft
        SavedStateHandleBridge.save(simulatedHandle, ProcessDeathDraftSaver, draftSnapshot)
        val savedKeys = ProcessDeathDraftSaver.save(draftSnapshot).keys.toList()
        val restored = SavedStateHandleBridge.restore(
          simulatedHandle, ProcessDeathDraftSaver, ProcessDeathDraftState(),
        )
        update { copy(draft = restored, lastSavedBundleKeys = savedKeys) }
        emitEvent(LabContract.Event.ShowMessage(
          "Process killed & restored! Persisted draft kept; transient ticks reset to 0.",
        ))
      }
      on<LabContract.Action.ToggleTicker> { update { copy(tickerEnabled = !tickerEnabled) } }
      on<LabContract.Action.RunHttpProbe> {
        update { copy(lastNetworkTestResult = "Executing EkamHttpClient request...") }
        task(
          key = "lab_http_probe",
          onError = { failure ->
            update { copy(lastNetworkTestResult = "Crash safely recovered: ${failure.message}") }
          },
        ) {
          val response = platform.httpClient.execute(
            EkamHttpRequest(url = "ekam://lab/ping", method = EkamHttpMethod.GET),
          )
          val summary = when (response) {
            is EkamResult.Success -> "HTTP ${response.value.statusCode} OK (${response.value.latencyMs}ms) • ${response.value.body}"
            is EkamResult.Failure -> "FAILED [${response.error.code}]: ${response.error.message}"
          }
          platform.logger.i("LabHttpProbe", summary)
          update { copy(lastNetworkTestResult = summary) }
        }
      }
      on<LabContract.Action.TriggerHandledCrash> {
        task(
          key = "lab_handled_crash",
          onError = { failure ->
            update { copy(lastNetworkTestResult = "Crash safely recovered: ${failure.message}") }
          },
        ) {
          error("Simulated async failure (captured by task failure observer)")
        }
      }
      on<LabContract.Action.TriggerReviewCheck> {
        task(key = "lab_review_check") {
          val result = platform.appReviewer.recordQualifyingAction("lab_manual_trigger")
          val summary = when (result) {
            is ReviewPromptResult.Triggered -> "Review Prompt Triggered! (${result.totalQualifyingActions} actions)"
            is ReviewPromptResult.ThrottledMinActions -> "Throttled: needs ${result.requiredActions} actions (${result.currentActions}/${result.requiredActions})"
            is ReviewPromptResult.ThrottledCooldown -> "Throttled: cooldown active (${result.remainingHours}h remaining)"
          }
          update { copy(lastReviewStatus = summary) }
          emitEvent(LabContract.Event.ShowMessage(summary))
        }
      }
      on<LabContract.Action.EnqueueBackgroundSync> {
        task(key = "lab_background_sync") {
          val id = "lab_sync_${platform.clock.nowEpochMillis() % 10000L}"
          platform.workScheduler.enqueueUnique(
            EkamWorkRequest(
              uniqueName = id,
              taskType = "LabTelemetrySync",
              payload = mapOf("source" to "lab"),
            ),
          )
        }
      }
      on<LabContract.Action.TriggerStrictModeCheck> {
        val message =
          "Strict-mode checks are provided by the optional inspector runtime. Open Inspector to review state warnings."
        update { copy(lastStrictModeWarning = message) }
        emitEvent(LabContract.Event.ShowMessage("Strict-mode diagnostics are available in Inspector."))
      }
      on<LabContract.Action.ClassifyInputChanged> { action ->
        update { copy(classifyInput = action.text) }
      }
    }

  private val taskLifecycleJob = scope.launch {
    store.diagnostics.collect { event ->
      if (event !is TaskLifecycleEvent || !event.taskName.startsWith("lab_track_")) return@collect
      val mode = runCatching {
        TaskMode.valueOf(event.taskName.removePrefix("lab_track_"))
      }.getOrNull() ?: return@collect
      when (event.outcome) {
        TaskLifecycleOutcome.SCHEDULED -> pendingTaskJobIds.poll()?.let { taskJobIds[event.taskId] = it }
        TaskLifecycleOutcome.DROPPED,
        TaskLifecycleOutcome.CANCELLED,
        TaskLifecycleOutcome.FAILED -> {
          val jobId = taskJobIds.remove(event.taskId) ?: return@collect
          val status = when (event.outcome) {
            TaskLifecycleOutcome.DROPPED -> JobRunStatus.Dropped
            TaskLifecycleOutcome.CANCELLED -> JobRunStatus.Cancelled
            else -> JobRunStatus.Failed
          }
          store.dispatch(
            LabContract.Action.JobFinished(
              jobId = jobId,
              mode = mode,
              status = status,
              note = when (event.outcome) {
                TaskLifecycleOutcome.DROPPED -> "Dropped duplicate tap while busy"
                TaskLifecycleOutcome.CANCELLED -> "Cancelled by a newer task"
                else -> "Task failed"
              },
            ),
          )
        }
        TaskLifecycleOutcome.COMPLETED -> taskJobIds.remove(event.taskId)
        TaskLifecycleOutcome.STARTED, TaskLifecycleOutcome.RETRIED -> Unit
      }
    }
  }

  /** Closes `EkamLabStore` along with all owned child stores and observed streams. */
  fun close() {
    taskLifecycleJob.cancel()
    store.close()
  }
}
