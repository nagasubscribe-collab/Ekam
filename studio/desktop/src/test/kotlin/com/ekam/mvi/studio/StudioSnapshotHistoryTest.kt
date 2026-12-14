package com.ekam.mvi.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioSnapshotHistoryTest {
  @Test fun `parses snapshots and preserves arrival order`() {
    val history = StudioSnapshotHistory()
    assertTrue(history.add(frame("s1", "Cart", 10, """{"count":"1"}""")))
    assertTrue(history.add(frame("s2", "Cart", 20, """{"count":"2"}""")))
    assertEquals(listOf("s1", "s2"), history.visible(null).map { it.snapshotId })
    assertEquals("2", history.visible("Cart").last().fields["count"])
  }

  @Test fun `filters history by store`() {
    val history = StudioSnapshotHistory()
    history.add(frame("cart", "Cart", 1))
    history.add(frame("search", "Search", 2))
    assertEquals(listOf("cart"), history.visible("Cart").map { it.snapshotId })
  }

  @Test fun `rejects malformed event duplicate and oversized frames`() {
    val history = StudioSnapshotHistory(maxFrameCharacters = 400)
    assertFalse(history.add("not-json"))
    assertFalse(history.add("""{"frameType":"event"}"""))
    assertTrue(history.add(frame("same", "Cart", 1)))
    assertFalse(history.add(frame("same", "Cart", 2)))
    assertFalse(history.add(frame("large", "Cart", 3, """{"x":"${"x".repeat(500)}"}""")))
    assertEquals(1, history.visible(null).size)
  }

  @Test fun `evicts oldest snapshots at configured count bound`() {
    val history = StudioSnapshotHistory(maxSnapshots = 2)
    history.add(frame("one", "Cart", 1))
    history.add(frame("two", "Cart", 2))
    history.add(frame("three", "Cart", 3))
    assertEquals(listOf("two", "three"), history.visible(null).map { it.snapshotId })
  }

  @Test fun `enforces retained character budget`() {
    val history = StudioSnapshotHistory(maxRetainedCharacters = 90)
    history.add(frame("one", "Cart", 1))
    history.add(frame("two", "Cart", 2))
    assertTrue(history.visible(null).size <= 1)
  }

  @Test fun `clear removes history and permits new session identifier reuse`() {
    val history = StudioSnapshotHistory()
    history.add(frame("same", "Cart", 1))
    history.clear()
    assertTrue(history.visible(null).isEmpty())
    assertTrue(history.add(frame("same", "Cart", 2)))
  }

  private fun frame(id: String, store: String, timestamp: Long, fields: String = """{"value":"ok"}""") =
    """{"frameType":"snapshot","protocolVersion":1,"sessionId":"session","snapshotId":"$id","storeId":"$store","schemaVersion":2,"capturedAtEpochMs":$timestamp,"transitionIndex":null,"fields":$fields}"""
}
