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
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.lang.reflect.Modifier
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Unified Ekam MVI store contract.
 *
 * Exposes immutable [state], a bounded single-consumer [events] stream for ephemeral UI cues,
 * a bounded [diagnostics] stream for runtime telemetry, non-blocking [dispatch], commit-awaiting
 * [send], and idempotent [close] / [closeAndJoin] lifecycle shutdown.
 *
 * @param S Immutable state type.
 * @param A Action type dispatched into `on<Action>` handlers.
 * @param E Ephemeral one-shot UI event type (or [Nothing] for event-free stores).
 */
interface EkamStore<S : Any, A : Any, E : Any> : AutoCloseable {
  /** Human-readable store identifier used in diagnostics and observers. */
  val name: String

  /** Current immutable state snapshot stream. */
  val state: StateFlow<S>

  /** Bounded, single-consumer stream of one-shot UI events (at-most-once delivery). */
  val events: Flow<E>

  /** Bounded, single-consumer stream of in-process runtime diagnostics. */
  val diagnostics: Flow<StoreEvent>

  /** Number of diagnostic [StoreEvent]s dropped because the diagnostic queue was full or closed. */
  val droppedDiagnosticCount: StateFlow<Long>

  /** Number of one-shot UI [events] dropped because the bounded event queue was full or closed. */
  val droppedEventCount: StateFlow<Long>

  /** Number of observer callbacks dropped because the bounded observer queue was full. */
  val droppedObserverNotificationCount: StateFlow<Long>

  /**
   * Non-blocking sink enqueueing [action] into the bounded actor queue.
   * Returns `true` if accepted, or `false` if the store is closed or the queue is full.
   */
  fun dispatch(action: A): Boolean

  /**
   * Enqueues [action] onto the single-writer actor and suspends until its synchronous handler
   * transition has committed (or failed). Throws [IllegalStateException] if the store is closed.
   */
  suspend fun send(action: A)

  /** Initiates idempotent shutdown, cancelling the actor, observed streams, and active tasks. */
  override fun close()

  /** Initiates shutdown and suspends until the actor, tasks, persistence, observers, and `onClose` finish. */
  suspend fun closeAndJoin()
}

