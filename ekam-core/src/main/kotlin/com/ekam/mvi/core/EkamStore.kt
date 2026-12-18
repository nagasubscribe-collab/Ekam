package com.ekam.mvi.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Progressive Ekam 1.0 store API.
 *
 * One DSL describes synchronous transitions, one-shot effects, and asynchronous tasks. The store
 * contract has no command type parameter: asynchronous work is compiled into internal typed
 * [TaskDescriptor]s by the builder.
 */
@OptIn(EkamExperimentalApi::class)
class EkamStore<S : EkamState, I : EkamIntent, E : EkamEffect> internal constructor(
  val name: String,
  initialState: S,
  parentScope: CoroutineScope,
  private val runtime: EkamRuntime,
  private val config: EkamStoreConfig,
  private val handlers: Map<Class<out I>, TransitionHandler<S, I, E>>,
  private val eventSources: List<EventSource<I>>,
  private val persistence: StatePersistence<S>?,
  private val onStatePersisted: ((S) -> Unit)?,
  private val onClose: (() -> Unit)?,
) : AutoCloseable {
  private data class QueuedIntent<I : EkamIntent>(
    val intent: I,
    val acknowledgement: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
  )

  private val storeJob = SupervisorJob(parentScope.coroutineContext[Job])
  private val scope = CoroutineScope(parentScope.coroutineContext + storeJob)
  private val observerJob = SupervisorJob()
  private val observerScope = CoroutineScope(parentScope.coroutineContext + observerJob)
  private val observers: List<StoreObserver> = runtime.observers
  private val shouldBuildTransitionTrace = observers.any { it.requiresTransitionTrace }
  private val observerQueue = Channel<(StoreObserver) -> Unit>(config.observerBufferCapacity)
  private val observerWorkerJob: Job? =
    if (observers.isNotEmpty()) {
      observerScope.launch(runtime.dispatchers.default) {
        for (notification in observerQueue) {
          observers.forEach { observer ->
            try {
              notification(observer)
            } catch (_: Exception) {
              // Observer callbacks are diagnostics; failures must not affect actor execution or peers.
            }
          }
        }
      }.also { worker -> worker.invokeOnCompletion { observerJob.cancel() } }
    } else {
      null
    }
  private val persistenceJob = SupervisorJob()
  private val persistenceScope = CoroutineScope(parentScope.coroutineContext + persistenceJob)
  private val persistenceQueue = Channel<S>(Channel.CONFLATED)
  private val persistenceWorkerJob: Job? =
    if (persistence != null || onStatePersisted != null) {
      persistenceScope.launch(runtime.dispatchers.io) {
        for (snapshot in persistenceQueue) {
          try {
            persistence?.persist(snapshot)
            onStatePersisted?.invoke(snapshot)
          } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancelled
            reportPersistenceFailure(cancelled)
          } catch (failure: Exception) {
            reportPersistenceFailure(failure)
          }
        }
      }.also { worker -> worker.invokeOnCompletion { persistenceJob.cancel() } }
    } else {
      null
    }
  private val queue = Channel<QueuedIntent<I>>(
    capacity = config.intentBufferCapacity,
    onUndeliveredElement = { queued ->
      queued.acknowledgement?.completeExceptionally(
        IllegalStateException("Ekam 1.0 store '$name' closed before processing the intent."),
      )
    },
  )
  private val effectQueue = Channel<E>(config.effectBufferCapacity)
  private val eventQueue = Channel<StoreEvent>(config.eventBufferCapacity)
  private val storeId = UUID.randomUUID().toString()
  private val closed = AtomicBoolean(false)
  private val channelsClosed = AtomicBoolean(false)
  private val onCloseInvoked = AtomicBoolean(false)
  private val mutableDroppedEventCount = MutableStateFlow(0L)
  private val mutableDroppedEffectCount = MutableStateFlow(0L)
  private val mutableDroppedObserverNotificationCount = MutableStateFlow(0L)
  private val transitionSequence = AtomicLong(0L)
  private val latestJobs = ConcurrentHashMap<String, Job>()
  private val dropKeys = ConcurrentHashMap.newKeySet<String>()
  // Keep lane mutexes for the store lifetime: removing a mutex while waiters exist can split a lane.
  private val sequentialQueues = ConcurrentHashMap<String, Channel<TaskDescriptor<I>>>()
  private val sequentialWorkers = ConcurrentHashMap<String, Job>()
  private val taskIdSequence = AtomicLong(0L)
  private val mutableState = MutableStateFlow(initialState)
  private val stateSubscriptionCount = MutableStateFlow(0)
  private val stateLock = Any()
  private val childConnectionsLock = Any()
  private val childConnectionAttached = AtomicBoolean(false)
  private val childConnections = ConcurrentHashMap.newKeySet<EkamChildConnection>()
  // Retain detached/closing connections until closeAndJoin has awaited their collectors and child jobs.
  private val closingChildConnections = ConcurrentHashMap.newKeySet<EkamChildConnection>()

  internal val lifecycleJob: Job
    get() = storeJob

  /**
   * Current immutable state snapshot. The wrapper tracks active collectors so WhileSubscribed
   * event sources do not depend on MutableStateFlow's implementation-specific subscription count.
   */
  val state: StateFlow<S> = object : StateFlow<S> by mutableState {
    override suspend fun collect(collector: FlowCollector<S>): Nothing {
      stateSubscriptionCount.update { it + 1 }
      try {
        mutableState.collect(collector)
      } finally {
        stateSubscriptionCount.update { (it - 1).coerceAtLeast(0) }
      }
    }
  }

  /** Single-consumer one-shot effects. Multiple collectors compete for events. */
  val effects: Flow<E> = effectQueue.receiveAsFlow()

  /**
   * Bounded, single-consumer runtime event stream, distinct from the serialized tooling protocol.
   * Multiple collectors compete for events; they do not each receive a broadcast copy. Events that
   * cannot be enqueued are dropped and counted by [droppedEventCount]. Use [runtime.observers] for
   * multi-observer diagnostics that must fan out to each registered observer.
   */
  val events: Flow<StoreEvent> = eventQueue.receiveAsFlow()

  /** Number of runtime events dropped because the bounded diagnostic queue was full or closed. */
  val droppedEventCount: StateFlow<Long> = mutableDroppedEventCount.asStateFlow()

  /** Number of one-shot effects dropped because the bounded effect queue was full or closed. */
  val droppedEffectCount: StateFlow<Long> = mutableDroppedEffectCount.asStateFlow()

  /** Number of observer notifications dropped because the bounded diagnostics queue was full. */
  val droppedObserverNotificationCount: StateFlow<Long> =
    mutableDroppedObserverNotificationCount.asStateFlow()

  init {
    notifyLifecycleObservers { it.onStoreCreated(name, storeId, initialState) }
    scope.launch {
      try {
        for (queued in queue) {
          try {
            process(queued.intent)
            queued.acknowledgement?.complete(Unit)
          } catch (cancelled: CancellationException) {
            queued.acknowledgement?.completeExceptionally(cancelled)
            // A handler may throw CancellationException as an application failure. Only
            // cancellation of the actor's own job should terminate the serialized consumer.
            if (!currentCoroutineContext().isActive) throw cancelled
            publishEvent(
              IntentProcessingFailedEvent(
                storeName = name,
                occurredAtEpochMs = runtime.clock.nowEpochMillis(),
                intentType = queued.intent.javaClass.simpleName,
                message = cancelled.message ?: "Intent handler cancelled",
              ),
            )
          } catch (failure: Exception) {
            publishEvent(
              IntentProcessingFailedEvent(
                storeName = name,
                occurredAtEpochMs = runtime.clock.nowEpochMillis(),
                intentType = queued.intent.javaClass.simpleName,
                message = failure.message ?: failure::class.java.simpleName,
              ),
            )
            queued.acknowledgement?.completeExceptionally(failure)
          }
        }
      } finally {
        while (true) {
          val pending = queue.tryReceive().getOrNull() ?: break
          pending.acknowledgement?.completeExceptionally(
            IllegalStateException("Ekam 1.0 store '" + name + "' closed before processing the intent."),
          )
        }
      }
    }
    storeJob.invokeOnCompletion {
      if (closed.compareAndSet(false, true)) {
        val children = synchronized(childConnectionsLock) {
          childConnections.toList().also {
            childConnections.clear()
            closingChildConnections.addAll(it)
          }
        }
        children.forEach(EkamChildConnection::close)
      }
      closeChannels()
    }
  }

  /** Starts configured event sources after DSL child and lifecycle configuration is installed. */
  internal fun start() {
    startEventSources()
  }

  /** Enqueues an intent without waiting for its transition to commit. */
  fun dispatch(intent: I): Boolean {
    if (closed.get()) return false
    val result = queue.trySend(QueuedIntent(intent))
    if (result.isFailure && !closed.get()) {
      publishEvent(IntentDroppedEvent(name, runtime.clock.nowEpochMillis(), intent.javaClass.simpleName))
    }
    return result.isSuccess
  }

  /** Enqueues an intent and waits until its synchronous transition has committed. */
  suspend fun send(intent: I) {
    currentCoroutineContext().ensureActive()
    check(!closed.get()) { "Ekam 1.0 store '" + name + "' is closed." }
    val acknowledgement = kotlinx.coroutines.CompletableDeferred<Unit>()
    // Suspending send applies backpressure for tasks, event sources, and child forwarding.
    // Use dispatch() when the caller explicitly wants a non-blocking drop-on-overload contract.
    queue.send(QueuedIntent(intent, acknowledgement))
    acknowledgement.await()
  }

  private fun process(intent: I) {
    synchronized(stateLock) {
    publishEvent(
      IntentAcceptedEvent(
        storeName = name,
        occurredAtEpochMs = runtime.clock.nowEpochMillis(),
        intentType = intent.javaClass.simpleName,
      ),
    )
    val exactHandler = handlers[intent.javaClass]
    val handler = exactHandler ?: run {
      val candidates = handlers.entries.filter { (registeredType, _) ->
        registeredType.isAssignableFrom(intent.javaClass)
      }
      if (candidates.isEmpty()) {
        publishEvent(
          UnhandledIntentEvent(
            storeName = name,
            occurredAtEpochMs = runtime.clock.nowEpochMillis(),
            intentType = intent.javaClass.simpleName,
          ),
        )
        if (config.failOnUnhandledIntent) {
          throw IllegalArgumentException("No Ekam 1.0 handler registered for intent '" + intent.javaClass.name + "'.")
        }
        return
      }
      // A supertype handler is selected only when it is the unique most-specific
      // registered type. Registration order must never determine runtime behavior.
      val mostSpecific = candidates.filter { candidate ->
        candidates.all { other -> other.key.isAssignableFrom(candidate.key) }
      }
      if (mostSpecific.size != 1) {
        val matchingTypes = candidates.map { it.key.name }.sorted().joinToString()
        throw IllegalArgumentException(
          "Ambiguous Ekam 1.0 handlers for intent '" + intent.javaClass.name +
            "'. Register an exact handler or remove competing supertypes. Matches: " + matchingTypes,
        )
      }
      mostSpecific.single().value
    }
    notifyObservers { it.onIntentReceived(name, storeId, intent) }
    val previousState = mutableState.value
    val reducerStartedAtNanos = System.nanoTime()
    val transition = TransitionScope<S, I, E>(previousState) {
      name + "-task-" + taskIdSequence.incrementAndGet()
    }.apply {
      handler.handle(this, intent)
    }
    val reducerDurationMicros = (System.nanoTime() - reducerStartedAtNanos) / 1_000L
    val nextSequence = transitionSequence.incrementAndGet()
    mutableState.value = transition.currentState
    val committedAtEpochMs = runtime.clock.nowEpochMillis()
    if (shouldBuildTransitionTrace) {
      val trace = TraceEntry(
        index = nextSequence.toInt(),
        storeName = name,
        timestampMs = committedAtEpochMs,
        intentSummary = intent.toString(),
        stateSnapshot = transition.currentState,
        stateSummary = transition.currentState.toString(),
        diffs = StateDiffCalculator.diff(previousState, transition.currentState),
        commands = transition.tasks.map { "${it.typeName}[${it.concurrencyPolicy.name}]" },
        effects = transition.effects.map { it.toString() },
        reducerDurationMicros = reducerDurationMicros,
        storeId = storeId,
      )
      notifyObservers { it.onTransition(trace) }
    }
    if (transition.currentState != previousState && (persistence != null || onStatePersisted != null)) {
      persistenceQueue.trySend(transition.currentState)
    }
    val committedEvent = TransitionCommittedEvent(
      storeName = name,
      occurredAtEpochMs = committedAtEpochMs,
      transitionSequence = nextSequence,
      intentType = intent.javaClass.simpleName,
      reducerDurationMicros = reducerDurationMicros,
    )
    publishEvent(committedEvent)
    notifyObservers { it.onTransitionCommitted(committedEvent) }
    transition.effects.forEach { effect ->
      if (effectQueue.trySend(effect).isFailure) {
        mutableDroppedEffectCount.update { it + 1L }
        notifyObservers { it.onEffectDropped(name, effect) }
      }
    }
    transition.tasks.forEach(::schedule)
    }
  }

  private fun startEventSources() {
    eventSources.forEach { source ->
      when (val mode = source.mode) {
        SubscriptionMode.AlwaysActive -> scope.launch { collectEventSourceSafely(source) }
        is SubscriptionMode.WhileSubscribed -> scope.launch {
          var sourceJob: Job? = null
          var stopJob: Job? = null
          stateSubscriptionCount
            .map { it > 0 }
            .distinctUntilChanged()
            .collect { hasSubscribers ->
              if (hasSubscribers) {
                // The stop timer must not run inside this collector: doing so blocks
                // subscription updates while a new collector is arriving.
                stopJob?.cancel()
                stopJob = null
                if (sourceJob?.isActive != true) {
                  sourceJob = launch { collectEventSourceSafely(source) }
                }
              } else if (sourceJob?.isActive == true && stopJob == null) {
                stopJob = launch {
                  delay(mode.stopTimeoutMs)
                  if (stateSubscriptionCount.value == 0) {
                    sourceJob?.cancelAndJoin()
                    sourceJob = null
                  }
                  stopJob = null
                }
              }
            }
          stopJob?.cancelAndJoin()
          sourceJob?.cancelAndJoin()
        }
      }
    }
  }

  private suspend fun collectEventSourceSafely(source: EventSource<I>) {
    val retry = source.retryPolicy
    // Keep send() inside the upstream flow so handler/result-routing failures are
    // observed by retryWhen/catch instead of escaping the event-source supervisor.
    flow<I> { source.observe().collect { send(it) } }
      .retryWhen { failure, retryIndex ->
        val attempt = retryIndex.toInt() + 1
        val eligible = retry != null && attempt < retry.maxAttempts && failure !is CancellationException &&
          try { retry.shouldRetry(failure) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
        if (eligible) delay(requireNotNull(retry).computeDelayMs(attempt))
        eligible
      }
      .catch { failure ->
        if (failure is CancellationException) throw failure
        val recovery = try {
          source.onError?.invoke(failure)
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (callbackFailure: Exception) {
          if (callbackFailure !== failure) failure.addSuppressed(callbackFailure)
          null
        }
        notifyObservers { it.onEventSourceError(name, source.name, failure) }
        publishEvent(
          EventSourceFailedEvent(
            storeName = name,
            occurredAtEpochMs = runtime.clock.nowEpochMillis(),
            sourceName = source.name,
            message = failure.message ?: failure::class.java.simpleName,
          ),
        )
        recovery?.let(::dispatch)
      }
      .collect()
  }

  private fun schedule(task: TaskDescriptor<I>) {
    if (closed.get()) return
    publishTask(task, TaskLifecycleOutcome.SCHEDULED)
    when (task.concurrencyPolicy) {
      ConcurrencyPolicy.Concurrent -> launchTask(task)
      ConcurrencyPolicy.Latest -> {
        latestJobs.remove(task.concurrencyKey)?.cancel(
          CancellationException("Superseded by a newer task for '" + task.concurrencyKey + "'."),
        )
        lateinit var job: Job
        job = launchTask(
          task,
          start = CoroutineStart.LAZY,
          beforeResultDispatch = { latestJobs.remove(task.concurrencyKey, job) },
        )
        latestJobs[task.concurrencyKey] = job
        job.invokeOnCompletion { latestJobs.remove(task.concurrencyKey, job) }
        job.start()
      }
      ConcurrencyPolicy.Drop -> {
        if (!dropKeys.add(task.concurrencyKey)) {
          publishTask(task, TaskLifecycleOutcome.DROPPED)
        } else {
          launchTask(
            task,
            beforeResultDispatch = { dropKeys.remove(task.concurrencyKey) },
            after = { dropKeys.remove(task.concurrencyKey) },
          )
        }
      }
      ConcurrencyPolicy.Sequential -> enqueueSequential(task)
    }
  }

  private fun enqueueSequential(task: TaskDescriptor<I>) {
    val key = task.concurrencyKey
    val lane = sequentialQueues.computeIfAbsent(key) { Channel(config.taskBufferCapacity) }
    if (sequentialWorkers[key] == null) {
      val worker = scope.launch(runtime.dispatchers.default) {
        for (queued in lane) {
          try {
            executeTask(queued)
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            // A task must never terminate its shared sequential lane. This is a final
            // isolation boundary for failures outside the normal executeTask handling.
            notifyObservers { it.onTaskFailure(name, queued.id, queued.typeName, failure) }
            publishTask(queued, TaskLifecycleOutcome.FAILED)
          }
        }
      }
      sequentialWorkers[key] = worker
      worker.invokeOnCompletion {
        sequentialWorkers.remove(key, worker)
        sequentialQueues.remove(key, lane)
      }
    }
    if (lane.trySend(task).isFailure) publishTask(task, TaskLifecycleOutcome.DROPPED)
  }

  private fun launchTask(
    task: TaskDescriptor<I>,
    start: CoroutineStart = CoroutineStart.DEFAULT,
    beforeResultDispatch: () -> Unit = {},
    after: () -> Unit = {},
  ): Job = scope.launch(runtime.dispatchers.default, start = start) {
    try {
      executeTask(task, beforeResultDispatch)
    } finally {
      after()
    }
  }

  private suspend fun executeTask(
    task: TaskDescriptor<I>,
    beforeResultDispatch: () -> Unit = {},
  ) {
    var attempt = 1
    var baseDelay = task.retryPolicy?.initialDelayMs ?: 0L
    while (true) {
      publishTask(task, TaskLifecycleOutcome.STARTED, attempt)
      try {
        task.execute { result ->
          // The work has produced a result. Release keyed admission before waiting for the
          // actor to acknowledge that result: its handler may schedule another task with this
          // same key. Completion cleanup remains idempotent for tasks with no result.
          beforeResultDispatch()
          try {
            send(result)
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (failure: Exception) {
            // The I/O already completed. A reducer/result-routing failure must never replay it.
            throw ResultIntentDispatchException(failure)
          }
        }
        publishTask(task, TaskLifecycleOutcome.COMPLETED, attempt)
        break
      } catch (cancelled: CancellationException) {
        publishTask(task, TaskLifecycleOutcome.CANCELLED, attempt)
        throw cancelled
      } catch (failure: ResultIntentDispatchException) {
        notifyObservers { it.onTaskFailure(name, task.id, task.typeName, failure.cause ?: failure) }
        publishTask(task, TaskLifecycleOutcome.FAILED, attempt)
        break
      } catch (failure: Exception) {
        val retry = task.retryPolicy
        val shouldRetry = if (retry == null || attempt >= retry.maxAttempts) {
          false
        } else {
          try {
            retry.shouldRetry(failure)
          } catch (cancelled: CancellationException) {
            publishTask(task, TaskLifecycleOutcome.CANCELLED, attempt)
            throw cancelled
          } catch (policyFailure: Exception) {
            if (policyFailure !== failure) failure.addSuppressed(policyFailure)
            false
          }
        }
        if (!shouldRetry) {
          val recoveryIntent = try {
            task.failureIntent(failure)
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (mappingFailure: Exception) {
            if (mappingFailure !== failure) failure.addSuppressed(mappingFailure)
            null
          }
          if (recoveryIntent != null) {
            try {
              send(recoveryIntent)
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (dispatchFailure: Exception) {
              if (dispatchFailure !== failure) failure.addSuppressed(dispatchFailure)
            }
          }
          notifyObservers { it.onTaskFailure(name, task.id, task.typeName, failure) }
          publishTask(task, TaskLifecycleOutcome.FAILED, attempt)
          break
        }
        publishTask(task, TaskLifecycleOutcome.RETRIED, attempt)
        try {
          delay(requireNotNull(retry).computeDelayMs(baseDelay))
        } catch (cancelled: CancellationException) {
          publishTask(task, TaskLifecycleOutcome.CANCELLED, attempt)
          throw cancelled
        }
        currentCoroutineContext().ensureActive()
        baseDelay = (baseDelay.toDouble() * retry.backoffMultiplier)
          .coerceAtMost(retry.maxDelayMs.toDouble()).toLong()
        attempt++
      }
    }
  }

  private class ResultIntentDispatchException(cause: Exception) :
    Exception("Async work completed but its result intent could not be processed.", cause)

  private fun publishTask(
    task: TaskDescriptor<I>,
    outcome: TaskLifecycleOutcome,
    attempt: Int? = null,
  ) {
    val timestamp = runtime.clock.nowEpochMillis()
    val policyOutcome = when (outcome) {
      TaskLifecycleOutcome.SCHEDULED -> CommandOutcome.Scheduled
      TaskLifecycleOutcome.STARTED -> CommandOutcome.Started
      TaskLifecycleOutcome.RETRIED -> CommandOutcome.Retried
      TaskLifecycleOutcome.COMPLETED -> CommandOutcome.Executed
      TaskLifecycleOutcome.CANCELLED -> CommandOutcome.Cancelled
      TaskLifecycleOutcome.FAILED -> CommandOutcome.Failed
      TaskLifecycleOutcome.DROPPED -> CommandOutcome.DroppedWhileBusy
    }
    notifyObservers { observer ->
      observer.onCommandEvent(
        CommandTraceEvent(
          storeName = name,
          timestampMs = timestamp,
          commandName = task.typeName,
          policy = task.concurrencyPolicy,
          key = task.concurrencyKey,
          outcome = policyOutcome,
          commandId = task.id,
          attempt = attempt,
          storeId = storeId,
        ),
      )
    }
    publishEvent(
      TaskLifecycleEvent(
        storeName = name,
        occurredAtEpochMs = timestamp,
        taskId = task.id,
        taskType = task.typeName,
        outcome = outcome,
        attempt = attempt,
      ),
    )
  }

  private fun publishEvent(event: StoreEvent) {
    if (eventQueue.trySend(event).isFailure) mutableDroppedEventCount.update { it + 1L }
  }

  private fun reportPersistenceFailure(failure: Throwable) {
    publishEvent(
      StatePersistenceFailedEvent(
        storeName = name,
        occurredAtEpochMs = runtime.clock.nowEpochMillis(),
        message = failure.message ?: failure::class.java.simpleName,
      ),
    )
    notifyObservers { it.onStatePersistenceError(name, failure) }
  }

  /** Queues diagnostics without running user callbacks on the serialized actor. */
  private fun notifyObservers(callback: (StoreObserver) -> Unit) {
    if (observers.isEmpty()) return
    if (observerQueue.trySend(callback).isFailure) {
      mutableDroppedObserverNotificationCount.update { it + 1L }
      val dropped = mutableDroppedObserverNotificationCount.value
      publishEvent(
        ObserverNotificationDroppedEvent(
          storeName = name,
          occurredAtEpochMs = runtime.clock.nowEpochMillis(),
          droppedCount = dropped,
        ),
      )
    }
  }

  /** Store lifecycle callbacks run outside the actor and must complete before registry teardown. */
  private fun notifyLifecycleObservers(callback: (StoreObserver) -> Unit) {
    observers.forEach { observer ->
      try {
        callback(observer)
      } catch (_: Exception) {
        // A tooling observer must never prevent store construction or shutdown.
      }
    }
  }

  private fun finalizeClose() {
    if (!onCloseInvoked.compareAndSet(false, true)) return
    notifyLifecycleObservers { it.onStoreClosed(name, storeId) }
    try {
      onClose?.invoke()
    } catch (_: Exception) {
      // Resource cleanup must not prevent the store from completing shutdown.
    }
  }

  private fun closeChannels() {
    if (!channelsClosed.compareAndSet(false, true)) return
    queue.close()
    effectQueue.close()
    persistenceQueue.close()
    sequentialQueues.values.forEach { it.close() }
    sequentialQueues.clear()
    sequentialWorkers.clear()

    val closeDiagnostics = {
      observerQueue.close()
      eventQueue.close()
      if (observerWorkerJob == null) {
        finalizeClose()
      } else {
        observerWorkerJob.invokeOnCompletion { finalizeClose() }
      }
    }
    if (persistenceWorkerJob == null) {
      persistenceJob.cancel()
      closeDiagnostics()
    } else {
      persistenceWorkerJob.invokeOnCompletion { closeDiagnostics() }
    }
    if (observerWorkerJob == null) observerJob.cancel()
  }

  /**
   * Attaches a child store using explicit state projection, effect mapping, and ownership.
   * Forwarding failures are isolated and reported to [onFailure].
   */
  fun <CS : EkamState, CI : EkamIntent, CE : EkamEffect> connectChildStore(
    child: EkamStore<CS, CI, CE>,
    ownership: ChildStoreOwnership,
    mapStateToParentIntent: (CS) -> I?,
    mapEffectToParentIntent: (CE) -> I?,
    onFailure: (Throwable) -> Unit = {},
  ): EkamChildConnection {
    var childCompletionHandle: DisposableHandle? = null
    val attachment = synchronized(childConnectionsLock) {
      check(!closed.get()) { "Parent store '" + name + "' is closed." }
      check(child.lifecycleJob.isActive) { "Child store '" + child.name + "' is closed." }
      check(child.childConnectionAttached.compareAndSet(false, true)) {
        "Child store '" + child.name + "' already has an active parent connection."
      }
      lateinit var connection: EkamChildConnection
      fun report(failure: Throwable) {
        try {
          onFailure(failure)
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (_: Exception) {
          // Diagnostic callbacks are isolated from parent/child execution.
        }
      }
      fun forward(block: suspend () -> Unit): Job = scope.launch(start = CoroutineStart.LAZY) {
        try {
          block()
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          report(failure)
        }
      }
      try {
        val stateJob = forward {
          child.state.collect { childState -> mapStateToParentIntent(childState)?.let { send(it) } }
        }
        val effectJob = forward {
          child.effects.collect { childEffect -> mapEffectToParentIntent(childEffect)?.let { send(it) } }
        }
        connection = EkamChildConnection(
          stateJob = stateJob,
          effectJob = effectJob,
          childJob = child.lifecycleJob,
          awaitChildShutdown = ownership == ChildStoreOwnership.OWNED,
          closeOwnedChild = { if (ownership == ChildStoreOwnership.OWNED) child.close() },
          onClosed = {
            // Do not let a borrowed child's completion callback retain this parent after detach.
            childCompletionHandle?.dispose()
            synchronized(childConnectionsLock) {
              childConnections.remove(connection)
              closingChildConnections.add(connection)
            }
          },
          onForwardingComplete = {
            child.childConnectionAttached.set(false)
            if (ownership == ChildStoreOwnership.BORROWED || child.lifecycleJob.isCompleted) {
              synchronized(childConnectionsLock) { closingChildConnections.remove(connection) }
            }
          },
        )
        childConnections.add(connection)
        Triple(connection, stateJob, effectJob)
      } catch (failure: Throwable) {
        // A failed attach never transfers ownership of the child to this parent.
        child.childConnectionAttached.set(false)
        throw failure
      }
    }
    val connection = attachment.first
    val stateJob = attachment.second
    val effectJob = attachment.third
    childCompletionHandle = child.lifecycleJob.invokeOnCompletion {
      connection.close()
      synchronized(childConnectionsLock) { closingChildConnections.remove(connection) }
    }
    if (connection.isClosed) childCompletionHandle?.dispose()
    stateJob.start()
    effectJob.start()
    return connection
  }

  /** Cancels the actor and scheduled tasks. Resource cleanup runs after child tasks terminate. Safe to call repeatedly. */
  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    val children = synchronized(childConnectionsLock) {
      childConnections.toList().also {
        childConnections.clear()
        closingChildConnections.addAll(it)
      }
    }
    children.forEach(EkamChildConnection::close)
    // Close admission before cancelling the actor. This prevents a sender from enqueueing
    // after the actor's finally-drain has completed and waiting forever for an acknowledgement.
    queue.close()
    storeJob.cancel()
  }

  /** Cancels this store and suspends until its actor, tasks, owned child stores, and onClose cleanup terminate. */
  suspend fun closeAndJoin() {
    // Snapshot and close under the same lock used by connectChildStore. Otherwise a connection
    // can attach after the snapshot but before close() flips the closed flag; the parent would
    // close that child but fail to join its forwarding collectors and owned child lifecycle.
    val connections = synchronized(childConnectionsLock) {
      (childConnections + closingChildConnections).toList().also { close() }
    }
    storeJob.cancelAndJoin()
    connections.forEach { it.closeAndJoin() }
    persistenceWorkerJob?.join()
    observerWorkerJob?.join()
    // closeChannels() schedules lifecycle teardown from the worker completion callback.
    // Complete it explicitly here as well so closeAndJoin() guarantees that inspector
    // registries and other lifecycle observers have been notified before it returns.
    finalizeClose()
    synchronized(childConnectionsLock) {
      closingChildConnections.removeAll(connections.toSet())
    }
  }
}

/** Scope available to a matched intent handler. */
class TransitionScope<S : EkamState, I : EkamIntent, E : EkamEffect> internal constructor(
  initialState: S,
  private val taskIdFactory: () -> String,
) {
  internal var currentState: S = initialState
    private set
  internal val effects = mutableListOf<E>()
  internal val tasks = mutableListOf<TaskDescriptor<I>>()
  private var hasReduced = false

  /** Current state after [reduce] in this transition. */
  val state: S
    get() = currentState

  /** Composes a pure synchronous state update into this single logical transition. */
  fun reduce(transform: S.() -> S) {
    check(!hasReduced) { "An Ekam 1.0 intent handler may call reduce only once; compose state changes into one transform." }
    hasReduced = true
    currentState = currentState.transform()
  }

  /** Emits a one-shot UI effect after the state transition commits. */
  fun effect(value: E) {
    effects += value
  }

  /** Registers asynchronous work to run after the transition commits. */
  fun runAsync(
    key: String,
    policy: ConcurrencyPolicy = ConcurrencyPolicy.Concurrent,
    retryPolicy: RetryPolicy? = null,
    onFailure: ((Throwable) -> I?)? = null,
    block: suspend TaskScope<I>.() -> Unit,
  ) {
    val descriptor = TaskDescriptor(
      id = taskIdFactory(),
      typeName = key,
      concurrencyKey = key,
      concurrencyPolicy = policy,
      retryPolicy = retryPolicy,
      onFailure = onFailure,
    ) { emit ->
      TaskScope(emit).block()
    }
    tasks += descriptor
  }
}

/** Restricted task scope exposing only typed result dispatch. */
class TaskScope<I : EkamIntent> internal constructor(
  private val emit: suspend (I) -> Unit,
) {
  /** Sends a result intent back through the store's serialized transition queue. */
  suspend fun send(intent: I) = emit(intent)
}

@PublishedApi
internal fun interface TransitionHandler<S : EkamState, I : EkamIntent, E : EkamEffect> {
  fun handle(scope: TransitionScope<S, I, E>, intent: I)
}

/** Builder for the complete Ekam 1.0 store contract. */
class EkamStoreBuilder<S : EkamState, I : EkamIntent, E : EkamEffect> {
  @PublishedApi
  internal val handlers = linkedMapOf<Class<out I>, TransitionHandler<S, I, E>>()
  internal val eventSources = mutableListOf<EventSource<I>>()
  internal var persistence: StatePersistence<S>? = null
    private set
  internal var onStatePersisted: ((S) -> Unit)? = null
    private set
  internal val childBindings = mutableListOf<(EkamStore<S, I, E>) -> EkamChildConnection>()
  internal val startCallbacks = mutableListOf<EkamStore<S, I, E>.() -> Unit>()

  /** Registers one synchronous handler for the specified intent subtype. */
  @Suppress("UNCHECKED_CAST")
  inline fun <reified SubIntent : I> on(
    noinline block: TransitionScope<S, I, E>.(SubIntent) -> Unit,
  ) {
    val type = SubIntent::class.java
    require(!handlers.containsKey(type)) { "A handler for " + type.name + " is already registered." }
    handlers[type] = TransitionHandler { scope, intent -> block(scope, intent as SubIntent) }
  }

  /** Adds an external intent stream to this store's lifecycle. */
  fun source(source: EventSource<I>) {
    require(source.name.isNotBlank()) { "Event source name must not be blank." }
    require(eventSources.none { it.name == source.name }) {
      "An event source named '" + source.name + "' is already registered."
    }
    eventSources += source
  }

  /**
   * Configures the platform-neutral persistence port. Restore runs before the store is exposed;
   * committed snapshots are persisted asynchronously. At most one persistence port is allowed.
   */
  fun persist(
    persistence: StatePersistence<S>,
    onPersisted: ((S) -> Unit)? = null,
  ) {
    check(this.persistence == null) { "A persistence port is already configured for this store." }
    this.persistence = persistence
    this.onStatePersisted = onPersisted
  }

  /** Registers an ordered synchronous startup hook, invoked after child connections are attached. */
  fun onStart(block: EkamStore<S, I, E>.() -> Unit) {
    startCallbacks += block
  }

  /**
   * Declares a child-store relationship as part of this store's composition.
   * Child forwarding starts with the parent and follows the selected ownership policy on close.
   */
  fun <CS : EkamState, CI : EkamIntent, CE : EkamEffect> child(
    child: EkamStore<CS, CI, CE>,
    ownership: ChildStoreOwnership,
    mapStateToParentIntent: (CS) -> I?,
    mapEffectToParentIntent: (CE) -> I?,
    onFailure: (Throwable) -> Unit = {},
  ) {
    childBindings += { parent ->
      parent.connectChildStore(
        child = child,
        ownership = ownership,
        mapStateToParentIntent = mapStateToParentIntent,
        mapEffectToParentIntent = mapEffectToParentIntent,
        onFailure = onFailure,
      )
    }
  }
}

/**
 * Creates an effect-free store without requiring a public no-effect marker type.
 *
 * [persistence] restores the initial state synchronously before the store is exposed. Committed
 * snapshots are persisted asynchronously on the runtime IO dispatcher through a conflated queue;
 * slow persistence never blocks the transition actor and intermediate snapshots may be coalesced.
 * [onStatePersisted], when supplied, runs on that same worker after the persistence port.
 * [onClose] runs after the actor, persistence worker, and observer worker have drained.
 */
@kotlin.jvm.JvmName("ekamStoreWithoutEffects")
fun <S : EkamState, I : EkamIntent> ekamStore(
  name: String,
  initialState: S,
  scope: CoroutineScope,
  runtime: EkamRuntime = EkamRuntime(),
  config: EkamStoreConfig = runtime.defaultStoreConfig,
  eventSources: List<EventSource<I>> = emptyList(),
  persistence: StatePersistence<S>? = null,
  onStatePersisted: ((S) -> Unit)? = null,
  onClose: (() -> Unit)? = null,
  block: EkamStoreBuilder<S, I, Nothing>.() -> Unit,
): EkamStore<S, I, Nothing> = ekamStore<S, I, Nothing>(
  name = name,
  initialState = initialState,
  scope = scope,
  runtime = runtime,
  config = config,
  eventSources = eventSources,
  persistence = persistence,
  onStatePersisted = onStatePersisted,
  onClose = onClose,
  block = block,
)

/**
 * Creates a production Ekam 1.0 store from the progressive DSL.
 *
 * [persistence] restores the initial state synchronously before the store is exposed. Committed
 * snapshots are persisted asynchronously on the runtime IO dispatcher through a conflated queue;
 * slow persistence never blocks the transition actor and intermediate snapshots may be coalesced.
 * [onStatePersisted], when supplied, runs on that same worker after the persistence port.
 * [onClose] runs after the actor, persistence worker, and observer worker have drained.
 */
fun <S : EkamState, I : EkamIntent, E : EkamEffect> ekamStore(
  name: String,
  initialState: S,
  scope: CoroutineScope,
  runtime: EkamRuntime = EkamRuntime(),
  config: EkamStoreConfig = runtime.defaultStoreConfig,
  eventSources: List<EventSource<I>> = emptyList(),
  persistence: StatePersistence<S>? = null,
  onStatePersisted: ((S) -> Unit)? = null,
  onClose: (() -> Unit)? = null,
  block: EkamStoreBuilder<S, I, E>.() -> Unit,
): EkamStore<S, I, E> {
  require(name.isNotBlank()) { "Store name must not be blank." }
  val builder = EkamStoreBuilder<S, I, E>().apply(block)
  require(persistence == null || builder.persistence == null) {
    "Configure persistence either with the factory argument or persist { ... }, not both."
  }
  val configuredPersistence = builder.persistence ?: persistence
  val configuredSources = eventSources + builder.eventSources
  require(configuredSources.map { it.name }.distinct().size == configuredSources.size) {
    "Event source names must be unique within a store."
  }
  val configuredCallbacks = listOfNotNull(onStatePersisted, builder.onStatePersisted)
  val persistedCallback: ((S) -> Unit)? = configuredCallbacks.takeIf { it.isNotEmpty() }?.let { callbacks ->
    { state -> callbacks.forEach { callback -> callback(state) } }
  }
  val restoredState = configuredPersistence?.restore(initialState) ?: initialState
  val store = EkamStore(
    name = name,
    initialState = restoredState,
    parentScope = scope,
    runtime = runtime,
    config = config,
    handlers = builder.handlers.toMap(),
    eventSources = configuredSources,
    persistence = configuredPersistence,
    onStatePersisted = persistedCallback,
    onClose = onClose,
  )
  try {
    builder.childBindings.forEach { attach -> attach(store) }
    builder.startCallbacks.forEach { callback -> store.callback() }
    store.start()
  } catch (failure: Throwable) {
    store.close()
    throw failure
  }
  return store
}
