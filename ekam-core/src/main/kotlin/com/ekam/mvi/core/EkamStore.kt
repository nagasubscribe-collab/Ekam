package com.ekam.mvi.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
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
  private val onStatePersisted: ((S) -> Unit)?,
  private val onClose: (() -> Unit)?,
) : AutoCloseable {
  private data class QueuedIntent<I : EkamIntent>(
    val intent: I,
    val acknowledgement: kotlinx.coroutines.CompletableDeferred<Unit>? = null,
  )

  private val storeJob = SupervisorJob(parentScope.coroutineContext[Job])
  private val scope = CoroutineScope(parentScope.coroutineContext + storeJob)
  private val queue = Channel<QueuedIntent<I>>(config.intentBufferCapacity)
  private val effectQueue = Channel<E>(config.effectBufferCapacity)
  private val eventQueue = Channel<StoreEvent>(config.eventBufferCapacity)
  private val closed = AtomicBoolean(false)
  private val onCloseInvoked = AtomicBoolean(false)
  private val mutableDroppedEventCount = MutableStateFlow(0L)
  private val mutableDroppedEffectCount = MutableStateFlow(0L)
  private val transitionSequence = AtomicLong(0L)
  private val latestJobs = ConcurrentHashMap<String, Job>()
  private val dropKeys = ConcurrentHashMap.newKeySet<String>()
  // Keep lane mutexes for the store lifetime: removing a mutex while waiters exist can split a lane.
  private val sequentialQueues = ConcurrentHashMap<String, Channel<TaskDescriptor<I>>>()
  private val sequentialWorkers = ConcurrentHashMap<String, Job>()
  private val taskIdSequence = AtomicLong(0L)
  private val mutableState = MutableStateFlow(initialState)
  // Synchronous handlers always operate on the live head; time travel only changes the UI-facing projection.
  private var liveHeadState: S = initialState
  private val mutableIsTimeTraveling = MutableStateFlow(false)
  private val mutableTimeTravelCursor = MutableStateFlow<Int?>(null)
  private val stateLock = Any()
  private val childConnectionsLock = Any()
  private val childConnectionAttached = AtomicBoolean(false)
  private val childConnections = ConcurrentHashMap.newKeySet<EkamChildConnection>()
  // Retain detached/closing connections until closeAndJoin has awaited their collectors and child jobs.
  private val closingChildConnections = ConcurrentHashMap.newKeySet<EkamChildConnection>()

  internal val lifecycleJob: Job
    get() = storeJob

  /** Current immutable state snapshot. */
  val state: StateFlow<S> = mutableState.asStateFlow()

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

  /** Whether the UI-facing state currently displays a historical snapshot. */
  val isTimeTraveling: StateFlow<Boolean> = mutableIsTimeTraveling.asStateFlow()

  /** Selected historical trace index, or null while displaying live state. */
  val activeCursorIndex: StateFlow<Int?> = mutableTimeTravelCursor.asStateFlow()

  /** Inspector timeline, available only when [EkamStoreConfig.enableInspector] is enabled. */
  val timeTravelObserver: TimeTravelObserver? =
    if (config.enableInspector) TimeTravelObserver(name).also {
      it.recordInitial(initialState, runtime.clock.nowEpochMillis())
    } else null

  private val strictModeValidator: StrictModeValidator? =
    if (config.enableStrictMode) StrictModeValidator(
      enabled = true,
      clock = runtime.clock,
      onWarning = { warning -> notifyObservers { it.onStrictModeWarning(warning) } },
    ) else null

  private val observers: List<StoreObserver> = buildList {
    addAll(runtime.observers)
    timeTravelObserver?.let(::add)
    strictModeValidator?.let(::add)
  }.distinct()

  private val inspectorHandle: InspectableStoreHandle? = timeTravelObserver?.let { observer ->
    InspectableStoreHandle(
      storeName = name,
      observer = observer,
      isTimeTraveling = isTimeTraveling,
      activeCursorIndex = activeCursorIndex,
      timeTravelTo = ::timeTravelTo,
      resumeLive = ::resumeLive,
    )
  }

  init {
    inspectorHandle?.let(EkamInspectorRegistry::register)
    scope.launch {
      try {
        for (queued in queue) {
          try {
            process(queued.intent)
            queued.acknowledgement?.complete(Unit)
          } catch (cancelled: CancellationException) {
            queued.acknowledgement?.completeExceptionally(cancelled)
            throw cancelled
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
        inspectorHandle?.let(EkamInspectorRegistry::unregister)
      }
      closeChannels()
      if (onCloseInvoked.compareAndSet(false, true)) {
        try {
          onClose?.invoke()
        } catch (_: Exception) {
          // Resource cleanup must not prevent the store from completing shutdown.
        }
      }
    }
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
        if (config.enableStrictMode) {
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
    notifyObservers { it.onIntentReceived(name, intent) }
    val previousState = liveHeadState
    val reducerStartedAtNanos = System.nanoTime()
    val transition = TransitionScope<S, I, E>(previousState) {
      name + "-task-" + taskIdSequence.incrementAndGet()
    }.apply {
      handler.handle(this, intent)
    }
    val reducerDurationMicros = (System.nanoTime() - reducerStartedAtNanos) / 1_000L
    val nextSequence = transitionSequence.incrementAndGet()
    liveHeadState = transition.currentState
    if (!mutableIsTimeTraveling.value) mutableState.value = transition.currentState
    val trace = TraceEntry(
      index = nextSequence.toInt(),
      storeName = name,
      timestampMs = runtime.clock.nowEpochMillis(),
      intentSummary = intent.toString(),
      stateSnapshot = transition.currentState,
      stateSummary = transition.currentState.toString(),
      diffs = StateDiffCalculator.diff(previousState, transition.currentState),
      commands = transition.tasks.map { "${it.typeName}[${it.concurrencyPolicy.name}]" },
      effects = transition.effects.map { it.toString() },
      reducerDurationMicros = reducerDurationMicros,
    )
    notifyObservers { it.onTransition(trace) }
    if (transition.currentState != previousState) {
      try {
        onStatePersisted?.invoke(transition.currentState)
      } catch (failure: Exception) {
        // Persistence callbacks are synchronous user callbacks, not coroutine work. A thrown
        // CancellationException must be isolated just like any other callback exception.
        notifyObservers { it.onStatePersistenceError(name, failure) }
        publishEvent(
          StatePersistenceFailedEvent(
            storeName = name,
            occurredAtEpochMs = runtime.clock.nowEpochMillis(),
            message = failure.message ?: failure::class.java.simpleName,
          ),
        )
      }
    }
    publishEvent(
      TransitionCommittedEvent(
        storeName = name,
        occurredAtEpochMs = runtime.clock.nowEpochMillis(),
        transitionSequence = nextSequence,
        intentType = intent.javaClass.simpleName,
      ),
    )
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
          mutableState.subscriptionCount
            .map { it > 0 }
            .distinctUntilChanged()
            .collectLatest { hasSubscribers ->
              if (hasSubscribers) collectEventSourceSafely(source)
            }
        }
      }
    }
  }

  private suspend fun collectEventSourceSafely(source: EventSource<I>) {
    val retry = source.retryPolicy
    flow { emitAll(source.observe()) }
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
      .collect { send(it) }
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
        val job = launchTask(task, start = CoroutineStart.LAZY)
        latestJobs[task.concurrencyKey] = job
        job.invokeOnCompletion { latestJobs.remove(task.concurrencyKey, job) }
        job.start()
      }
      ConcurrencyPolicy.Drop -> {
        if (!dropKeys.add(task.concurrencyKey)) {
          publishTask(task, TaskLifecycleOutcome.DROPPED)
        } else {
          launchTask(task) { dropKeys.remove(task.concurrencyKey) }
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
        for (queued in lane) executeTask(queued)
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
    after: () -> Unit = {},
  ): Job = scope.launch(runtime.dispatchers.default, start = start) {
    try {
      executeTask(task)
    } finally {
      after()
    }
  }

  private suspend fun executeTask(task: TaskDescriptor<I>) {
    var attempt = 1
    var baseDelay = task.retryPolicy?.initialDelayMs ?: 0L
    while (true) {
      publishTask(task, TaskLifecycleOutcome.STARTED, attempt)
      try {
        task.execute { result ->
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

  /** Observer failures are diagnostic-only and must never change store execution. */
  private inline fun notifyObservers(callback: (StoreObserver) -> Unit) {
    observers.forEach { observer ->
      try {
        callback(observer)
      } catch (_: Exception) {
        // Observer callbacks are synchronous diagnostics, not coroutine work. Even a
        // CancellationException thrown by an observer must not cancel the store actor.
      }
    }
  }

  /**
   * Displays a recorded immutable state snapshot without replaying reducers or side effects.
   * New live intents continue to update the hidden live head until [resumeLive] is called.
   */
  fun timeTravelTo(traceIndex: Int): Boolean {
    synchronized(stateLock) {
      val entry = timeTravelObserver?.entries?.value?.firstOrNull { it.index == traceIndex } ?: return false
      @Suppress("UNCHECKED_CAST")
      val snapshot = entry.stateSnapshot as S
      mutableIsTimeTraveling.value = true
      mutableTimeTravelCursor.value = traceIndex
      mutableState.value = snapshot
      return true
    }
  }

  /** Restores the latest live state after historical inspection. */
  fun resumeLive() {
    synchronized(stateLock) {
      if (!mutableIsTimeTraveling.value) return
      mutableIsTimeTraveling.value = false
      mutableTimeTravelCursor.value = null
      mutableState.value = liveHeadState
    }
  }

  private fun closeChannels() {
    queue.close()
    effectQueue.close()
    eventQueue.close()
    sequentialQueues.values.forEach { it.close() }
    sequentialQueues.clear()
    sequentialWorkers.clear()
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
            synchronized(childConnectionsLock) {
              childConnections.remove(connection)
              closingChildConnections.add(connection)
            }
          },
          onForwardingComplete = { child.childConnectionAttached.set(false) },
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
    child.lifecycleJob.invokeOnCompletion { connection.close() }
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
    inspectorHandle?.let(EkamInspectorRegistry::unregister)
    storeJob.cancel()
    closeChannels()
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

/** Builder shared by simple and advanced Ekam 1.0 stores. */
class EkamStoreBuilder<S : EkamState, I : EkamIntent, E : EkamEffect> {
  @PublishedApi
  internal val handlers = linkedMapOf<Class<out I>, TransitionHandler<S, I, E>>()

  /** Registers one synchronous handler for the specified intent subtype. */
  @Suppress("UNCHECKED_CAST")
  inline fun <reified SubIntent : I> on(
    noinline block: TransitionScope<S, I, E>.(SubIntent) -> Unit,
  ) {
    val type = SubIntent::class.java
    require(!handlers.containsKey(type)) { "A handler for " + type.name + " is already registered." }
    handlers[type] = TransitionHandler { scope, intent -> block(scope, intent as SubIntent) }
  }
}

/** Creates an effect-free store without requiring a public NoEffect marker type. */
@kotlin.jvm.JvmName("ekamStoreWithoutEffects")
fun <S : EkamState, I : EkamIntent> ekamStore(
  name: String,
  initialState: S,
  scope: CoroutineScope,
  runtime: EkamRuntime = EkamRuntime(),
  config: EkamStoreConfig = runtime.defaultStoreConfig,
  eventSources: List<EventSource<I>> = emptyList(),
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
  onStatePersisted = onStatePersisted,
  onClose = onClose,
  block = block,
)

/** Creates a production Ekam 1.0 store from the progressive DSL. */
fun <S : EkamState, I : EkamIntent, E : EkamEffect> ekamStore(
  name: String,
  initialState: S,
  scope: CoroutineScope,
  runtime: EkamRuntime = EkamRuntime(),
  config: EkamStoreConfig = runtime.defaultStoreConfig,
  eventSources: List<EventSource<I>> = emptyList(),
  onStatePersisted: ((S) -> Unit)? = null,
  onClose: (() -> Unit)? = null,
  block: EkamStoreBuilder<S, I, E>.() -> Unit,
): EkamStore<S, I, E> {
  require(name.isNotBlank()) { "Store name must not be blank." }
  val builder = EkamStoreBuilder<S, I, E>().apply(block)
  return EkamStore(
    name = name,
    initialState = initialState,
    parentScope = scope,
    runtime = runtime,
    config = config,
    handlers = builder.handlers.toMap(),
    eventSources = eventSources,
    onStatePersisted = onStatePersisted,
    onClose = onClose,
  )
}
