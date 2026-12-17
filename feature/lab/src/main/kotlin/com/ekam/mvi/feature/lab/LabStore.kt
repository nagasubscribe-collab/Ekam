package com.ekam.mvi.feature.lab

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.SavedStateHandleBridge
import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.TaskLifecycleEvent
import com.ekam.mvi.core.TaskLifecycleOutcome
import com.ekam.mvi.core.StrictModeValidator
import com.ekam.mvi.core.NoEffect
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.SubscriptionMode
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.core.eventSource
import com.ekam.mvi.core.noChange
import com.ekam.mvi.core.transition
import com.ekam.mvi.core.withCommand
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
) {
  private val simulatedHandle = SavedStateHandle()

  /** Tier-1 `SimpleEkamStore` child store projecting numeric metric updates to [store]. */
  val metricChildStore = ekamStore<LabMetricChildState, LabMetricChildIntent, NoEffect>(
    name = "LabMetricChild",
    initialState = LabMetricChildState(),
    scope = scope,
  ) {
    on<LabMetricChildIntent.Bump> { reduce { copy(metric = metric + 5) } }
    on<LabMetricChildIntent.Reset> { reduce { copy(metric = 0) } }
  }

  /** Tier-1 `SimpleEkamStore` child store projecting filter tag selections to [store]. */
  val filterChildStore = ekamStore<LabFilterChildState, LabFilterChildIntent, NoEffect>(
    name = "LabFilterChild",
    initialState = LabFilterChildState(),
    scope = scope,
    enableInspector = false,
  ) {
    on<LabFilterChildIntent.SelectTag> { intent -> reduce { copy(activeTag = intent.tag) } }
  }

  /** Drop-in On-Device AI child store powering the Lab's AI Playground bench. */
  val onDeviceAiStore = createOnDeviceAiChildStore(
    ai = platform.onDeviceAi,
    scope = scope,
    name = "LabOnDeviceAiStore",
  )


  private val pendingTaskJobIds = ConcurrentLinkedQueue<Int>()
  private val taskJobIds = ConcurrentHashMap<String, Int>()

  private val reducer = Reducer<LabContract.State, LabContract.Intent, LabContract.Command, LabContract.Effect> { state, intent ->
    when (intent) {
      is LabContract.Intent.SelectBench ->
        state.copy(activeBench = intent.bench).noChange()

      is LabContract.Intent.SelectPolicy ->
        state.copy(selectedPolicy = intent.policy).noChange()

      LabContract.Intent.FireSingleJob -> {
        val id = state.nextJobId
        pendingTaskJobIds.add(id)
        val item = ConcurrencyRunItem(id, state.selectedPolicy, JobRunStatus.Running, "Started (${state.selectedPolicy.name})")
        state.copy(
          nextJobId = id + 1,
          runs = (state.runs + item).takeLast(14),
        ).withCommand(LabContract.Command.RunSimulatedJob(id, state.selectedPolicy))
      }

      LabContract.Intent.FireBurstFiveJobs -> {
        var nextId = state.nextJobId
        val newRuns = mutableListOf<ConcurrencyRunItem>()
        val cmds = mutableListOf<LabContract.Command>()
        repeat(5) {
          val id = nextId++
          pendingTaskJobIds.add(id)
          newRuns += ConcurrencyRunItem(id, state.selectedPolicy, JobRunStatus.Running, "Burst #$id queued")
          cmds += LabContract.Command.RunSimulatedJob(id, state.selectedPolicy)
        }
        transition(
          state = state.copy(nextJobId = nextId, runs = (state.runs + newRuns).takeLast(16)),
          commands = cmds,
        )
      }

      LabContract.Intent.ClearRuns ->
        state.copy(runs = emptyList()).noChange()

      is LabContract.Intent.JobFinished -> {
        val updated = state.runs.map { item ->
          if (item.id == intent.jobId) item.copy(status = intent.status, note = intent.note) else item
        }
        state.copy(runs = updated).noChange()
      }

      is LabContract.Intent.UpdateDraftTitle ->
        state.copy(draft = state.draft.copy(draftTitle = intent.title)).noChange()

      LabContract.Intent.IncrementDraftCounter ->
        state.copy(draft = state.draft.copy(persistedCounter = state.draft.persistedCounter + 1)).noChange()

      LabContract.Intent.IncrementTransientTicks ->
        state.copy(draft = state.draft.copy(transientSessionTicks = state.draft.transientSessionTicks + 1, transientBannerVisible = true)).noChange()

      LabContract.Intent.SimulateProcessDeath -> {
        SavedStateHandleBridge.save(simulatedHandle, ProcessDeathDraftSaver, state.draft)
        val savedKeys = ProcessDeathDraftSaver.save(state.draft).keys.toList()
        val restored = SavedStateHandleBridge.restore(simulatedHandle, ProcessDeathDraftSaver, ProcessDeathDraftState())
        transition(
          state = state.copy(draft = restored, lastSavedBundleKeys = savedKeys),
          effects = listOf(LabContract.Effect.ShowMessage("Process killed & restored! Persisted draft kept; transient ticks reset to 0.")),
        )
      }

      is LabContract.Intent.ChildMetricUpdated ->
        state.copy(
          childMetricValue = intent.value,
          childEventLog = (state.childEventLog + "MetricChild -> ${intent.value}").takeLast(8),
        ).noChange()

      is LabContract.Intent.ChildFilterUpdated ->
        state.copy(
          childFilterTag = intent.tag,
          childEventLog = (state.childEventLog + "FilterChild -> ${intent.tag}").takeLast(8),
        ).noChange()

      LabContract.Intent.ToggleTicker ->
        state.copy(tickerEnabled = !state.tickerEnabled).noChange()

      is LabContract.Intent.TickerBeat ->
        if (state.tickerEnabled) state.copy(tickerCount = state.tickerCount + 1).noChange() else state.noChange()

      LabContract.Intent.RunHttpProbe ->
        state.copy(lastNetworkTestResult = "Executing EkamHttpClient request...")
          .withCommand(LabContract.Command.ExecuteHttpProbe)

      is LabContract.Intent.HttpProbeResult ->
        state.copy(lastNetworkTestResult = intent.summary).noChange()

      LabContract.Intent.TriggerHandledCrash ->
        state.withCommand(LabContract.Command.ExecuteCrashingCommand)

      LabContract.Intent.TriggerReviewCheck ->
        state.withCommand(LabContract.Command.ExecuteReviewCheck)

      is LabContract.Intent.ReviewCheckResult ->
        transition(
          state = state.copy(lastReviewStatus = intent.summary),
          effects = listOf(LabContract.Effect.ShowMessage(intent.summary)),
        )

      LabContract.Intent.EnqueueBackgroundSync ->
        state.withCommand(LabContract.Command.ExecuteBackgroundSync)

      LabContract.Intent.TriggerStrictModeCheck -> {
        val warnings = StrictModeValidator(enabled = true, clock = platform.clock).inspectState("StrictModeDemo", StrictModeDemoState())
        val msg = warnings.firstOrNull()?.let { "${it.message}\nFix: ${it.fixHint}" }
          ?: "No violations detected"
        transition(
          state = state.copy(lastStrictModeWarning = msg),
          effects = listOf(LabContract.Effect.ShowMessage("StrictMode caught mutable ArrayList in state!")),
        )
      }

      is LabContract.Intent.StrictModeDetected ->
        state.copy(lastStrictModeWarning = intent.message).noChange()

      is LabContract.Intent.AiStateChanged ->
        state.copy(aiState = intent.aiState).noChange()

      is LabContract.Intent.ClassifyInputChanged ->
        state.copy(classifyInput = intent.text).noChange()
    }
  }

  private val handler = object : EffectHandler<LabContract.Command, LabContract.Intent> {
    override suspend fun handle(
      command: LabContract.Command,
      emit: suspend (LabContract.Intent) -> Unit,
    ) {
      when (command) {
        is LabContract.Command.RunSimulatedJob -> {
          try {
            val workMs = when (command.concurrencyPolicy) {
              ConcurrencyPolicy.Latest -> 450L
              ConcurrencyPolicy.Sequential -> 260L
              ConcurrencyPolicy.Drop -> 520L
              ConcurrencyPolicy.Concurrent -> 320L
            }
            delay(workMs)
            emit(
              LabContract.Intent.JobFinished(
                jobId = command.jobId,
                policy = command.concurrencyPolicy,
                status = JobRunStatus.Completed,
                note = "Completed in ${workMs}ms",
              ),
            )
          } catch (ce: CancellationException) {
            throw ce
          }
        }

        LabContract.Command.ExecuteHttpProbe -> {
          val res = platform.httpClient.execute(EkamHttpRequest(url = "ekam://lab/ping", method = EkamHttpMethod.GET))
          val summary = when (res) {
            is EkamResult.Success -> "HTTP ${res.value.statusCode} OK (${res.value.latencyMs}ms) • ${res.value.body}"
            is EkamResult.Failure -> "FAILED [${res.error.code}]: ${res.error.message}"
          }
          platform.logger.i("LabHttpProbe", summary)
          emit(LabContract.Intent.HttpProbeResult(summary))
        }

        LabContract.Command.ExecuteCrashingCommand -> {
          error("Simulated EffectHandler IllegalStateException (captured by CrashBreadcrumbObserver)")
        }

        LabContract.Command.ExecuteReviewCheck -> {
          val res = platform.appReviewer.recordQualifyingAction("lab_manual_trigger")
          val text = when (res) {
            is ReviewPromptResult.Triggered -> "Review Prompt Triggered! (${res.totalQualifyingActions} actions)"
            is ReviewPromptResult.ThrottledMinActions -> "Throttled: needs ${res.requiredActions} actions (${res.currentActions}/${res.requiredActions})"
            is ReviewPromptResult.ThrottledCooldown -> "Throttled: cooldown active (${res.remainingHours}h remaining)"
          }
          emit(LabContract.Intent.ReviewCheckResult(text))
        }

        LabContract.Command.ExecuteBackgroundSync -> {
          val id = "lab_sync_${platform.clock.nowEpochMillis() % 10000L}"
          platform.workScheduler.enqueueUnique(
            EkamWorkRequest(uniqueName = id, taskType = "LabTelemetrySync", payload = mapOf("source" to "lab")),
          )
        }
      }
    }

    override fun onError(command: LabContract.Command, throwable: Throwable): LabContract.Intent =
      LabContract.Intent.HttpProbeResult("Crash safely recovered by onError(): ${throwable.message}")
  }

  val store: EkamStore<LabContract.State, LabContract.Intent, LabContract.Effect> =
    ekamStore<LabContract.State, LabContract.Intent, LabContract.Effect>(
      name = "EkamLabStore",
      initialState = LabContract.State(),
      scope = scope,
      runtime = EkamRuntime(dispatchers = platform.dispatchers, clock = platform.clock),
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
      on<LabContract.Intent> { intent ->
        val transition = reducer.reduce(state, intent)
        reduce { transition.state }
        transition.effects.forEach(::effect)
        transition.commands.forEach { command ->
          runAsync(key = command.concurrencyKey, policy = command.concurrencyPolicy, retryPolicy = command.retryPolicy) {
            try {
              handler.handle(command) { result -> send(result) }
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (failure: Exception) {
              handler.onError(command, failure)?.let { send(it) }
            }
          }
        }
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
