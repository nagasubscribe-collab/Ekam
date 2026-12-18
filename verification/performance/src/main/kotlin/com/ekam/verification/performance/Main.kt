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

private const val WARMUP_OPERATIONS = 100_000
private const val MEASURED_OPERATIONS = 100_000
private const val BATCH_SIZE = 100
private const val CONCURRENT_PRODUCERS = 4
private const val MEASUREMENT_ROUNDS = 5

fun main() = runBlocking {
  println("Ekam actor throughput baseline")
  println("JVM=${System.getProperty("java.version")}")
  println("OS=${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
  println("Processors=${Runtime.getRuntime().availableProcessors()}")
  println("Warmup=$WARMUP_OPERATIONS, measured=$MEASURED_OPERATIONS, rounds=$MEASUREMENT_ROUNDS, batch=$BATCH_SIZE")

  val sequentialRates = mutableListOf<Double>()
  val sequentialBatches = mutableListOf<Long>()
  repeat(MEASUREMENT_ROUNDS) { round ->
    val warmup = newStore()
    repeat(WARMUP_OPERATIONS) { warmup.send(Increment) }
    warmup.closeAndJoin()

    val measured = newStore()
    val batchNanos = LongArray(MEASURED_OPERATIONS / BATCH_SIZE)
    val start = System.nanoTime()
    repeat(batchNanos.size) { batch ->
      val batchStart = System.nanoTime()
      repeat(BATCH_SIZE) { measured.send(Increment) }
      batchNanos[batch] = System.nanoTime() - batchStart
    }
    val elapsed = System.nanoTime() - start
    check(measured.state.value.count == MEASURED_OPERATIONS.toLong()) {
      "Sequential benchmark lost or duplicated transitions."
    }
    sequentialRates += printThroughput("sequential round ${round + 1}", MEASURED_OPERATIONS, elapsed)
    sequentialBatches.addAll(batchNanos.toList())
    measured.closeAndJoin()
  }
  printThroughputDistribution("sequential", sequentialRates)
  printBatchLatency("sequential", sequentialBatches.toLongArray())

  val concurrentRates = mutableListOf<Double>()
  repeat(MEASUREMENT_ROUNDS) { round ->
    val warmup = newStore()
    repeat(WARMUP_OPERATIONS) { warmup.send(Increment) }
    warmup.closeAndJoin()

    val measured = newStore()
    val perProducer = MEASURED_OPERATIONS / CONCURRENT_PRODUCERS
    val start = System.nanoTime()
    coroutineScope {
      repeat(CONCURRENT_PRODUCERS) {
        launch { repeat(perProducer) { measured.send(Increment) } }
      }
    }
    val elapsed = System.nanoTime() - start
    check(measured.state.value.count == MEASURED_OPERATIONS.toLong()) {
      "Concurrent benchmark lost or duplicated transitions."
    }
    concurrentRates += printThroughput("concurrent-$CONCURRENT_PRODUCERS-producers round ${round + 1}", MEASURED_OPERATIONS, elapsed)
    measured.closeAndJoin()
  }
  printThroughputDistribution("concurrent-$CONCURRENT_PRODUCERS-producers", concurrentRates)

  runObserverScenario("lightweight-observer", ::LightweightObserver)
  runObserverScenario("full-trace-observer", ::FullTraceObserver)
}

private suspend fun kotlinx.coroutines.CoroutineScope.runObserverScenario(
  label: String,
  observerFactory: () -> CountingObserver,
) {
  val rates = mutableListOf<Double>()
  val batches = mutableListOf<Long>()
  var totalCallbacks = 0L
  var totalDropped = 0L
  repeat(MEASUREMENT_ROUNDS) { round ->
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
    rates += printThroughput("$label round ${round + 1}", MEASURED_OPERATIONS, elapsed)
    batches.addAll(batchNanos.toList())
    totalCallbacks += observer.callbackCount.get()
    totalDropped += measured.droppedObserverNotificationCount.value
  }
  printThroughputDistribution(label, rates)
  printBatchLatency(label, batches.toLongArray())
  println("$label totalCallbacks=$totalCallbacks totalDroppedObserverNotifications=$totalDropped")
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

private fun printThroughput(label: String, operations: Int, elapsedNanos: Long): Double {
  val seconds = elapsedNanos / 1_000_000_000.0
  val operationsPerSecond = operations / seconds
  println(
    "$label: ${"%.0f".format(operationsPerSecond)} transitions/s; " +
      "elapsed=${"%.3f".format(seconds)}s",
  )
  return operationsPerSecond
}

private fun printThroughputDistribution(label: String, samples: List<Double>) {
  val sorted = samples.sorted()
  val median = sorted[sorted.lastIndex / 2]
  println(
    "$label distribution (${samples.size} rounds): " +
      "median=${"%.0f".format(median)} transitions/s " +
      "min=${"%.0f".format(sorted.first())} max=${"%.0f".format(sorted.last())}",
  )
}

private fun printBatchLatency(label: String, samples: LongArray) {
  val sorted = samples.sortedArray()
  fun percentile(p: Double): Double {
    val index = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
    return sorted[index] / BATCH_SIZE / 1_000.0
  }
  println(
    "$label per-transition batch latency across $MEASUREMENT_ROUNDS rounds: " +
      "p50=${"%.3f".format(percentile(0.50))}µs " +
      "p95=${"%.3f".format(percentile(0.95))}µs " +
      "p99=${"%.3f".format(percentile(0.99))}µs",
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
