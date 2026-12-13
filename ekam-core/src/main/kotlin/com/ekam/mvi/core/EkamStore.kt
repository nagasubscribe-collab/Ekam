package com.ekam.mvi.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Core unidirectional MVI state container powering Ekam MVI 1.0.
 *
 * Coordinates the complete Elm/Mobius loop on top of Kotlin Coroutines & Flows:
 * - Serializes every incoming [EkamIntent] through a strict FIFO actor channel into a pure
 *   synchronous [Reducer], guaranteeing ordered state commits, persistence, trace emission,
 *   one-shot effect delivery, and command scheduling with zero lock contention races.
 * - Schedules typed [EkamCommand]s on an isolated [EffectHandler] according to each command's
 *   per-key [ConcurrencyPolicy] (`Latest`, `Sequential`, `Drop`, `Concurrent`) with automatic
 *   cleanup of completed dynamic keys so infinite feeds never leak maps or coroutines.
 * - Executes declarative exponential-backoff [RetryPolicy] retries (with `maxDelayMs` cap and
 *   optional jitter) and routes terminal uncaught exceptions to [EffectHandler.onError] and
 *   [StoreObserver.onUnhandledError].
 * - Emits one-shot [EkamEffect]s via a buffered [Channel] exposed as [effects].
 * - Subscribes to reactive external [EventSource]s with [SubscriptionMode.WhileSubscribed] battery
 *   safety and crash isolation via [EventSource.onError] and [StoreObserver.onEventSourceError].
 * - Supports modular child-store composition via [connectChild], debug [TimeTravelObserver] scrubbing,
 *   and [StrictModeValidator] immutability guards controlled globally by [EkamRuntimeConfig].
 *
 * @param S Immutable [EkamState] snapshot type.
 * @param I [EkamIntent] input type.
 * @param C [EkamCommand] async command type.
 * @param E [EkamEffect] one-shot UI effect type.
 * @property name Unique store identifier used for Inspector traces, analytics, and crash breadcrumbs.
 * @param initialState Initial immutable state snapshot (possibly restored via [StateSaver]).
 * @param reducer Pure synchronous [Reducer] computing transitions.
 * @param effectHandler Isolated async command executor (defaults to a no-op handler for pure stores).
 * @param parentScope Owning [CoroutineScope] (e.g., `viewModelScope` or `TestScope`); a child
 *   `SupervisorJob` scope is derived from it so individual command failures never cancel the store.
 * @param dispatchers Injectable [EkamDispatchers] bundle for deterministic testing.
 * @param clock Injectable [EkamClock] for deterministic trace timestamps.
 * @param bootstrapCommands Optional commands scheduled automatically upon store initialization.
 * @param eventSources External reactive streams feeding intents into the store.
 * @param observers Additional read-only [StoreObserver] hooks (e.g., Analytics, Perf, Crash breadcrumbs).
 * @param enableInspector Enables [TimeTravelObserver] recording and registration in [EkamInspectorRegistry] (defaults to [EkamRuntimeConfig.enableInspectorByDefault]).
 * @param enableStrictMode Enables [StrictModeValidator] state immutability and reducer frame-budget checks (defaults to [EkamRuntimeConfig.enableStrictModeByDefault]).
 * @param onStatePersisted Optional callback invoked whenever state changes to persist compact state (e.g., via `SavedStateHandle`).
 * @param stateSnapshotter Copies state for Inspector history. Supply a deep-copy function when state
 *   contains mutable nested objects; the default identity function relies on the immutable-state contract.
 */
