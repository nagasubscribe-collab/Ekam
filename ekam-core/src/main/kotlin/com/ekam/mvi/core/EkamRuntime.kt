package com.ekam.mvi.core

/**
 * Immutable per-store policy for the Ekam 1.0 runtime.
 *
 * This object contains policy only; execution resources are supplied by [EkamRuntime]. A store
 * captures its configuration at construction and never reads mutable process-global defaults.
 */
data class EkamStoreConfig(
  /** Fail fast in tests when an intent has no registered handler. */
  val failOnUnhandledIntent: Boolean = false,
  val effectBufferCapacity: Int = 64,
  val intentBufferCapacity: Int = 256,
  val taskBufferCapacity: Int = 128,
  val eventBufferCapacity: Int = 256,
  /** Maximum queued observer notifications before overflow is counted and dropped. */
  val observerBufferCapacity: Int = 256,
) {
  init {
    require(effectBufferCapacity > 0) { "effectBufferCapacity must be positive" }
    require(intentBufferCapacity > 0) { "intentBufferCapacity must be positive" }
    require(taskBufferCapacity > 0) { "taskBufferCapacity must be positive" }
    require(eventBufferCapacity > 0) { "eventBufferCapacity must be positive" }
    require(observerBufferCapacity > 0) { "observerBufferCapacity must be positive" }
  }
}

/**
 * Immutable execution environment injected into Ekam 1.0 stores.
 *
 * Applications can share one runtime across stores or construct separate runtimes for isolated
 * subsystems and tests. Observer callbacks are delivered asynchronously by each store through
 * its bounded observer queue. [Ekam.configure] creates an immutable runtime snapshot; it does not
 * mutate process-global configuration or introduce a singleton runtime.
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
 *
 * Runtime extensions can contribute observers through [addObserver] without creating a dependency
 * from core to those extensions.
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

/**
 * Entry point for constructing an Ekam runtime.
 *
 * Example: `Ekam.configure { installTooling() }` works when the optional tooling module's
 * extension is on the classpath. Core exposes only the observer registration hook.
 */
object Ekam {
  fun configure(block: EkamRuntimeBuilder.() -> Unit = {}): EkamRuntime =
    EkamRuntimeBuilder().apply(block).build()
}

/**
 * Extensible root for runtime events.
 *
 * This is deliberately an interface rather than a sealed hierarchy: applications and framework
 * extensions can add event types without forcing exhaustive downstream when-expressions. Runtime
 * events are in-process objects; serialize them only through the tooling protocol adapter.
 */
interface StoreEvent {
  val storeName: String
  val occurredAtEpochMs: Long
}

/** A user or external intent was accepted into the serialized transition queue. */
data class IntentAcceptedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val intentType: String,
) : StoreEvent

/** A state persistence callback failed after the new state was committed. */
data class StatePersistenceFailedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val message: String,
) : StoreEvent

/** An event source terminated after its configured retry policy was exhausted. */
data class EventSourceFailedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val sourceName: String,
  val message: String,
) : StoreEvent

/** An intent could not be accepted because the bounded dispatch queue was full. */
data class IntentDroppedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val intentType: String,
) : StoreEvent

/** An intent reached the actor but has no registered handler. */
data class UnhandledIntentEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val intentType: String,
) : StoreEvent

/** A registered intent handler failed before its transition could commit. */
data class IntentProcessingFailedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val intentType: String,
  val message: String,
) : StoreEvent

/** A bounded observer callback queue dropped one or more diagnostic notifications. */
data class ObserverNotificationDroppedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val droppedCount: Long,
) : StoreEvent

/** A synchronous reducer completed and its state snapshot was committed. */
data class TransitionCommittedEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val transitionSequence: Long,
  val intentType: String,
  val reducerDurationMicros: Long = 0L,
) : StoreEvent

/** A typed internal task changed lifecycle state. */
data class TaskLifecycleEvent(
  override val storeName: String,
  override val occurredAtEpochMs: Long,
  val taskId: String,
  val taskType: String,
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

/**
 * Internal typed work descriptor used by the 1.0 scheduler.
 *
 * Feature-facing APIs will register suspend work in the progressive DSL. The DSL compiler creates
 * these descriptors so no command type parameter or command marker interface leaks into Store APIs.
 * The result channel remains typed to the store's intent hierarchy.
 */
internal class TaskDescriptor<I : EkamIntent>(
  val id: String,
  val typeName: String,
  val concurrencyKey: String,
  val concurrencyPolicy: ConcurrencyPolicy,
  val retryPolicy: RetryPolicy?,
  private val onFailure: ((Throwable) -> I?)?,
  private val work: suspend (emit: suspend (I) -> Unit) -> Unit,
) {
  init {
    require(id.isNotBlank()) { "task id must not be blank" }
    require(typeName.isNotBlank()) { "task typeName must not be blank" }
    require(concurrencyKey.isNotBlank()) { "task concurrencyKey must not be blank" }
  }

  suspend fun execute(emit: suspend (I) -> Unit) = work(emit)

  fun failureIntent(failure: Throwable): I? = onFailure?.invoke(failure)
}
