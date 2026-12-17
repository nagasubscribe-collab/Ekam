package com.ekam.mvi.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EkamRuntimeTest {
  private data class ResultIntent(val value: Int) : EkamIntent

  @Test
  fun `runtime captures immutable execution dependencies and store policy`() {
    val config = EkamStoreConfig(
      enableInspector = true,
      enableStrictMode = false,
      effectBufferCapacity = 12,
    )
    val runtime = EkamRuntime(defaultStoreConfig = config)

    assertTrue(runtime.defaultStoreConfig.enableInspector)
    assertEquals(12, runtime.defaultStoreConfig.effectBufferCapacity)
    assertEquals(false, runtime.defaultStoreConfig.enableStrictMode)
  }

  @Test
  fun `store config rejects unbounded or invalid effect capacities`() {
    assertThrows(IllegalArgumentException::class.java) {
      EkamStoreConfig(effectBufferCapacity = 0)
    }
  }

  @Test
  fun `task descriptor retains typed result routing without a public command type`() = runBlocking {
    val task = TaskDescriptor<ResultIntent>(
      id = "task-1",
      typeName = "LoadProfile",
      concurrencyKey = "profile",
      concurrencyPolicy = ConcurrencyPolicy.Latest,
      retryPolicy = null,
      onFailure = null,
    ) { emit ->
      emit(ResultIntent(42))
    }
    val results = mutableListOf<ResultIntent>()

    task.execute { results += it }

    assertEquals(listOf(ResultIntent(42)), results)
    assertEquals("profile", task.concurrencyKey)
    assertEquals(ConcurrencyPolicy.Latest, task.concurrencyPolicy)
  }

  @Test
  fun `store event root is extensible by application-defined event types`() {
    data class ApplicationEvent(
      override val storeName: String,
      override val occurredAtEpochMs: Long,
      val featureCode: String,
    ) : StoreEvent

    val event: StoreEvent = ApplicationEvent("profile", 10L, "PROFILE_REFRESHED")

    assertTrue(event is ApplicationEvent)
    assertEquals("PROFILE_REFRESHED", (event as ApplicationEvent).featureCode)
  }
}
