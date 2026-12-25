package com.ekam.mvi.core

import kotlinx.coroutines.flow.Flow
import kotlin.time.Duration

/**
 * Immutable per-store policy for the Ekam runtime.
 *
 * This object contains policy only; execution resources are supplied by [EkamRuntime]. A store
 * captures its configuration at construction and never reads mutable process-global defaults.
 */
data class EkamStoreConfig(
  /** Fail fast in tests when an action has no registered `on<Action>` handler. */
  val failOnUnhandledAction: Boolean = false,
  /** Maximum buffered one-shot UI events before overflow is counted and dropped. */
  val eventBufferCapacity: Int = 64,
  /** Maximum buffered actions/messages in the single-writer actor queue. */
  val actionBufferCapacity: Int = 256,
  /** Maximum buffered tasks per [TaskMode.Sequential] key lane. */
  val taskBufferCapacity: Int = 128,
  /** Maximum buffered diagnostic [StoreEvent] records before overflow is counted and dropped. */
  val diagnosticBufferCapacity: Int = 256,
  /** Maximum queued observer notifications before overflow is counted and dropped. */
  val observerBufferCapacity: Int = 256,
) {
  init {
    require(eventBufferCapacity > 0) { "eventBufferCapacity must be positive" }
    require(actionBufferCapacity > 0) { "actionBufferCapacity must be positive" }
    require(taskBufferCapacity > 0) { "taskBufferCapacity must be positive" }
    require(diagnosticBufferCapacity > 0) { "diagnosticBufferCapacity must be positive" }
    require(observerBufferCapacity > 0) { "observerBufferCapacity must be positive" }
  }
}

/**
 * Immutable execution environment injected into Ekam stores.
 */
class EkamRuntime(
  val dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  val clock: EkamClock = SystemEkamClock,
  val defaultStoreConfig: EkamStoreConfig = EkamStoreConfig(),
  observers: List<StoreObserver> = emptyList(),
) {
  /** Immutable observer snapshot shared by stores created from this runtime. */
  val observers: List<StoreObserver> = observers.toList()
}

/**
 * Mutable construction DSL for an immutable [EkamRuntime].
 */
class EkamRuntimeBuilder {
  var dispatchers: EkamDispatchers = DefaultEkamDispatchers
  var clock: EkamClock = SystemEkamClock
  var defaultStoreConfig: EkamStoreConfig = EkamStoreConfig()

  private val configuredObservers = mutableListOf<StoreObserver>()

  /** Registers an observer once by identity. */
  fun addObserver(observer: StoreObserver) {
    if (configuredObservers.none { it === observer }) configuredObservers += observer
  }

  /** Registers a collection of observers while preserving their order and identity uniqueness. */
  fun addObservers(observers: Iterable<StoreObserver>) {
    observers.forEach(::addObserver)
  }

  /** Builds an immutable runtime snapshot. */
  fun build(): EkamRuntime = EkamRuntime(
    dispatchers = dispatchers,
    clock = clock,
    defaultStoreConfig = defaultStoreConfig,
    observers = configuredObservers,
  )
}

/** Entry point for constructing an immutable [EkamRuntime]. */
object Ekam {
  fun configure(block: EkamRuntimeBuilder.() -> Unit = {}): EkamRuntime =
    EkamRuntimeBuilder().apply(block).build()
}

/**
 * Extensible root for in-process runtime diagnostics exposed via [EkamStore.diagnostics].
 *
 * Distinct from the serialized tooling protocol envelopes in `:ekam-tooling`.
 */
interface StoreEvent {
  val storeName: String
  val occurredAtEpochMs: Long
}

/** An action was accepted into the serialized actor queue. */
data class ActionAcceptedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val actionType: String,
) : StoreEvent

/** A state persistence callback failed after the new state was committed. */
data class StatePersistenceFailedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val message: String,
) : StoreEvent

/** An `observe(...)` stream terminated after its configured retry policy was exhausted. */
data class ObserveFailedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val sourceName: String,
  val message: String,
) : StoreEvent

/** An action could not be accepted because the bounded dispatch queue was full. */
data class ActionDroppedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val actionType: String,
) : StoreEvent

/** An action reached the actor but has no registered `on<Action>` handler. */
data class UnhandledActionEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val actionType: String,
) : StoreEvent

/** A registered handler or actor transform failed before committing. */
data class ActionProcessingFailedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val actionType: String,
  val message: String,
) : StoreEvent

/** A bounded observer callback queue dropped one or more diagnostic notifications. */
data class ObserverNotificationDroppedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val droppedCount: Long,
) : StoreEvent

/** A synchronous transition completed and its state snapshot was committed. */
data class TransitionCommittedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val transitionSequence: Long,
  val actionType: String,
  val handlerDurationMicros: Long = 0L,
) : StoreEvent

/** A keyed asynchronous task changed lifecycle state. */
data class TaskLifecycleEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val taskId: String,
  val taskName: String,
  val outcome: TaskLifecycleOutcome,
  val attempt: Int? = null,
) : StoreEvent

/** Runtime task outcomes; distinct from the serialized tooling protocol's wire event kinds. */
enum class TaskLifecycleOutcome {
  SCHEDULED,
  STARTED,
  RETRIED,
  COMPLETED,
  CANCELLED,
  FAILED,
  DROPPED,
}

/** Internal work descriptor compiled by `HandlerScope.task(...)`. */
internal class TaskDescriptor<S : Any, A : Any, E : Any>(
  val id: String,
  val key: String,
  val mode: TaskMode,
  val debounce: Duration,
  val retry: TaskRetryPolicy,
  val onError: (HandlerScope<S, A, E>.(Throwable) -> Unit)?,
  val work: suspend TaskScope<S, A, E>.() -> Unit,
) {
  init {
    require(id.isNotBlank()) { "task id must not be blank" }
    require(key.isNotBlank()) { "task key must not be blank" }
    require(!debounce.isNegative()) { "task debounce must be >= 0" }
  }
}

/** Internal stream descriptor compiled by `StoreBuilder.observe(...)`. */
internal class ObservedStream<S : Any, A : Any, E : Any, T>(
  val name: String,
  val flow: Flow<T>,
  val mode: ObserveMode,
  val retry: ObserveRetryPolicy?,
  val onError: (HandlerScope<S, A, E>.(Throwable) -> Unit)?,
  val onEach: HandlerScope<S, A, E>.(T) -> Unit,
)
