package com.ekam.mvi.studio

/** Bounded exponential backoff for transient Studio loopback disconnects. */
internal object StudioReconnectPolicy {
  const val MAX_RETRIES = 5
  private const val INITIAL_DELAY_MS = 500L
  private const val MAX_DELAY_MS = 8_000L

  /** retryNumber is one-based; delays cap at eight seconds. */
  fun delayBeforeRetry(retryNumber: Int): Long {
    require(retryNumber >= 1) { "retryNumber must be positive" }
    var delay = INITIAL_DELAY_MS
    repeat(retryNumber - 1) {
      delay = (delay * 2).coerceAtMost(MAX_DELAY_MS)
    }
    return delay
  }
}
