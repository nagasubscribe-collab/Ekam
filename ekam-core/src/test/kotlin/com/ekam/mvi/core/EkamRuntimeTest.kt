package com.ekam.mvi.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class EkamRuntimeTest {
  @Test
  fun `runtime captures immutable execution dependencies and store policy`() {
    val config = EkamStoreConfig(
      failOnUnhandledAction = true,
      eventBufferCapacity = 12,
    )
    val runtime = EkamRuntime(defaultStoreConfig = config)

    assertTrue(runtime.defaultStoreConfig.failOnUnhandledAction)
    assertEquals(12, runtime.defaultStoreConfig.eventBufferCapacity)
  }

  @Test
  fun `store config rejects unbounded or invalid buffer capacities`() {
    assertThrows(IllegalArgumentException::class.java) {
      EkamStoreConfig(eventBufferCapacity = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamStoreConfig(actionBufferCapacity = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamStoreConfig(taskBufferCapacity = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamStoreConfig(diagnosticBufferCapacity = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamStoreConfig(observerBufferCapacity = 0)
    }
  }

  @Test
  fun `task retry policy computes bounded jittered delays and None executes once`() {
    assertEquals(1, TaskRetryPolicy.None.maxAttempts)
    assertEquals(Duration.ZERO, TaskRetryPolicy.None.initialDelay)

    val policy = TaskRetryPolicy(
      maxAttempts = 3,
      initialDelay = 100.milliseconds,
      maxDelay = 1.seconds,
      jitterFactor = 0.2,
    )
    assertEquals(80.milliseconds, policy.computeDelay(100.milliseconds, randomUnit = 0.0))
    assertEquals(120.milliseconds, policy.computeDelay(100.milliseconds, randomUnit = 1.0))
    assertEquals(1.seconds, policy.computeDelay(2.seconds, randomUnit = 1.0))
  }

  @Test
  fun `store event root is extensible by application-defined diagnostic types`() {
    data class ApplicationDiagnostic(
      override val storeName: String,
      override val occurredAtEpochMs: Long,
      val featureCode: String,
    ) : StoreEvent

    val event: StoreEvent = ApplicationDiagnostic("profile", 10L, "PROFILE_REFRESHED")

    assertTrue(event is ApplicationDiagnostic)
    assertEquals("PROFILE_REFRESHED", (event as ApplicationDiagnostic).featureCode)
  }
}
