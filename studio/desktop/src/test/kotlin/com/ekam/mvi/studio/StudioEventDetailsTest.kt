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
  @Test
  fun `relates intent transition and command events by explicit correlation ids`() {
    val intent = """{"eventId":"intent-1","kind":"INTENT_RECEIVED"}"""
    val transition = """{"eventId":"transition-1","correlationId":"intent-1","kind":"TRANSITION_COMMITTED"}"""
    val commandScheduled = """{"eventId":"command-1","correlationId":"transition-1","kind":"COMMAND_SCHEDULED"}"""
    val commandStarted = """{"eventId":"command-2","correlationId":"transition-1","kind":"COMMAND_STARTED"}"""
    val events = listOf(intent, transition, commandScheduled, commandStarted)
    assertEquals(listOf(intent, commandScheduled, commandStarted), StudioEventDetails.relatedEvents(events, transition))
    assertEquals(listOf(transition, commandStarted), StudioEventDetails.relatedEvents(events, commandScheduled))
  }

}