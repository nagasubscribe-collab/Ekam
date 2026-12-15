package com.ekam.mvi.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudioSnapshotDiffTest {
  @Test fun `reports added removed and changed fields while ignoring unchanged fields`() {
    val before = snapshot("one", mapOf("same" to "x", "changed" to "old", "removed" to "gone"))
    val after = snapshot("two", mapOf("same" to "x", "changed" to "new", "added" to "here"))
    val changes = StudioSnapshotDiff.compare(before, after)!!
    assertEquals(listOf("added", "changed", "removed"), changes.map { it.name })
    assertEquals(StudioSnapshotFieldChange.Kind.ADDED, changes[0].kind)
    assertEquals(StudioSnapshotFieldChange.Kind.CHANGED, changes[1].kind)
    assertEquals("old", changes[1].previousValue)
    assertEquals("new", changes[1].currentValue)
    assertEquals(StudioSnapshotFieldChange.Kind.REMOVED, changes[2].kind)
  }
  @Test fun `does not compare snapshots across sessions stores or schemas`() {
    val baseline = snapshot("one", mapOf("count" to "1"))
    assertNull(StudioSnapshotDiff.compare(baseline, baseline.copy(sessionId = "other")))
    assertNull(StudioSnapshotDiff.compare(baseline, baseline.copy(storeId = "OtherStore")))
    assertNull(StudioSnapshotDiff.compare(baseline, baseline.copy(schemaVersion = 3)))
  }
  @Test fun `returns empty diff when fields are unchanged`() {
    val fields = mapOf("count" to "1")
    assertEquals(emptyList<StudioSnapshotFieldChange>(), StudioSnapshotDiff.compare(snapshot("one", fields), snapshot("two", fields)))
  }
  private fun snapshot(id: String, fields: Map<String, String>) = StudioStateSnapshot(
    sessionId = "session", snapshotId = id, storeId = "CartStore", schemaVersion = 2,
    capturedAtEpochMs = 1L, transitionIndex = null, fields = fields,
  )
}