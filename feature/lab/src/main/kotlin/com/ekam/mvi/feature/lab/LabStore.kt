package com.ekam.mvi.feature.lab

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.SavedStateHandleBridge
import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.TaskLifecycleEvent
import com.ekam.mvi.core.TaskLifecycleOutcome
import com.ekam.mvi.inspector.StrictModeValidator
import com.ekam.mvi.core.SubscriptionMode
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.core.eventSource
import com.ekam.mvi.platform.EkamHttpMethod
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.OnDeviceAiContract
import com.ekam.mvi.platform.ReviewPromptResult
import com.ekam.mvi.platform.createOnDeviceAiChildStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/** State for the Lab's child store demonstrating explicit 2.0 state projection. */
data class LabMetricChildState(val metric: Int = 42) : EkamState

/** Intents accepted by [LabStoreHolder.metricChildStore]. */
sealed interface LabMetricChildIntent : EkamIntent {
  /** Increments the child metric by 5. */
  data object Bump : LabMetricChildIntent

  /** Resets the child metric to 0. */
  data object Reset : LabMetricChildIntent
}

/** State for the Lab's child store demonstrating tag selection projection. */
data class LabFilterChildState(val activeTag: String = "All") : EkamState

/** Intents accepted by [LabStoreHolder.filterChildStore]. */
sealed interface LabFilterChildIntent : EkamIntent {
  /** Selects a new filter [tag]. */
  data class SelectTag(val tag: String) : LabFilterChildIntent
}

/**
 * Holds and wires the `EkamLabStore` parent together with three composable child stores
 * (`metricChildStore`, `filterChildStore`, and `onDeviceAiStore`) plus a `WhileSubscribed` ticker
 * `EventSource` and a custom `StoreObserver` tracking dropped jobs.
 *
 * @property platform Shared [EkamPlatform] container used by the 15-port diagnostics bench.
 * @param scope Parent [CoroutineScope] controlling the lifetime of the parent and child stores.
 */
