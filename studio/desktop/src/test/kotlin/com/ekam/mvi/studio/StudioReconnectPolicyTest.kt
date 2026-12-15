package com.ekam.mvi.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StudioReconnectPolicyTest {
  @Test
  fun `retry delay grows exponentially and is capped`() {
    assertEquals(500L, StudioReconnectPolicy.delayBeforeRetry(1))
    assertEquals(1_000L, StudioReconnectPolicy.delayBeforeRetry(2))
    assertEquals(2_000L, StudioReconnectPolicy.delayBeforeRetry(3))
    assertEquals(4_000L, StudioReconnectPolicy.delayBeforeRetry(4))
    assertEquals(8_000L, StudioReconnectPolicy.delayBeforeRetry(5))
    assertEquals(8_000L, StudioReconnectPolicy.delayBeforeRetry(8))
  }

  @Test
  fun `retry number must be positive`() {
    assertThrows(IllegalArgumentException::class.java) {
      StudioReconnectPolicy.delayBeforeRetry(0)
    }
  }

  @Test
  fun `retry attempts are bounded`() {
    assertEquals(5, StudioReconnectPolicy.MAX_RETRIES)
  }
}