@OptIn(EkamExperimentalApi::class)
open class EkamStore<S : EkamState, I : EkamIntent, C : EkamCommand, E : EkamEffect>(
  val name: String,
  initialState: S,
  private val reducer: Reducer<S, I, C, E>,
  private val effectHandler: EffectHandler<C, I> = object : EffectHandler<C, I> {
    override suspend fun handle(command: C, emit: suspend (I) -> Unit) = Unit
  },
  parentScope: CoroutineScope,
  private val dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  private val clock: EkamClock = SystemEkamClock,
  private val bootstrapCommands: List<C> = emptyList(),
  private val eventSources: List<EventSource<I>> = emptyList(),
  observers: List<StoreObserver> = emptyList(),
  enableInspector: Boolean = EkamRuntimeConfig.enableInspectorByDefault,
  enableStrictMode: Boolean = EkamRuntimeConfig.enableStrictModeByDefault,
  private val onStatePersisted: ((S) -> Unit)? = null,
  private val stateSnapshotter: (S) -> S = { it },
) {
  private data class QueuedIntent<I : EkamIntent>(
    val intent: I,
    val ack: CompletableDeferred<Unit>? = null,
  )

  private data class ScheduledCommand<C : EkamCommand>(
    val command: C,
    val commandId: String,
  )

  private data class ActiveCommandJob(
    val job: Job,
    val commandId: String,
    val commandName: String,
  )

  private val storeScope = CoroutineScope(
    parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]),
  )

  @Volatile
  private var isClosed: Boolean = false

  private val intentChannel = Channel<QueuedIntent<I>>(Channel.UNLIMITED)
  // Serializes actor-driven transitions with synchronous Inspector time-travel operations.
  private val stateMutationLock = Any()
  private val _state = MutableStateFlow(initialState)

  /** Hot, conflated [StateFlow] emitting the current immutable UI state snapshot. */
  val state: StateFlow<S> = _state.asStateFlow()

  private var liveHeadState: S = initialState

  // Lossless in-process queue: one-shot effects must not be silently dropped when UI collection lags.
  private val _effects = Channel<E>(Channel.BUFFERED)

  /**
   * Bounded in-process one-shot effect [Flow] backed by a buffered, single-consumer [Channel].
   *
   * Effects remain queued until consumed or the store is closed. Multiple collectors compete for
   * events; they do not each receive a copy. Collect in Jetpack Compose via
   * `store.CollectEffects { ... }` using one lifecycle-aware collector.
   */
  val effects: Flow<E> = _effects.receiveAsFlow()

  private val _isTimeTraveling = MutableStateFlow(false)

  /** `true` while [timeTravelTo] has paused the UI on a historical snapshot. */
  val isTimeTraveling: StateFlow<Boolean> = _isTimeTraveling.asStateFlow()

  private val _timeTravelCursor = MutableStateFlow<Int?>(null)

  /** Active historical trace index when [isTimeTraveling] is `true`, or `null` when live. */
  val timeTravelCursor: StateFlow<Int?> = _timeTravelCursor.asStateFlow()

  /** Attached [TimeTravelObserver] when `enableInspector = true`, or `null` when disabled. */
  val timeTravelObserver: TimeTravelObserver? = if (enableInspector) {
    TimeTravelObserver(storeName = name).also { it.recordInitial(stateSnapshotter(initialState), clock.nowEpochMillis()) }
  } else {
    null
  }

  /** Attached [StrictModeValidator] when `enableStrictMode = true`, or `null` when disabled. */
  val strictModeValidator: StrictModeValidator? = if (enableStrictMode) {
    StrictModeValidator(enabled = true, clock = clock) { warning ->
      notifyObservers { it.onStrictModeWarning(warning) }
    }
  } else {
    null
  }

  private val allObservers: List<StoreObserver> = buildList {
    addAll(observers)
    timeTravelObserver?.let { add(it) }
    strictModeValidator?.let { add(it) }
  }

  private val inspectorHandle: InspectableStoreHandle? = timeTravelObserver?.let { observer ->
    InspectableStoreHandle(
      storeName = name,
      observer = observer,
      isTimeTraveling = isTimeTraveling,
      activeCursorIndex = timeTravelCursor,
      timeTravelTo = ::timeTravelTo,
      resumeLive = ::resumeLive,
    )
  }

  // Per-key concurrency coordination structures (all auto-evict completed dynamic keys)
  private val commandSequence = AtomicLong(0L)
  private val latestJobs = ConcurrentHashMap<String, ActiveCommandJob>()
  private val activeDropKeys = ConcurrentHashMap.newKeySet<String>()
  private val sequentialLock = Any()
  private val sequentialQueues = HashMap<String, ArrayDeque<ScheduledCommand<C>>>()
  private val childClosablesLock = Any()
  private val childClosables = mutableListOf<() -> Unit>()
  private var closed = false

  internal val trackedConcurrencyKeyCount: Int
    get() = latestJobs.size + activeDropKeys.size + synchronized(sequentialLock) { sequentialQueues.size }

  init {
    inspectorHandle?.let { EkamInspectorRegistry.register(it) }

    // The parent scope may be cancelled without an explicit close() call. Close both
    // channels when the derived store scope completes so producers cannot enqueue work
    // after its actor has stopped and effect collectors are not left waiting indefinitely.
    storeScope.coroutineContext[Job]?.invokeOnCompletion {
      // Route parent cancellation through the same idempotent lifecycle transition as close().
      // This marks the store closed, closes channels normally, and cleans up connected children.
      close()
    }

    startIntentActor()
    startEventSources()

    if (bootstrapCommands.isNotEmpty()) {
      storeScope.launch {
        bootstrapCommands.forEach { scheduleCommand(it) }
      }
    }
  }

  private fun startIntentActor() {
    storeScope.launch {
      try {
        for (queued in intentChannel) {
          try {
            synchronized(stateMutationLock) {
              processIntentSerialized(queued.intent)
            }
            queued.ack?.complete(Unit)
          } catch (ce: CancellationException) {
            queued.ack?.cancel(ce)
            throw ce
          } catch (t: Throwable) {
            queued.ack?.completeExceptionally(t)
          }
        }
      } finally {
        while (true) {
          val pending = intentChannel.tryReceive().getOrNull() ?: break
          pending.ack?.completeExceptionally(
            IllegalStateException("EkamStore '$name' stopped before the intent was processed."),
          )
        }
      }
    }
  }

  /**
   * Non-suspending, allocation-free FIFO entry point for UI callbacks and external triggers to
   * submit an [intent] into the store's unidirectional loop.
   *
   * @param intent Action or event to reduce.
   */
  fun dispatch(intent: I) {
    synchronized(childClosablesLock) {
      if (closed || storeScope.coroutineContext[Job]?.isActive != true) return
      intentChannel.trySend(QueuedIntent(intent))
    }
  }

  /**
   * Suspending FIFO entry point that waits until [intent] has been reduced, persisted, observed,
   * and its effects/commands scheduled. Ideal for deterministic virtual-time tests and sequential
   * `EffectHandler` flows.
   *
   * @param intent Action or event to reduce.
   */
  suspend fun send(intent: I) {
    if (isClosed) {
      throw IllegalStateException("EkamStore '$name' is closed; intent was not accepted.")
    }
    val ack = CompletableDeferred<Unit>()
    val queued = synchronized(childClosablesLock) {
      if (closed || storeScope.coroutineContext[Job]?.isActive != true) {
        throw IllegalStateException("EkamStore '$name' is closed; intent was not accepted.")
      }
      intentChannel.trySend(QueuedIntent(intent, ack))
    }
    if (queued.isFailure) {
      throw IllegalStateException("EkamStore '$name' is closed; intent was not accepted.")
    }
    ack.await()
  }

  /**
   * Internal suspending dispatch used by in-flight commands, [EventSource] collectors, and
   * connected child stores. Converts shutdown races into [CancellationException] so normal
   * store closure never triggers spurious [RetryPolicy] retries or false error reports.
   */
  private suspend fun sendFromInternal(intent: I) {
    if (isClosed || !storeScope.isActive) {
      throw CancellationException("EkamStore '$name' is closed.")
    }
    try {
      send(intent)
    } catch (ise: IllegalStateException) {
      if (isClosed || !storeScope.isActive) {
        throw CancellationException("EkamStore '$name' closed while processing internal intent.").apply {
          initCause(ise)
        }
      }
      throw ise
    }
  }

  private fun processIntentSerialized(intent: I) {
    if (_isTimeTraveling.value) {
      // Automatically resume live head before processing a new live user intent
      resumeLive()
    }

    notifyObservers { it.onIntentReceived(name, intent) }

    val previous = _state.value
    val startNanos = System.nanoTime()
    val transition = reducer.reduce(previous, intent)
    val durationMicros = (System.nanoTime() - startNanos) / 1_000L

    liveHeadState = transition.state
    _state.value = transition.state

    if (transition.state != previous) {
      onStatePersisted?.invoke(transition.state)
    }

    if (allObservers.isNotEmpty()) {
      val diffs = if (timeTravelObserver != null) {
        StateDiffCalculator.diff(previous, transition.state)
      } else {
        emptyList()
      }
      val trace = TraceEntry(
        index = 0,
        storeName = name,
        timestampMs = clock.nowEpochMillis(),
        intentSummary = intent.toString(),
        stateSnapshot = if (timeTravelObserver != null) stateSnapshotter(transition.state) else transition.state,
        stateSummary = if (timeTravelObserver != null) transition.state.toString() else "",
        diffs = diffs,
        commands = transition.commands.map { "${it::class.simpleName}[${it.concurrencyPolicy.name}]" },
        effects = transition.effects.map { it.toString() },
        reducerDurationMicros = durationMicros,
      )
      notifyObservers { it.onTransition(trace) }
    }

    transition.effects.forEach { effect ->
      if (_effects.trySend(effect).isFailure) {
        notifyObservers { it.onEffectDropped(name, effect) }
      }
    }

    transition.commands.forEach { command ->
      scheduleCommand(command)
    }
  }

  private fun scheduleCommand(command: C) {
    // Serialize scheduling with close(): otherwise a command can pass through this method
    // after close() has cleared the per-key registries, leaving stale Drop/Sequential keys.
    synchronized(childClosablesLock) {
      if (closed) return
      scheduleCommandWhileOpen(command, "$name-command-${commandSequence.incrementAndGet()}")
    }
  }

  private fun scheduleCommandWhileOpen(command: C, commandId: String) {
    val key = command.concurrencyKey
    val cmdName = command::class.simpleName ?: "Command"
    notifyCommandEvent(cmdName, command.concurrencyPolicy, key, CommandOutcome.Scheduled, commandId = commandId)
    // Observers are synchronous and may re-enter close() on this same thread.
    if (closed) return

    when (command.concurrencyPolicy) {
      ConcurrencyPolicy.Concurrent -> {
        storeScope.launch(dispatchers.default) {
          executeWithRetry(command, commandId)
        }
      }

      ConcurrencyPolicy.Latest -> {
        val previous = latestJobs[key]
        if (previous != null && previous.job.isActive) {
          previous.job.cancel(CancellationException("Superseded by newer Latest command ($cmdName)"))
          notifyCommandEvent(
            previous.commandName,
            ConcurrencyPolicy.Latest,
            key,
            CommandOutcome.CancelledByLatest,
            "Cancelled by newer command $cmdName",
            commandId = previous.commandId,
          )
          if (closed) return
        }
        val newJob = storeScope.launch(dispatchers.default) {
          executeWithRetry(command, commandId)
        }
        val active = ActiveCommandJob(newJob, commandId, cmdName)
        latestJobs[key] = active
        newJob.invokeOnCompletion {
          latestJobs.remove(key, active)
        }
      }

      ConcurrencyPolicy.Drop -> {
        if (!activeDropKeys.add(key)) {
          notifyCommandEvent(
            cmdName,
            ConcurrencyPolicy.Drop,
            key,
            CommandOutcome.DroppedWhileBusy,
            "Ignored while '$key' is busy",
            commandId = commandId,
          )
          return
        }
        storeScope.launch(dispatchers.default) {
          try {
            executeWithRetry(command, commandId)
          } finally {
            activeDropKeys.remove(key)
          }
        }
      }

      ConcurrencyPolicy.Sequential -> {
        val scheduled = ScheduledCommand(command, commandId)
        val workerQueue = synchronized(sequentialLock) {
          val existing = sequentialQueues[key]
          if (existing != null) {
            existing.addLast(scheduled)
            null
          } else {
            ArrayDeque<ScheduledCommand<C>>().apply { addLast(scheduled) }
              .also { sequentialQueues[key] = it }
          }
        }
        if (workerQueue != null) startSequentialWorker(key, workerQueue)
      }
    }
  }

  private fun startSequentialWorker(key: String, workerQueue: ArrayDeque<ScheduledCommand<C>>) {
    storeScope.launch(dispatchers.default) {
      try {
        while (true) {
          val next = synchronized(sequentialLock) {
            if (sequentialQueues[key] !== workerQueue) return@launch
            if (workerQueue.isEmpty()) {
              sequentialQueues.remove(key)
              return@launch
            }
            workerQueue.removeFirst()
          }

          try {
            executeWithRetry(next.command, next.commandId)
          } catch (ce: CancellationException) {
            throw ce
          } catch (exception: Exception) {
            // executeWithRetry reports terminal command failures before invoking onError().
            // If that user callback throws, do not report the same command failure twice.
            // Continue draining the FIFO so one broken error callback cannot strand later work.
          }
        }
      } finally {
        val shouldRestart = synchronized(sequentialLock) {
          if (sequentialQueues[key] !== workerQueue) {
            false
          } else if (workerQueue.isEmpty()) {
            sequentialQueues.remove(key)
            false
          } else {
            true
          }
        }
        // Preserve queued work after an unexpected exit without touching a newer queue for key.
        if (shouldRestart) startSequentialWorker(key, workerQueue)
      }
    }
  }

  private suspend fun executeWithRetry(command: C, commandId: String) {
    val cmdName = command::class.simpleName ?: "Command"
    val retry = command.retryPolicy
    val maxAttempts = retry?.maxAttempts ?: 1
    var delayMs = retry?.initialDelayMs ?: 0L

    var attempt = 1
    while (attempt <= maxAttempts) {
      val attemptStartedAtNanos = System.nanoTime()
      notifyCommandEvent(
        cmdName,
        command.concurrencyPolicy,
        command.concurrencyKey,
        CommandOutcome.Started,
        commandId = commandId,
        attempt = attempt,
      )
      try {
        effectHandler.handle(command) { resultIntent ->
          try {
            sendFromInternal(resultIntent)
          } catch (ce: CancellationException) {
            throw ce
          } catch (t: Throwable) {
            throw ResultIntentProcessingException(t)
          }
        }
        notifyCommandEvent(
          cmdName,
          command.concurrencyPolicy,
          command.concurrencyKey,
          CommandOutcome.Executed,
          commandId = commandId,
          attempt = attempt,
          durationMillis = ((System.nanoTime() - attemptStartedAtNanos).coerceAtLeast(0L) / 1_000_000L),
        )
        return
      } catch (ce: CancellationException) {
        if (ce.message?.contains("Superseded by newer Latest command") != true) {
          notifyCommandEvent(
            cmdName,
            command.concurrencyPolicy,
            command.concurrencyKey,
            CommandOutcome.Cancelled,
            ce.message.orEmpty(),
            commandId = commandId,
            attempt = attempt,
            durationMillis = ((System.nanoTime() - attemptStartedAtNanos).coerceAtLeast(0L) / 1_000_000L),
          )
        }
        throw ce
      } catch (resultFailure: ResultIntentProcessingException) {
        val cause = resultFailure.cause ?: resultFailure
        notifyCommandEvent(
          cmdName,
          command.concurrencyPolicy,
          command.concurrencyKey,
          CommandOutcome.Failed,
          "Result intent processing failed: " + (cause.message ?: cause::class.simpleName.orEmpty()),
          commandId = commandId,
          attempt = attempt,
          durationMillis = ((System.nanoTime() - attemptStartedAtNanos).coerceAtLeast(0L) / 1_000_000L),
        )
        notifyObservers { it.onUnhandledError(name, command, cause) }
        return
      } catch (t: Throwable) {
        val canRetry = retry != null && attempt < maxAttempts && retry.shouldRetry(t)
        if (canRetry) {
          val effectiveDelayMs = retry.computeDelayMs(delayMs)
          notifyCommandEvent(
            cmdName,
            command.concurrencyPolicy,
            command.concurrencyKey,
            CommandOutcome.Retried,
            "Attempt $attempt failed (${t.message}); retrying in ${effectiveDelayMs}ms",
            commandId = commandId,
            attempt = attempt,
            durationMillis = ((System.nanoTime() - attemptStartedAtNanos).coerceAtLeast(0L) / 1_000_000L),
          )
          if (effectiveDelayMs > 0L) delay(effectiveDelayMs)
          delayMs = (delayMs * retry.backoffMultiplier).toLong().coerceAtMost(retry.maxDelayMs)
          attempt++
        } else {
          notifyCommandEvent(
            cmdName,
            command.concurrencyPolicy,
            command.concurrencyKey,
            CommandOutcome.Failed,
            t.message ?: t::class.simpleName.orEmpty(),
            commandId = commandId,
            attempt = attempt,
            durationMillis = ((System.nanoTime() - attemptStartedAtNanos).coerceAtLeast(0L) / 1_000_000L),
          )
          notifyObservers { it.onUnhandledError(name, command, t) }
          val recoveryIntent = effectHandler.onError(command, t)
          if (recoveryIntent != null) {
            sendFromInternal(recoveryIntent)
          }
          return
        }
      }
    }
  }

  private class ResultIntentProcessingException(cause: Throwable) :
    RuntimeException("Failed to process an intent emitted by an effect handler.", cause)

  /**
   * Diagnostic observers must not interrupt state reduction or command lifecycle.
   * Catch ordinary callback exceptions while allowing cancellation and JVM Errors to propagate.
   */
  private inline fun notifyObservers(callback: (StoreObserver) -> Unit) {
    allObservers.forEach { observer ->
      try {
        callback(observer)
      } catch (cancellation: CancellationException) {
        throw cancellation
      } catch (_: Exception) {
        // Ordinary observer failures are isolated from the store's core execution path.
      }
    }
  }

  private fun notifyCommandEvent(
    commandName: String,
    policy: ConcurrencyPolicy,
    key: String,
    outcome: CommandOutcome,
    detail: String = "",
    commandId: String = "",
    attempt: Int? = null,
    durationMillis: Long? = null,
  ) {
    if (allObservers.isEmpty()) return
    val event = CommandTraceEvent(
      storeName = name,
      timestampMs = clock.nowEpochMillis(),
      commandName = commandName,
      policy = policy,
      key = key,
      outcome = outcome,
      detail = detail,
      commandId = commandId,
      attempt = attempt,
      durationMillis = durationMillis,
    )
    notifyObservers { it.onCommandEvent(event) }
  }

  private fun startEventSources() {
    eventSources.forEach { source ->
      when (val mode = source.mode) {
        SubscriptionMode.AlwaysActive -> {
          storeScope.launch {
            collectEventSourceSafely(source)
          }
        }

        is SubscriptionMode.WhileSubscribed -> {
          storeScope.launch {
            val lifecycleLock = Any()
            var activeJob: Job? = null
            var stopJob: Job? = null
            _state.subscriptionCount
              .map { it > 0 }
              .distinctUntilChanged()
              .collect { hasSubscribers ->
                if (hasSubscribers) {
                  val pendingStop = synchronized(lifecycleLock) {
                    stopJob.also {
                      stopJob = null
                      it?.cancel()
                    }
                  }
                  pendingStop?.join()

                  // A timeout may already have cancelled the old collector. Wait for its
                  // upstream finally block to finish before starting a replacement collector.
                  val previousCollector = synchronized(lifecycleLock) {
                    activeJob?.takeIf { !it.isCompleted }
                  }
                  previousCollector?.join()

                  synchronized(lifecycleLock) {
                    if (_state.subscriptionCount.value > 0 &&
                      (activeJob == null || activeJob?.isCompleted == true)
                    ) {
                      activeJob = storeScope.launch {
                        collectEventSourceSafely(source)
                      }
                    }
                  }
                } else {
                  synchronized(lifecycleLock) {
                    stopJob?.cancel()
                    stopJob = storeScope.launch {
                      if (mode.stopTimeoutMs > 0L) delay(mode.stopTimeoutMs)
                      // Let a subscriber arriving at the timeout boundary publish its
                      // subscription-count update before deciding whether the source should stop.
                      yield()
                      val collectorToStop = synchronized(lifecycleLock) {
                        if (_state.subscriptionCount.value == 0) activeJob else null
                      }
                      if (collectorToStop != null) {
                        // Re-check after yielding as a subscriber may arrive between the first
                        // count read and cancellation of the upstream collector.
                        yield()
                        val stillUnsubscribed = synchronized(lifecycleLock) {
                          activeJob === collectorToStop && _state.subscriptionCount.value == 0
                        }
                        if (stillUnsubscribed) {
                          collectorToStop.cancelAndJoin()
                          synchronized(lifecycleLock) {
                            if (activeJob === collectorToStop &&
                              collectorToStop.isCompleted &&
                              _state.subscriptionCount.value == 0
                            ) {
                              activeJob = null
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
          }
        }
      }
    }
  }

  private class EventSourceCompletedException(sourceName: String) :
    RuntimeException("Event source '$sourceName' completed; reconnecting because a retry policy is configured.")

  private suspend fun collectEventSourceSafely(source: EventSource<I>) {
    val retry = source.retryPolicy
    source.observe()
      .onCompletion { cause ->
        if (cause == null && retry != null) throw EventSourceCompletedException(source.name)
      }
      // retryWhen is upstream-only: exceptions from send(intent) in the downstream collector
      // cannot be mistaken for an upstream disconnect or cause an external event to be replayed.
      .retryWhen { cause, retryIndex ->
        val retryNumber = retryIndex.toInt() + 1
        val shouldRetry = retry != null &&
          retryNumber < retry.maxAttempts &&
          cause !is CancellationException &&
          retry.shouldRetry(cause)
        if (shouldRetry) delay(retry!!.computeDelayMs(retryNumber))
        shouldRetry
      }
      .catch { failure ->
        if (failure is CancellationException) throw failure
        notifyObservers { it.onEventSourceError(name, source.name, failure) }
        val recoveryIntent = source.onError?.invoke(failure)
        if (recoveryIntent != null) dispatch(recoveryIntent)
      }
      .collect { intent -> sendFromInternal(intent) }
  }

  /**
   * Composes an independent [child] store into this parent store via explicit unidirectional
   * state projection and child-effect-to-parent-intent forwarding (ADR-006).
   *
   * When [close] is invoked on the parent store, the child subscriptions and [child] itself are
   * automatically closed.
   *
   * @param child Independent child [EkamStore] to connect.
   * @param mapStateToParentIntent Maps each child state update to a parent [EkamIntent], or `null` to skip.
   * @param mapEffectToParentIntent Optional mapper forwarding child one-shot effects as parent [EkamIntent]s.
   */
  fun <CS : EkamState, CI : EkamIntent, CC : EkamCommand, CE : EkamEffect> connectChild(
    child: EkamStore<CS, CI, CC, CE>,
    mapStateToParentIntent: (CS) -> I?,
    mapEffectToParentIntent: ((CE) -> I?)? = null,
  ) {
    val childJob = child.storeScope.coroutineContext[Job]
    if (childJob?.isActive != true) {
      child.close()
      return
    }

    lateinit var stateJob: Job
    var effectJob: Job? = null
    lateinit var cleanup: () -> Unit
    val registered = synchronized(childClosablesLock) {
      if (closed || isClosed) {
        false
      } else {
        stateJob = storeScope.launch(start = CoroutineStart.LAZY) {
          child.state.collect { childState ->
            mapStateToParentIntent(childState)?.let { sendFromInternal(it) }
          }
        }
        if (mapEffectToParentIntent != null) {
          effectJob = storeScope.launch(start = CoroutineStart.LAZY) {
            child.effects.collect { childEffect ->
              mapEffectToParentIntent(childEffect)?.let { sendFromInternal(it) }
            }
          }
        }
        cleanup = {
          stateJob.cancel()
          effectJob?.cancel()
          child.close()
        }
        childClosables += cleanup
        true
      }
    }
    if (!registered) {
      child.close()
      return
    }

    // Register completion before starting either collector. invokeOnCompletion may run
    // immediately if the child raced with closure after the initial active check.
    childJob.invokeOnCompletion {
      cleanup()
      synchronized(childClosablesLock) {
        childClosables.remove(cleanup)
      }
    }
    if (childJob.isActive) {
      stateJob.start()
      effectJob?.start()
    } else {
      cleanup()
      synchronized(childClosablesLock) {
        childClosables.remove(cleanup)
      }
    }
  }
  /**
   * Jumps [state] to a historical recorded snapshot identified by [traceIndex] without re-executing
   * commands or side effects. Dispatching any new live intent automatically invokes [resumeLive].
   *
   * @param traceIndex Target [TraceEntry.index] captured by [timeTravelObserver].
   */
  @Suppress("UNCHECKED_CAST")
  fun timeTravelTo(traceIndex: Int) {
    synchronized(stateMutationLock) {
      val entries = timeTravelObserver?.entries?.value ?: return
      val target = entries.firstOrNull { it.index == traceIndex } ?: return
      // Snapshot first so a throwing application copier cannot leave time-travel flags
      // claiming that the store moved when the visible state was never restored.
      val restoredState = stateSnapshotter(target.stateSnapshot as S)
      _isTimeTraveling.value = true
      _timeTravelCursor.value = traceIndex
      _state.value = restoredState
    }
  }

  /**
   * Exits Time-Travel Mode and restores [state] to the latest live head snapshot.
   */
  fun resumeLive() {
    synchronized(stateMutationLock) {
      if (_isTimeTraveling.value) {
        _isTimeTraveling.value = false
        _timeTravelCursor.value = null
        _state.value = liveHeadState
      }
    }
  }

  /**
   * Cancels all active coroutines, closes connected child stores and queued intent/sequential
   * resources, and performs instance-safe unregistration from [EkamInspectorRegistry].
   */
  open fun close() {
    isClosed = true
    val childrenToClose = synchronized(childClosablesLock) {
      if (closed) return
      closed = true
      childClosables.toList().also { childClosables.clear() }
    }
    var cleanupFailure: Throwable? = null
    childrenToClose.forEach { cleanup ->
      try {
        cleanup()
      } catch (failure: Throwable) {
        if (cleanupFailure == null) cleanupFailure = failure
        else cleanupFailure!!.addSuppressed(failure)
      }
    }
    storeScope.cancel()
    intentChannel.close()
    while (true) {
      val pending = intentChannel.tryReceive().getOrNull() ?: break
      pending.ack?.completeExceptionally(
        IllegalStateException("EkamStore '$name' closed before the intent was processed."),
      )
    }
    _effects.close()
    synchronized(sequentialLock) {
      sequentialQueues.clear()
    }
    latestJobs.clear()
    activeDropKeys.clear()
    inspectorHandle?.let { EkamInspectorRegistry.unregister(it) }
    cleanupFailure?.let { throw it }
  }
}