@OptIn(EkamExperimentalApi::class)
class LabStoreHolder(
  val platform: EkamPlatform,
  scope: CoroutineScope,
  observers: List<StoreObserver> = emptyList(),
) {
  private val runtime = EkamRuntime(
    dispatchers = platform.dispatchers,
    clock = platform.clock,
    observers = observers,
  )
  private val simulatedHandle = SavedStateHandle()

  /** Tier-1 `SimpleEkamStore` child store projecting numeric metric updates to [store]. */
  val metricChildStore = ekamStore<LabMetricChildState, LabMetricChildIntent>(
    name = "LabMetricChild",
    initialState = LabMetricChildState(),
    scope = scope,
    runtime = runtime,
  ) {
    on<LabMetricChildIntent.Bump> { reduce { copy(metric = metric + 5) } }
    on<LabMetricChildIntent.Reset> { reduce { copy(metric = 0) } }
  }

  /** Tier-1 `SimpleEkamStore` child store projecting filter tag selections to [store]. */
  val filterChildStore = ekamStore<LabFilterChildState, LabFilterChildIntent>(
    name = "LabFilterChild",
    initialState = LabFilterChildState(),
    scope = scope,
  ) {
    on<LabFilterChildIntent.SelectTag> { intent -> reduce { copy(activeTag = intent.tag) } }
  }

  /** Drop-in On-Device AI child store powering the Lab's AI Playground bench. */
  val onDeviceAiStore = createOnDeviceAiChildStore(
    ai = platform.onDeviceAi,
    scope = scope,
    name = "LabOnDeviceAiStore",
    runtime = runtime,
  )


  private val pendingTaskJobIds = ConcurrentLinkedQueue<Int>()
  private val taskJobIds = ConcurrentHashMap<String, Int>()

  val store: EkamStore<LabContract.State, LabContract.Intent, LabContract.Effect> =
    ekamStore<LabContract.State, LabContract.Intent, LabContract.Effect>(
      name = "EkamLabStore",
      initialState = LabContract.State(),
      scope = scope,
      runtime = runtime,
      eventSources = listOf(
        eventSource("lab_while_subscribed_ticker", SubscriptionMode.WhileSubscribed(1_500L)) {
          flow {
            var tick = 0
            while (true) {
              delay(1_200L)
              emit(LabContract.Intent.TickerBeat(++tick))
            }
          }
        },
      ),
      onStatePersisted = { next -> SavedStateHandleBridge.save(simulatedHandle, ProcessDeathDraftSaver, next.draft) },
    ) {
      on<LabContract.Intent.SelectBench> { intent ->
        reduce { copy(activeBench = intent.bench) }
      }
      on<LabContract.Intent.SelectPolicy> { intent ->
        reduce { copy(selectedPolicy = intent.policy) }
      }
      on<LabContract.Intent.FireSingleJob> {
        val id = state.nextJobId
        val policy = state.selectedPolicy
        pendingTaskJobIds.add(id)
        reduce {
          copy(
            nextJobId = id + 1,
            runs = (runs + ConcurrencyRunItem(
              id, policy, JobRunStatus.Running, "Started (${policy.name})",
            )).takeLast(14),
          )
        }
        runAsync(key = "lab_track_${policy.name}", policy = policy) {
          val workMs = when (policy) {
            ConcurrencyPolicy.Latest -> 450L
            ConcurrencyPolicy.Sequential -> 260L
            ConcurrencyPolicy.Drop -> 520L
            ConcurrencyPolicy.Concurrent -> 320L
          }
          delay(workMs)
          send(LabContract.Intent.JobFinished(
            jobId = id,
            policy = policy,
            status = JobRunStatus.Completed,
            note = "Completed in ${workMs}ms",
          ))
        }
      }
      on<LabContract.Intent.FireBurstFiveJobs> {
        val policy = state.selectedPolicy
        val firstId = state.nextJobId
        val ids = (firstId until firstId + 5).toList()
        ids.forEach { pendingTaskJobIds.add(it) }
        reduce {
          copy(
            nextJobId = firstId + 5,
            runs = (runs + ids.map { id ->
              ConcurrencyRunItem(id, policy, JobRunStatus.Running, "Burst #$id queued")
            }).takeLast(16),
          )
        }
        ids.forEach { id ->
          runAsync(key = "lab_track_${policy.name}", policy = policy) {
            val workMs = when (policy) {
              ConcurrencyPolicy.Latest -> 450L
              ConcurrencyPolicy.Sequential -> 260L
              ConcurrencyPolicy.Drop -> 520L
              ConcurrencyPolicy.Concurrent -> 320L
            }
            delay(workMs)
            send(LabContract.Intent.JobFinished(
              jobId = id,
              policy = policy,
              status = JobRunStatus.Completed,
              note = "Completed in ${workMs}ms",
            ))
          }
        }
      }
      on<LabContract.Intent.ClearRuns> { reduce { copy(runs = emptyList()) } }
      on<LabContract.Intent.JobFinished> { intent ->
        reduce {
          copy(runs = runs.map { item ->
            if (item.id == intent.jobId) item.copy(status = intent.status, note = intent.note) else item
          })
        }
      }
      on<LabContract.Intent.UpdateDraftTitle> { intent ->
        reduce { copy(draft = draft.copy(draftTitle = intent.title)) }
      }
      on<LabContract.Intent.IncrementDraftCounter> {
        reduce { copy(draft = draft.copy(persistedCounter = draft.persistedCounter + 1)) }
      }
      on<LabContract.Intent.IncrementTransientTicks> {
        reduce {
          copy(draft = draft.copy(
            transientSessionTicks = draft.transientSessionTicks + 1,
            transientBannerVisible = true,
          ))
        }
      }
      on<LabContract.Intent.SimulateProcessDeath> {
        val draftSnapshot = state.draft
        SavedStateHandleBridge.save(simulatedHandle, ProcessDeathDraftSaver, draftSnapshot)
        val savedKeys = ProcessDeathDraftSaver.save(draftSnapshot).keys.toList()
        val restored = SavedStateHandleBridge.restore(
          simulatedHandle, ProcessDeathDraftSaver, ProcessDeathDraftState(),
        )
        reduce { copy(draft = restored, lastSavedBundleKeys = savedKeys) }
        effect(LabContract.Effect.ShowMessage(
          "Process killed & restored! Persisted draft kept; transient ticks reset to 0.",
        ))
      }
      on<LabContract.Intent.ChildMetricUpdated> { intent ->
        reduce {
          copy(
            childMetricValue = intent.value,
            childEventLog = (childEventLog + "MetricChild -> ${intent.value}").takeLast(8),
          )
        }
      }
      on<LabContract.Intent.ChildFilterUpdated> { intent ->
        reduce {
          copy(
            childFilterTag = intent.tag,
            childEventLog = (childEventLog + "FilterChild -> ${intent.tag}").takeLast(8),
          )
        }
      }
      on<LabContract.Intent.ToggleTicker> { reduce { copy(tickerEnabled = !tickerEnabled) } }
      on<LabContract.Intent.TickerBeat> {
        if (state.tickerEnabled) reduce { copy(tickerCount = tickerCount + 1) }
      }
      on<LabContract.Intent.RunHttpProbe> {
        reduce { copy(lastNetworkTestResult = "Executing EkamHttpClient request...") }
        runAsync(key = "lab_http_probe") {
          try {
            val response = platform.httpClient.execute(
              EkamHttpRequest(url = "ekam://lab/ping", method = EkamHttpMethod.GET),
            )
            val summary = when (response) {
              is EkamResult.Success -> "HTTP ${response.value.statusCode} OK (${response.value.latencyMs}ms) • ${response.value.body}"
              is EkamResult.Failure -> "FAILED [${response.error.code}]: ${response.error.message}"
            }
            platform.logger.i("LabHttpProbe", summary)
            send(LabContract.Intent.HttpProbeResult(summary))
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            send(LabContract.Intent.HttpProbeResult(
              "Crash safely recovered: ${failure.message}",
            ))
          }
        }
      }
      on<LabContract.Intent.HttpProbeResult> { intent ->
        reduce { copy(lastNetworkTestResult = intent.summary) }
      }
      on<LabContract.Intent.TriggerHandledCrash> {
        runAsync(key = "lab_handled_crash") {
          try {
            error("Simulated async failure (captured by task failure observer)")
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            send(LabContract.Intent.HttpProbeResult(
              "Crash safely recovered: ${failure.message}",
            ))
          }
        }
      }
      on<LabContract.Intent.TriggerReviewCheck> {
        runAsync(key = "lab_review_check") {
          val result = platform.appReviewer.recordQualifyingAction("lab_manual_trigger")
          val summary = when (result) {
            is ReviewPromptResult.Triggered -> "Review Prompt Triggered! (${result.totalQualifyingActions} actions)"
            is ReviewPromptResult.ThrottledMinActions -> "Throttled: needs ${result.requiredActions} actions (${result.currentActions}/${result.requiredActions})"
            is ReviewPromptResult.ThrottledCooldown -> "Throttled: cooldown active (${result.remainingHours}h remaining)"
          }
          send(LabContract.Intent.ReviewCheckResult(summary))
        }
      }
      on<LabContract.Intent.ReviewCheckResult> { intent ->
        reduce { copy(lastReviewStatus = intent.summary) }
        effect(LabContract.Effect.ShowMessage(intent.summary))
      }
      on<LabContract.Intent.EnqueueBackgroundSync> {
        runAsync(key = "lab_background_sync") {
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
      on<LabContract.Intent.TriggerStrictModeCheck> {
        val warnings = StrictModeValidator(
          enabled = true, clock = platform.clock,
        ).inspectState("StrictModeDemo", StrictModeDemoState())
        val message = warnings.firstOrNull()?.let { "${it.message}\nFix: ${it.fixHint}" }
          ?: "No violations detected"
        reduce { copy(lastStrictModeWarning = message) }
        effect(LabContract.Effect.ShowMessage("StrictMode caught mutable ArrayList in state!"))
      }
      on<LabContract.Intent.StrictModeDetected> { intent ->
        reduce { copy(lastStrictModeWarning = intent.message) }
      }
      on<LabContract.Intent.AiStateChanged> { intent ->
        reduce { copy(aiState = intent.aiState) }
      }
      on<LabContract.Intent.ClassifyInputChanged> { intent ->
        reduce { copy(classifyInput = intent.text) }
      }
    }.also { parent ->
      parent.connectChildStore(
        child = metricChildStore,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { LabContract.Intent.ChildMetricUpdated(it.metric) },
        mapEffectToParentIntent = { null },
      )
      parent.connectChildStore(
        child = filterChildStore,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { LabContract.Intent.ChildFilterUpdated(it.activeTag) },
        mapEffectToParentIntent = { null },
      )
      parent.connectChildStore(
        child = onDeviceAiStore,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { LabContract.Intent.AiStateChanged(it) },
        mapEffectToParentIntent = { null },
      )
    }

  private val taskLifecycleJob = scope.launch {
    store.events.collect { event ->
      if (event !is TaskLifecycleEvent || !event.taskType.startsWith("lab_track_")) return@collect
      val policy = runCatching {
        ConcurrencyPolicy.valueOf(event.taskType.removePrefix("lab_track_"))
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
            LabContract.Intent.JobFinished(
              jobId = jobId,
              policy = policy,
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


  /** Closes `EkamLabStore` along with all connected child stores and event sources. */
  fun close() { taskLifecycleJob.cancel(); store.close() }
}