internal class DefaultEkamStore<S : Any, A : Any, E : Any>(
  override val name: String,
  initialState: S,
  parentScope: CoroutineScope,
  private val runtime: EkamRuntime,
  private val config: EkamStoreConfig,
  private val handlers: Map<Class<out A>, ActionHandler<S, A, E>>,
  private val observedStreams: List<ObservedStream<S, A, E, *>>,
  private val persistence: StatePersistence<S>?,
  private val onStatePersisted: ((S) -> Unit)?,
  private val onClose: (() -> Unit)?,
) : EkamStore<S, A, E> {

  private sealed interface ActorMessage<S : Any, A : Any, E : Any> {
    val acknowledgement: CompletableDeferred<Unit>?

    class Start<S : Any, A : Any, E : Any>(
      val callbacks: List<HandlerScope<S, A, E>.() -> Unit>,
      override val acknowledgement: CompletableDeferred<Unit>? = null,
    ) : ActorMessage<S, A, E>

    class Action<S : Any, A : Any, E : Any>(
      val action: A,
      override val acknowledgement: CompletableDeferred<Unit>? = null,
    ) : ActorMessage<S, A, E>

    class Observed<S : Any, A : Any, E : Any>(
      val sourceName: String,
      val summary: String,
      val block: HandlerScope<S, A, E>.() -> Unit,
      override val acknowledgement: CompletableDeferred<Unit>? = null,
    ) : ActorMessage<S, A, E>

    class TaskUpdate<S : Any, A : Any, E : Any>(
      val taskId: String,
      val taskKey: String,
      val taskJob: Job,
      val transform: (@EkamDsl S).() -> S,
      override val acknowledgement: CompletableDeferred<Unit>,
    ) : ActorMessage<S, A, E>

    class TaskEmitEvent<S : Any, A : Any, E : Any>(
      val taskId: String,
      val taskKey: String,
      val taskJob: Job,
      val event: E,
      override val acknowledgement: CompletableDeferred<Unit>,
    ) : ActorMessage<S, A, E>

    class TaskError<S : Any, A : Any, E : Any>(
      val taskId: String,
      val taskKey: String,
      val taskJob: Job,
      val failure: Throwable,
      val onError: HandlerScope<S, A, E>.(Throwable) -> Unit,
      val releaseAdmission: () -> Unit,
      override val acknowledgement: CompletableDeferred<Unit>,
    ) : ActorMessage<S, A, E>
  }

  private class SequentialLane<S : Any, A : Any, E : Any>(
    val channel: Channel<TaskDescriptor<S, A, E>>,
    val worker: Job,
    var closed: Boolean = false,
  )

  private class LatestSupersededException(key: String) :
    CancellationException("Superseded by a newer task for '$key'.")

  private class TaskActorCommitException(cause: Throwable) :
    Exception("Async task commit failed on the store actor.", cause)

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

  private val queue = Channel<ActorMessage<S, A, E>>(
    capacity = config.actionBufferCapacity,
    onUndeliveredElement = { message ->
      message.acknowledgement?.completeExceptionally(
        IllegalStateException("Ekam store '$name' closed before processing the message."),
      )
    },
  )
  private val eventQueue = Channel<E>(config.eventBufferCapacity)
  private val diagnosticQueue = Channel<StoreEvent>(config.diagnosticBufferCapacity)
  private val storeId = UUID.randomUUID().toString()
  private val closed = AtomicBoolean(false)
  private val channelsClosed = AtomicBoolean(false)
  private val onCloseInvoked = AtomicBoolean(false)
  private val mutableDroppedDiagnosticCount = MutableStateFlow(0L)
  private val mutableDroppedEventCount = MutableStateFlow(0L)
  private val mutableDroppedObserverNotificationCount = MutableStateFlow(0L)
  private val transitionSequence = AtomicLong(0L)
  private val latestJobs = ConcurrentHashMap<String, Job>()
  private val dropTasks = ConcurrentHashMap<String, String>()
  private val sequentialLock = Any()
  private val sequentialLanes = HashMap<String, SequentialLane<S, A, E>>()
  private val taskIdSequence = AtomicLong(0L)
  private val mutableState = MutableStateFlow(initialState)
  private val stateSubscriptionCount = MutableStateFlow(0)
  private val stateLock = Any()

  override val state: StateFlow<S> = object : StateFlow<S> by mutableState {
    override suspend fun collect(collector: FlowCollector<S>): Nothing {
      stateSubscriptionCount.update { it + 1 }
      try {
        mutableState.collect(collector)
      } finally {
        stateSubscriptionCount.update { (it - 1).coerceAtLeast(0) }
      }
    }
  }

  override val events: Flow<E> = eventQueue.receiveAsFlow()

  override val diagnostics: Flow<StoreEvent> = diagnosticQueue.receiveAsFlow()

  override val droppedDiagnosticCount: StateFlow<Long> = mutableDroppedDiagnosticCount.asStateFlow()

  override val droppedEventCount: StateFlow<Long> = mutableDroppedEventCount.asStateFlow()

  override val droppedObserverNotificationCount: StateFlow<Long> =
    mutableDroppedObserverNotificationCount.asStateFlow()

  init {
    notifyLifecycleObservers { it.onStoreCreated(name, storeId, initialState) }
    scope.launch {
      try {
        for (message in queue) {
          handleActorMessage(message)
        }
      } finally {
        while (true) {
          val pending = queue.tryReceive().getOrNull() ?: break
          pending.acknowledgement?.completeExceptionally(
            IllegalStateException("Ekam store '$name' closed before processing the message."),
          )
        }
      }
    }
    storeJob.invokeOnCompletion {
      closed.compareAndSet(false, true)
      closeChannels()
    }
  }

  internal fun enqueueStart(callbacks: List<HandlerScope<S, A, E>.() -> Unit>) {
    if (callbacks.isEmpty()) return
    queue.trySend(ActorMessage.Start(callbacks))
  }

  internal fun startStreams() {
    observedStreams.forEach { stream ->
      launchObservedStream(stream)
    }
  }

  override fun dispatch(action: A): Boolean {
    if (closed.get()) return false
    val result = queue.trySend(ActorMessage.Action(action))
    if (result.isFailure && !closed.get()) {
      publishDiagnostic(
        ActionDroppedEvent(name, runtime.clock.nowEpochMillis(), action.javaClass.simpleName),
      )
    }
    return result.isSuccess
  }

  override suspend fun send(action: A) {
    currentCoroutineContext().ensureActive()
    check(!closed.get()) { "Ekam store '$name' is closed." }
    val acknowledgement = CompletableDeferred<Unit>()
    queue.send(ActorMessage.Action(action, acknowledgement))
    acknowledgement.await()
  }

  private suspend fun handleActorMessage(message: ActorMessage<S, A, E>) {
    try {
      when (message) {
        is ActorMessage.Start -> processStart(message.callbacks)
        is ActorMessage.Action -> processAction(message.action)
        is ActorMessage.Observed -> processHandlerBlock(
          actionType = "observe:${message.sourceName}",
          summary = "${message.sourceName}(${message.summary})",
          block = message.block,
        )
        is ActorMessage.TaskUpdate -> processTaskUpdate(message)
        is ActorMessage.TaskEmitEvent -> processTaskEmitEvent(message)
        is ActorMessage.TaskError -> processTaskError(message)
      }
      message.acknowledgement?.complete(Unit)
    } catch (cancelled: CancellationException) {
      message.acknowledgement?.completeExceptionally(cancelled)
      if (!currentCoroutineContext().isActive) throw cancelled
      publishDiagnostic(
        ActionProcessingFailedEvent(
          storeName = name,
          occurredAtEpochMs = runtime.clock.nowEpochMillis(),
          actionType = messageActionType(message),
          message = cancelled.message ?: "Handler cancelled",
        ),
      )
    } catch (failure: Exception) {
      publishDiagnostic(
        ActionProcessingFailedEvent(
          storeName = name,
          occurredAtEpochMs = runtime.clock.nowEpochMillis(),
          actionType = messageActionType(message),
          message = failure.message ?: failure::class.java.simpleName,
        ),
      )
      message.acknowledgement?.completeExceptionally(failure)
    }
  }

  private fun messageActionType(message: ActorMessage<S, A, E>): String = when (message) {
    is ActorMessage.Start -> "onStart"
    is ActorMessage.Action -> message.action.javaClass.simpleName
    is ActorMessage.Observed -> "observe:${message.sourceName}"
    is ActorMessage.TaskUpdate -> "task:${message.taskKey}:update"
    is ActorMessage.TaskEmitEvent -> "task:${message.taskKey}:event"
    is ActorMessage.TaskError -> "task:${message.taskKey}:error"
  }

  private fun processStart(callbacks: List<HandlerScope<S, A, E>.() -> Unit>) {
    callbacks.forEach { callback ->
      processHandlerBlock(
        actionType = "onStart",
        summary = "onStart",
        block = callback,
      )
    }
  }

  private fun processAction(action: A) {
    synchronized(stateLock) {
      val actionType = action.javaClass.simpleName
      publishDiagnostic(
        ActionAcceptedEvent(
          storeName = name,
          occurredAtEpochMs = runtime.clock.nowEpochMillis(),
          actionType = actionType,
        ),
      )
      val handler = handlers[action.javaClass]
      if (handler == null) {
        publishDiagnostic(
          UnhandledActionEvent(
            storeName = name,
            occurredAtEpochMs = runtime.clock.nowEpochMillis(),
            actionType = actionType,
          ),
        )
        if (config.failOnUnhandledAction) {
          throw IllegalArgumentException(
            "No Ekam handler registered for action '${action.javaClass.name}'.",
          )
        }
        return
      }
      notifyObservers { it.onActionReceived(name, storeId, action) }
      executeHandlerAndCommit(
        actionType = actionType,
        summary = action.toString(),
      ) {
        handler.handle(this, action)
      }
    }
  }

  private fun processHandlerBlock(
    actionType: String,
    summary: String,
    block: HandlerScope<S, A, E>.() -> Unit,
  ) {
    synchronized(stateLock) {
      executeHandlerAndCommit(
        actionType = actionType,
        summary = summary,
        block = block,
      )
    }
  }

  private fun processTaskUpdate(message: ActorMessage.TaskUpdate<S, A, E>) {
    if (!message.taskJob.isActive) {
      throw CancellationException("Task '${message.taskKey}' was cancelled before state update.")
    }
    synchronized(stateLock) {
      if (!message.taskJob.isActive) {
        throw CancellationException("Task '${message.taskKey}' was cancelled before state update.")
      }
      executeHandlerAndCommit(
        actionType = "task:${message.taskKey}",
        summary = "task(${message.taskKey}).update",
      ) {
        update(message.transform)
      }
    }
  }

  private fun processTaskEmitEvent(message: ActorMessage.TaskEmitEvent<S, A, E>) {
    if (!message.taskJob.isActive) {
      throw CancellationException("Task '${message.taskKey}' was cancelled before emitting event.")
    }
    synchronized(stateLock) {
      if (!message.taskJob.isActive) {
        throw CancellationException("Task '${message.taskKey}' was cancelled before emitting event.")
      }
      enqueueEvent(message.event)
    }
  }

  private fun processTaskError(message: ActorMessage.TaskError<S, A, E>) {
    if (!message.taskJob.isActive) {
      throw CancellationException("Task '${message.taskKey}' was cancelled before error handling.")
    }
    synchronized(stateLock) {
      if (!message.taskJob.isActive) {
        throw CancellationException("Task '${message.taskKey}' was cancelled before error handling.")
      }
      message.releaseAdmission()
      executeHandlerAndCommit(
        actionType = "task:${message.taskKey}:error",
        summary = "task(${message.taskKey}).onError(${message.failure::class.java.simpleName})",
      ) {
        message.onError(this, message.failure)
      }
    }
  }

  private fun executeHandlerAndCommit(
    actionType: String,
    summary: String,
    block: HandlerScope<S, A, E>.() -> Unit,
  ) {
    val previousState = mutableState.value
    val startedAtNanos = System.nanoTime()
    val handlerScope = HandlerScope<S, A, E>(previousState) {
      "$name-task-${taskIdSequence.incrementAndGet()}"
    }.apply(block)
    val durationMicros = (System.nanoTime() - startedAtNanos) / 1_000L
    val nextSequence = transitionSequence.incrementAndGet()
    val nextState = handlerScope.currentState
    mutableState.value = nextState
    val committedAtEpochMs = runtime.clock.nowEpochMillis()

    if (shouldBuildTransitionTrace) {
      val trace = TraceEntry(
        index = nextSequence.toInt(),
        storeName = name,
        timestampMs = committedAtEpochMs,
        actionSummary = summary,
        stateSnapshot = nextState,
        stateSummary = nextState.toString(),
        diffs = StateDiffCalculator.diff(previousState, nextState),
        tasks = handlerScope.tasks.map { "${it.key}[${it.mode.name}]" },
        events = handlerScope.events.map { it.toString() },
        handlerDurationMicros = durationMicros,
        storeId = storeId,
      )
      notifyObservers { it.onTransition(trace) }
    }
    if (nextState != previousState && (persistence != null || onStatePersisted != null)) {
      persistenceQueue.trySend(nextState)
    }
    val committedEvent = TransitionCommittedEvent(
      storeName = name,
      occurredAtEpochMs = committedAtEpochMs,
      transitionSequence = nextSequence,
      actionType = actionType,
      handlerDurationMicros = durationMicros,
    )
    publishDiagnostic(committedEvent)
    notifyObservers { it.onTransitionCommitted(committedEvent) }
    handlerScope.events.forEach(::enqueueEvent)
    handlerScope.tasks.forEach(::schedule)
  }

  private fun enqueueEvent(event: E) {
    if (eventQueue.trySend(event).isFailure) {
      mutableDroppedEventCount.update { it + 1L }
      notifyObservers { it.onEventDropped(name, event) }
    }
  }

  private fun <T> launchObservedStream(stream: ObservedStream<S, A, E, T>) {
    when (val mode = stream.mode) {
      ObserveMode.AlwaysActive -> scope.launch { collectObservedStreamSafely(stream) }
      is ObserveMode.WhileSubscribed -> scope.launch {
        var sourceJob: Job? = null
        var stopJob: Job? = null
        stateSubscriptionCount
          .map { it > 0 }
          .distinctUntilChanged()
          .collect { hasSubscribers ->
            if (hasSubscribers) {
              stopJob?.cancel()
              stopJob = null
              if (sourceJob?.isActive != true) {
                sourceJob = launch { collectObservedStreamSafely(stream) }
              }
            } else if (sourceJob?.isActive == true && stopJob == null) {
              stopJob = launch {
                delay(mode.stopTimeout)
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

  private suspend fun <T> collectObservedStreamSafely(stream: ObservedStream<S, A, E, T>) {
    val retry = stream.retry
    flow<T> {
      stream.flow.collect { value ->
        val ack = CompletableDeferred<Unit>()
        queue.send(
          ActorMessage.Observed(
            sourceName = stream.name,
            summary = value.toString(),
            block = { stream.onEach(this, value) },
            acknowledgement = ack,
          ),
        )
        ack.await()
      }
    }
      .retryWhen { failure, retryIndex ->
        val attempt = retryIndex.toInt() + 1
        val eligible = retry != null && attempt < retry.maxAttempts && failure !is CancellationException &&
          try {
            retry.shouldRetry(failure)
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (_: Exception) {
            false
          }
        if (eligible) delay(requireNotNull(retry).computeDelay(attempt))
        eligible
      }
      .catch { failure ->
        if (failure is CancellationException) throw failure
        notifyObservers { it.onObserveError(name, stream.name, failure) }
        publishDiagnostic(
          ObserveFailedEvent(
            storeName = name,
            occurredAtEpochMs = runtime.clock.nowEpochMillis(),
            sourceName = stream.name,
            message = failure.message ?: failure::class.java.simpleName,
          ),
        )
        val onError = stream.onError
        if (onError != null && !closed.get()) {
          val ack = CompletableDeferred<Unit>()
          try {
            queue.send(
              ActorMessage.Observed(
                sourceName = stream.name,
                summary = "error:${failure::class.java.simpleName}",
                block = { onError(this, failure) },
                acknowledgement = ack,
              ),
            )
            ack.await()
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (_: ClosedSendChannelException) {
            // Store closed while delivering observe error.
          } catch (_: Exception) {
            // Handler exception is already recorded by the actor via ActionProcessingFailedEvent.
          }
        }
      }
      .collect()
  }

  private fun schedule(task: TaskDescriptor<S, A, E>) {
    if (closed.get()) return
    publishTask(task, TaskLifecycleOutcome.SCHEDULED)
    when (task.mode) {
      TaskMode.Concurrent -> launchTask(task)
      TaskMode.Latest -> {
        latestJobs.remove(task.key)?.cancel(LatestSupersededException(task.key))
        lateinit var job: Job
        job = launchTask(
          task = task,
          start = CoroutineStart.LAZY,
          releaseAdmission = { latestJobs.remove(task.key, job) },
          after = { latestJobs.remove(task.key, job) },
        )
        latestJobs[task.key] = job
        job.invokeOnCompletion { latestJobs.remove(task.key, job) }
        job.start()
      }
      TaskMode.Drop -> {
        if (dropTasks.putIfAbsent(task.key, task.id) != null) {
          publishTask(task, TaskLifecycleOutcome.DROPPED)
        } else {
          launchTask(
            task = task,
            releaseAdmission = { dropTasks.remove(task.key, task.id) },
            after = { dropTasks.remove(task.key, task.id) },
          )
        }
      }
      TaskMode.Sequential -> enqueueSequential(task)
    }
  }

  private fun enqueueSequential(task: TaskDescriptor<S, A, E>) {
    var dropped = false
    var workerToStart: Job? = null
    synchronized(sequentialLock) {
      if (closed.get()) return
      val existing = sequentialLanes[task.key]
      val lane = if (existing != null && !existing.closed && existing.worker.isActive) {
        existing
      } else {
        val channel = Channel<TaskDescriptor<S, A, E>>(config.taskBufferCapacity)
        lateinit var newLane: SequentialLane<S, A, E>
        val worker = scope.launch(runtime.dispatchers.default, start = CoroutineStart.LAZY) {
          for (queued in channel) {
            try {
              executeTask(queued)
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (failure: Exception) {
              notifyObservers { it.onTaskFailure(name, queued.id, queued.key, failure) }
              publishTask(queued, TaskLifecycleOutcome.FAILED)
            }
          }
        }
        newLane = SequentialLane(channel, worker)
        sequentialLanes[task.key] = newLane
        worker.invokeOnCompletion {
          synchronized(sequentialLock) {
            newLane.closed = true
            if (sequentialLanes[task.key] === newLane) {
              sequentialLanes.remove(task.key)
            }
            channel.close()
          }
        }
        workerToStart = worker
        newLane
      }
      if (lane.channel.trySend(task).isFailure) {
        dropped = true
      }
    }
    workerToStart?.start()
    if (dropped) publishTask(task, TaskLifecycleOutcome.DROPPED)
  }

  private fun launchTask(
    task: TaskDescriptor<S, A, E>,
    start: CoroutineStart = CoroutineStart.DEFAULT,
    releaseAdmission: () -> Unit = {},
    after: () -> Unit = {},
  ): Job = scope.launch(runtime.dispatchers.default, start = start) {
    try {
      executeTask(task, releaseAdmission)
    } finally {
      after()
    }
  }

  private suspend fun executeTask(
    task: TaskDescriptor<S, A, E>,
    releaseAdmission: () -> Unit = {},
  ) {
    val taskJob = currentCoroutineContext().job
    if (task.debounce > Duration.ZERO) {
      try {
        delay(task.debounce)
      } catch (cancelled: CancellationException) {
        publishTaskCancelled(task, cancelled, attempt = null)
        throw cancelled
      }
    }

    val taskScope = TaskScope<S, A, E>(
      stateReader = { mutableState.value },
      commitUpdate = { transform ->
        currentCoroutineContext().ensureActive()
        val ack = CompletableDeferred<Unit>()
        try {
          queue.send(ActorMessage.TaskUpdate(task.id, task.key, taskJob, transform, ack))
          ack.await()
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          throw TaskActorCommitException(failure)
        }
      },
      commitEvent = { event ->
        currentCoroutineContext().ensureActive()
        val ack = CompletableDeferred<Unit>()
        try {
          queue.send(ActorMessage.TaskEmitEvent(task.id, task.key, taskJob, event, ack))
          ack.await()
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          throw TaskActorCommitException(failure)
        }
      },
    )

    var attempt = 1
    var baseDelay = task.retry.initialDelay
    while (true) {
      publishTask(task, TaskLifecycleOutcome.STARTED, attempt)
      try {
        task.work(taskScope)
        publishTask(task, TaskLifecycleOutcome.COMPLETED, attempt)
        break
      } catch (cancelled: CancellationException) {
        publishTaskCancelled(task, cancelled, attempt)
        throw cancelled
      } catch (commitFailure: TaskActorCommitException) {
        val cause = commitFailure.cause ?: commitFailure
        notifyObservers { it.onTaskFailure(name, task.id, task.key, cause) }
        publishTask(task, TaskLifecycleOutcome.FAILED, attempt)
        break
      } catch (failure: Exception) {
        val retry = task.retry
        val shouldRetry = if (attempt >= retry.maxAttempts) {
          false
        } else {
          try {
            retry.shouldRetry(failure)
          } catch (cancelled: CancellationException) {
            publishTaskCancelled(task, cancelled, attempt)
            throw cancelled
          } catch (policyFailure: Exception) {
            if (policyFailure !== failure) failure.addSuppressed(policyFailure)
            false
          }
        }
        if (!shouldRetry) {
          val onError = task.onError
          if (onError != null && taskJob.isActive && !closed.get()) {
            val ack = CompletableDeferred<Unit>()
            try {
              queue.send(
                ActorMessage.TaskError(
                  taskId = task.id,
                  taskKey = task.key,
                  taskJob = taskJob,
                  failure = failure,
                  onError = onError,
                  releaseAdmission = releaseAdmission,
                  acknowledgement = ack,
                ),
              )
              ack.await()
            } catch (cancelled: CancellationException) {
              publishTaskCancelled(task, cancelled, attempt)
              throw cancelled
            } catch (errorHandlerFailure: Exception) {
              if (errorHandlerFailure !== failure) failure.addSuppressed(errorHandlerFailure)
            }
          }
          releaseAdmission()
          notifyObservers { it.onTaskFailure(name, task.id, task.key, failure) }
          publishTask(task, TaskLifecycleOutcome.FAILED, attempt)
          break
        }
        publishTask(task, TaskLifecycleOutcome.RETRIED, attempt)
        try {
          delay(retry.computeDelay(baseDelay))
        } catch (cancelled: CancellationException) {
          publishTaskCancelled(task, cancelled, attempt)
          throw cancelled
        }
        currentCoroutineContext().ensureActive()
        val nextDelayMs = (baseDelay.inWholeMilliseconds.toDouble() * retry.backoffMultiplier)
          .coerceAtMost(retry.maxDelay.inWholeMilliseconds.toDouble())
          .toLong()
        baseDelay = nextDelayMs.milliseconds
        attempt++
      }
    }
  }

  private fun publishTaskCancelled(
    task: TaskDescriptor<S, A, E>,
    cancelled: CancellationException,
    attempt: Int?,
  ) {
    val outcome = if (cancelled is LatestSupersededException) {
      TaskOutcome.CancelledByLatest
    } else {
      TaskOutcome.Cancelled
    }
    publishTask(task, TaskLifecycleOutcome.CANCELLED, attempt, overrideOutcome = outcome)
  }

  private fun publishTask(
    task: TaskDescriptor<S, A, E>,
    outcome: TaskLifecycleOutcome,
    attempt: Int? = null,
    overrideOutcome: TaskOutcome? = null,
  ) {
    val timestamp = runtime.clock.nowEpochMillis()
    val traceOutcome = overrideOutcome ?: when (outcome) {
      TaskLifecycleOutcome.SCHEDULED -> TaskOutcome.Scheduled
      TaskLifecycleOutcome.STARTED -> TaskOutcome.Started
      TaskLifecycleOutcome.RETRIED -> TaskOutcome.Retried
      TaskLifecycleOutcome.COMPLETED -> TaskOutcome.Executed
      TaskLifecycleOutcome.CANCELLED -> TaskOutcome.Cancelled
      TaskLifecycleOutcome.FAILED -> TaskOutcome.Failed
      TaskLifecycleOutcome.DROPPED -> TaskOutcome.DroppedWhileBusy
    }
    notifyObservers { observer ->
      observer.onTaskEvent(
        TaskTraceEvent(
          storeName = name,
          timestampMs = timestamp,
          taskName = task.key,
          mode = task.mode,
          key = task.key,
          outcome = traceOutcome,
          taskId = task.id,
          attempt = attempt,
          storeId = storeId,
        ),
      )
    }
    publishDiagnostic(
      TaskLifecycleEvent(
        storeName = name,
        occurredAtEpochMs = timestamp,
        taskId = task.id,
        taskName = task.key,
        outcome = outcome,
        attempt = attempt,
      ),
    )
  }

  private fun publishDiagnostic(event: StoreEvent) {
    if (diagnosticQueue.trySend(event).isFailure) {
      mutableDroppedDiagnosticCount.update { it + 1L }
    }
  }

  private fun reportPersistenceFailure(failure: Throwable) {
    publishDiagnostic(
      StatePersistenceFailedEvent(
        storeName = name,
        occurredAtEpochMs = runtime.clock.nowEpochMillis(),
        message = failure.message ?: failure::class.java.simpleName,
      ),
    )
    notifyObservers { it.onStatePersistenceError(name, failure) }
  }

  private fun notifyObservers(callback: (StoreObserver) -> Unit) {
    if (observers.isEmpty()) return
    if (observerQueue.trySend(callback).isFailure) {
      mutableDroppedObserverNotificationCount.update { it + 1L }
      val dropped = mutableDroppedObserverNotificationCount.value
      publishDiagnostic(
        ObserverNotificationDroppedEvent(
          storeName = name,
          occurredAtEpochMs = runtime.clock.nowEpochMillis(),
          droppedCount = dropped,
        ),
      )
    }
  }

  private fun notifyLifecycleObservers(callback: (StoreObserver) -> Unit) {
    observers.forEach { observer ->
      try {
        callback(observer)
      } catch (_: Exception) {
        // Lifecycle observers are diagnostics; failures must not prevent construction or shutdown.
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
    eventQueue.close()
    persistenceQueue.close()
    synchronized(sequentialLock) {
      sequentialLanes.values.forEach {
        it.closed = true
        it.channel.close()
      }
      sequentialLanes.clear()
    }

    val closeDiagnostics = {
      observerQueue.close()
      diagnosticQueue.close()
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

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    queue.close()
    storeJob.cancel()
  }

  override suspend fun closeAndJoin() {
    close()
    storeJob.cancelAndJoin()
    persistenceWorkerJob?.join()
    observerWorkerJob?.join()
    finalizeClose()
  }
}

/**
 * Synchronous handler scope available inside `on<Action>`, `onStart`, `observe`, and `task(..., onError = ...)`.
 *
 * Annotated with [EkamDsl] to enforce compile-time scope isolation from [StoreBuilder] and [TaskScope].
 */
@EkamDsl
class HandlerScope<S : Any, A : Any, E : Any> internal constructor(
  initialState: S,
  private val taskIdFactory: () -> String,
) {
  internal var currentStateValue: S = initialState
    private set
  internal val events = mutableListOf<E>()
  internal val tasks = mutableListOf<TaskDescriptor<S, A, E>>()

  /** Latest state snapshot within this synchronous actor transition. */
  val currentState: S
    get() = currentStateValue

  /**
   * Applies a pure, synchronous state transformation.
   *
   * Because the receiver is marked with [EkamDsl], calling `task(...)` or `emitEvent(...)`
   * implicitly inside `update { ... }` is rejected at compile time.
   */
  fun update(transform: (@EkamDsl S).() -> S) {
    currentStateValue = currentStateValue.transform()
  }

  /** Emits an ephemeral one-shot UI event after this transition commits. */
  fun emitEvent(event: E) {
    events += event
  }

  /**
   * Schedules keyed asynchronous work outside the actor using [mode], optional [debounce],
   * [retry] policy, and actor-serialized [onError] recovery.
   *
   * `CancellationException` is always rethrown and never passed to [onError] or retried.
   */
  fun task(
    key: String,
    mode: TaskMode = TaskMode.Latest,
    debounce: Duration = Duration.ZERO,
    retry: TaskRetryPolicy = TaskRetryPolicy.None,
    onError: (HandlerScope<S, A, E>.(Throwable) -> Unit)? = null,
    block: suspend TaskScope<S, A, E>.() -> Unit,
  ) {
    tasks += TaskDescriptor(
      id = taskIdFactory(),
      key = key,
      mode = mode,
      debounce = debounce,
      retry = retry,
      onError = onError,
      work = block,
    )
  }
}

/**
 * Coroutine scope available inside a `task(...)` block.
 *
 * State updates and events are routed through the store's single-writer actor queue, preventing
 * off-actor mutation and dropping stale commits from cancelled [TaskMode.Latest] tasks.
 */
@EkamDsl
class TaskScope<S : Any, A : Any, E : Any> internal constructor(
  private val stateReader: () -> S,
  private val commitUpdate: suspend ((@EkamDsl S).() -> S) -> Unit,
  private val commitEvent: suspend (E) -> Unit,
) {
  /** Live immutable state snapshot of the store. */
  val currentState: S
    get() = stateReader()

  /**
   * Routes a pure state transformation through the single-writer actor and suspends until committed.
   * Throws [CancellationException] if this task was cancelled before commit.
   */
  suspend fun update(transform: (@EkamDsl S).() -> S) = commitUpdate(transform)

  /**
   * Routes an ephemeral one-shot UI event through the single-writer actor and suspends until enqueued.
   * Throws [CancellationException] if this task was cancelled before emission.
   */
  suspend fun emitEvent(event: E) = commitEvent(event)
}

@PublishedApi
internal fun interface ActionHandler<S : Any, A : Any, E : Any> {
  fun handle(scope: HandlerScope<S, A, E>, action: A)
}

/**
 * Unified 6-verb Ekam store builder (`on`, `onStart`, `observe` + `update`, `task`, `emitEvent`).
 */
@EkamDsl
class StoreBuilder<S : Any, A : Any, E : Any> @PublishedApi internal constructor(
  @PublishedApi internal val storeName: String = "EkamStore",
) {
  @PublishedApi
  internal val handlers = linkedMapOf<Class<out A>, ActionHandler<S, A, E>>()
  internal val startCallbacks = mutableListOf<HandlerScope<S, A, E>.() -> Unit>()
  internal val observedStreams = mutableListOf<ObservedStream<S, A, E, *>>()

  /**
   * Registers an exact-class synchronous handler for [SubAction].
   * Abstract classes, interfaces, and duplicate registrations for the same concrete class fail fast at build time.
   */
  @Suppress("UNCHECKED_CAST")
  inline fun <reified SubAction : A> on(
    noinline block: HandlerScope<S, A, E>.(SubAction) -> Unit,
  ) {
    val type = SubAction::class.java
    require(!type.isInterface && !Modifier.isAbstract(type.modifiers)) {
      "Store '$storeName': on<${type.name}> requires a concrete action class; " +
        "abstract classes and interfaces cannot match exact runtime action types."
    }
    require(!handlers.containsKey(type)) {
      "Store '$storeName': a handler for ${type.name} is already registered."
    }
    handlers[type] = ActionHandler { scope, action -> block(scope, action as SubAction) }
  }

  /**
   * Registers a startup hook that runs once on the single-writer actor after optional state
   * restoration and before any externally dispatched actions.
   */
  fun onStart(block: HandlerScope<S, A, E>.() -> Unit) {
    startCallbacks += block
  }

  /**
   * Collects [flow] safely within the store's coroutine scope, executing [onEach] on the
   * single-writer actor for every emitted value.
   */
  fun <T> observe(
    flow: Flow<T>,
    name: String = "observe-${observedStreams.size + 1}",
    mode: ObserveMode = ObserveMode.AlwaysActive,
    retry: ObserveRetryPolicy? = null,
    onError: (HandlerScope<S, A, E>.(Throwable) -> Unit)? = null,
    onEach: HandlerScope<S, A, E>.(T) -> Unit,
  ) {
    require(name.isNotBlank()) { "Store '$storeName': observed stream name must not be blank." }
    require(observedStreams.none { it.name == name }) {
      "Store '$storeName': an observed stream named '$name' is already registered."
    }
    observedStreams += ObservedStream(
      name = name,
      flow = flow,
      mode = mode,
      retry = retry,
      onError = onError,
      onEach = onEach,
    )
  }
}

/** Unambiguous alias for an event-free [EkamStore] without exposing a marker type. */
typealias StateStore<S, A> = EkamStore<S, A, Nothing>

/**
 * Creates an event-free [EkamStore] using the unified 6-verb DSL without requiring a marker type.
 */
fun <S : Any, A : Any> createStateStore(
  initialState: S,
  scope: CoroutineScope,
  name: String = "EkamStore",
  runtime: EkamRuntime = EkamRuntime(),
  config: EkamStoreConfig = runtime.defaultStoreConfig,
  persistence: StatePersistence<S>? = null,
  onStatePersisted: ((S) -> Unit)? = null,
  onClose: (() -> Unit)? = null,
  block: StoreBuilder<S, A, Nothing>.() -> Unit,
): StateStore<S, A> = createStore<S, A, Nothing>(
  initialState = initialState,
  scope = scope,
  name = name,
  runtime = runtime,
  config = config,
  persistence = persistence,
  onStatePersisted = onStatePersisted,
  onClose = onClose,
  block = block,
)

/**
 * Creates a production [EkamStore] from the unified 6-verb DSL.
 *
 * [persistence], when provided, restores initial state synchronously before the store is exposed;
 * subsequent state changes persist asynchronously on the runtime IO dispatcher via a conflated queue.
 */
fun <S : Any, A : Any, E : Any> createStore(
  initialState: S,
  scope: CoroutineScope,
  name: String = "EkamStore",
  runtime: EkamRuntime = EkamRuntime(),
  config: EkamStoreConfig = runtime.defaultStoreConfig,
  persistence: StatePersistence<S>? = null,
  onStatePersisted: ((S) -> Unit)? = null,
  onClose: (() -> Unit)? = null,
  block: StoreBuilder<S, A, E>.() -> Unit,
): EkamStore<S, A, E> {
  require(name.isNotBlank()) { "Store name must not be blank." }
  val builder = StoreBuilder<S, A, E>(storeName = name).apply(block)
  val restoredState = persistence?.restore(initialState) ?: initialState
  val store = DefaultEkamStore(
    name = name,
    initialState = restoredState,
    parentScope = scope,
    runtime = runtime,
    config = config,
    handlers = builder.handlers.toMap(),
    observedStreams = builder.observedStreams.toList(),
    persistence = persistence,
    onStatePersisted = onStatePersisted,
    onClose = onClose,
  )
  try {
    store.enqueueStart(builder.startCallbacks.toList())
    store.startStreams()
  } catch (failure: Throwable) {
    store.close()
    throw failure
  }
  return store
}
