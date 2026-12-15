package com.ekam.mvi.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioEventDetailsTest {
  @Test fun `formats valid event frames as readable indented JSON`() {
    val frame = """{"storeId":"CartStore","kind":"TRANSITION_COMMITTED","payload":{"changed":["count"]}}"""
    val formatted = StudioEventDetails.prettyJson(frame)
    assertTrue(formatted.contains("\n"))
    assertTrue(formatted.contains("\"CartStore\""))
    assertTrue(formatted.contains("\"changed\""))
    assertEquals("CartStore", StudioEventDetails.storeId(frame))
    assertEquals("TRANSITION_COMMITTED", StudioEventDetails.kind(frame))
  }
  @Test fun `preserves malformed frames for diagnosis`() {
    val malformed = """{"storeId":"""
    assertEquals(malformed, StudioEventDetails.prettyJson(malformed))
  }
}