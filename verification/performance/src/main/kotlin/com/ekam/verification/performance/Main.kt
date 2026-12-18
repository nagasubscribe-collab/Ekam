package com.ekam.verification.performance

import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.TraceEntry
import com.ekam.mvi.core.TransitionCommittedEvent
import com.ekam.mvi.core.ekamStore
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private data class CounterState(val count: Long = 0L) : EkamState
private data object Increment : EkamIntent

private const val WARMUP_OPERATIONS = 10_000
private const val MEASURED_OPERATIONS = 100_000
private const val BATCH_SIZE = 100
private const val CONCURRENT_PRODUCERS = 4

fun main() = runBlocking {
  println("Ekam actor throughput baseline")
  println("JVM=${System.getProperty("java.version")}")
  println("OS=${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
  println("Processors=${Runtime.getRuntime().availableProcessors()}")
  println("Warmup=$WARMUP_OPERATIONS, measured=$MEASURED_OPERATIONS, batch=$BATCH_SIZE")

  val sequential = newStore()
  repeat(WARMUP_OPERATIONS) { sequential.send(Increment) }
  sequential.closeAndJoin()

  val sequentialMeasured = newStore()
  val batchNanos = LongArray(MEASURED_OPERATIONS / BATCH_SIZE)
  val sequentialStart = System.nanoTime()
  repeat(batchNanos.size) { batch ->
    val batchStart = System.nanoTime()
    repeat(BATCH_SIZE) { sequentialMeasured.send(Increment) }
    batchNanos[batch] = System.nanoTime() - batchStart
  }
  val sequentialElapsed = System.nanoTime() - sequentialStart
  printThroughput("sequential", MEASURED_OPERATIONS, sequentialElapsed)
  printBatchLatency("sequential", batchNanos)
  check(sequentialMeasured.state.value.count == MEASURED_OPERATIONS.toLong()) {
    "Sequential benchmark lost or duplicated transitions."
  }
  sequentialMeasured.closeAndJoin()

  val concurrent = newStore()
  repeat(WARMUP_OPERATIONS) { concurrent.send(Increment) }
  concurrent.closeAndJoin()

  val concurrentMeasured = newStore()
  val perProducer = MEASURED_OPERATIONS / CONCURRENT_PRODUCERS
  val concurrentStart = System.nanoTime()
  coroutineScope {
    repeat(CONCURRENT_PRODUCERS) {
      launch {
        repeat(perProducer) { concurrentMeasured.send(Increment) }
      }
    }
  }
  val concurrentElapsed = System.nanoTime() - concurrentStart
  printThroughput("concurrent-$CONCURRENT_PRODUCERS-producers", MEASURED_OPERATIONS, concurrentElapsed)
  check(concurrentMeasured.state.value.count == MEASURED_OPERATIONS.toLong()) {
    "Concurrent benchmark lost or duplicated transitions."
  }
  concurrentMeasured.closeAndJoin()

  runObserverScenario("lightweight-observer", ::LightweightObserver)
  runObserverScenario("full-trace-observer", ::FullTraceObserver)
}

private suspend fun kotlinx.coroutines.CoroutineScope.runObserverScenario(
  label: String,
  observerFactory: () -> CountingObserver,
) {
  val warmupObserver = observerFactory()
  val warmup = newStore(listOf(warmupObserver))
  repeat(WARMUP_OPERATIONS) { warmup.send(Increment) }
  warmup.closeAndJoin()

  val observer = observerFactory()
  val measured = newStore(listOf(observer))
  val batchNanos = LongArray(MEASURED_OPERATIONS / BATCH_SIZE)
  val start = System.nanoTime()
  repeat(batchNanos.size) { batch ->
    val batchStart = System.nanoTime()
    repeat(BATCH_SIZE) { measured.send(Increment) }
    batchNanos[batch] = System.nanoTime() - batchStart
  }
  val elapsed = System.nanoTime() - start
  check(measured.state.value.count == MEASURED_OPERATIONS.toLong()) {
    "$label benchmark lost or duplicated transitions."
  }
  measured.closeAndJoin()
  printThroughput(label, MEASURED_OPERATIONS, elapsed)
  printBatchLatency(label, batchNanos)
  println(
    "$label callbacks=${observer.callbackCount.get()} " +
      "droppedObserverNotifications=${measured.droppedObserverNotificationCount.value}",
  )
}

private fun kotlinx.coroutines.CoroutineScope.newStore(
  observers: List<StoreObserver> = emptyList(),
) =
  ekamStore<CounterState, Increment>(
    name = "ekam-throughput-baseline",
    initialState = CounterState(),
    scope = this,
    runtime = EkamRuntime(observers = observers),
  ) {
    on<Increment> {
      reduce { copy(count = count + 1L) }
    }
  }

private fun printThroughput(label: String, operations: Int, elapsedNanos: Long) {
  val seconds = elapsedNanos / 1_000_000_000.0
  val operationsPerSecond = operations / seconds
  println(
    "$label: ${"%.0f".format(operationsPerSecond)} transitions/s; " +
      "elapsed=${"%.3f".format(seconds)}s",
  )
}

private fun printBatchLatency(label: String, samples: LongArray) {
  val sorted = samples.sortedArray()
  fun percentile(p: Double): Double {
    val index = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
    return sorted[index] / BATCH_SIZE / 1_000.0
  }
  println(
    "$label per-transition batch latency: " +
      "p50=${"%.3f".format(percentile(0.50))}µs " +
      "p95=${"%.3f".format(percentile(0.95))}µs " +
      "p99=${"%.3f".format(percentile(0.99))}µs " +
      "(derived from $BATCH_SIZE-send batches)",
  )
}

private interface CountingObserver : StoreObserver {
  val callbackCount: AtomicLong
}

private class LightweightObserver : CountingObserver {
  override val callbackCount = AtomicLong()
  override fun onTransitionCommitted(event: TransitionCommittedEvent) {
    callbackCount.incrementAndGet()
  }
}

private class FullTraceObserver : CountingObserver {
  override val requiresTransitionTrace: Boolean = true
  override val callbackCount = AtomicLong()
  override fun onTransition(entry: TraceEntry) {
    callbackCount.incrementAndGet()
  }
}
