package com.ekam.mvi.core

/**
 * Platform-neutral persistence boundary for an immutable store state.
 *
 * [restore] is synchronous and runs before the store is exposed, establishing a restore barrier.
 * [persist] is suspendable and runs on the runtime IO dispatcher after state commits. Persistence
 * writes are conflated to the latest snapshot when a previous write is still running; implementors
 * should treat writes as idempotent snapshot replacement, not an append-only audit log.
 */
interface StatePersistence<S : EkamState> {
  /** Restores a saved snapshot or returns [defaultState] when no compatible snapshot exists. */
  fun restore(defaultState: S): S

  /** Persists a committed snapshot. Must be safe to retry with the same state value. */
  suspend fun persist(state: S)
}
