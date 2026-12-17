package com.ekam.mvi.core

import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import java.util.concurrent.atomic.AtomicBoolean

/** Defines who is responsible for closing a connected child store. */
enum class ChildStoreOwnership {
  /** Closing the connection also closes the child store. */
  OWNED,
  /** Closing the connection detaches it and leaves the child store running. */
  BORROWED,
}

/**
 * A lifecycle-bound, idempotently closeable connection between a parent and child store.
 *
 * Closing stops both forwarding collectors. [closeAndJoin] additionally waits for those
 * collectors and, for an [ChildStoreOwnership.OWNED] connection, the child's lifecycle job.
 */
class EkamChildConnection internal constructor(
  private val stateJob: Job,
  private val effectJob: Job,
  private val childJob: Job,
  private val awaitChildShutdown: Boolean,
  private val closeOwnedChild: () -> Unit,
  private val onClosed: () -> Unit,
  private val onForwardingComplete: () -> Unit,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  private val forwardingReleased = AtomicBoolean(false)

  init {
    stateJob.invokeOnCompletion { releaseWhenForwardingCompletes() }
    effectJob.invokeOnCompletion { releaseWhenForwardingCompletes() }
  }

  private fun releaseWhenForwardingCompletes() {
    if (stateJob.isCompleted && effectJob.isCompleted && forwardingReleased.compareAndSet(false, true)) {
      onForwardingComplete()
    }
  }

  /** Whether this connection has begun closing. */
  val isClosed: Boolean
    get() = closed.get()

  /** Stops forwarding and applies the configured child ownership policy. Safe to call repeatedly. */
  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    stateJob.cancel()
    effectJob.cancel()
    try {
      closeOwnedChild()
    } finally {
      onClosed()
    }
  }

  /** Closes the connection and waits for its forwarding jobs and owned child shutdown. */
  suspend fun closeAndJoin() {
    close()
    joinAll(stateJob, effectJob)
    if (awaitChildShutdown) childJob.join()
  }
}
