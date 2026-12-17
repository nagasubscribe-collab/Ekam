package com.ekam.mvi.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class StudioEventProjectionTest {
  @Test
  fun `store explorer returns unique sorted store identifiers`() {
    val events = listOf(
      """{"storeId":"CartStore","kind":"TRANSITION_COMMITTED"}""",
      """{"storeId":"SearchStore","kind":"INTENT_RECEIVED"}""",
      """{"storeId":"CartStore","kind":"COMMAND_STARTED"}""",
    )

    assertEquals(listOf("CartStore", "SearchStore"), StudioEventProjection.stores(events))
  }

  @Test
  fun `command monitor filters to command lifecycle events and selected store`() {
    val events = listOf(
      """{"storeId":"CartStore","kind":"COMMAND_STARTED"}""",
      """{"storeId":"SearchStore","kind":"COMMAND_COMPLETED"}""",
      """{"storeId":"CartStore","kind":"TRANSITION_COMMITTED"}""",
    )

    assertEquals(
      listOf(events.first()),
      StudioEventProjection.visibleEvents(events, "CartStore", StudioPanel.Commands),
    )
  }

  @Test
  fun `timeline search is case insensitive and combines with store and panel filters`() {
    val events = listOf(
      """{"storeId":"CartStore","kind":"COMMAND_STARTED","payload":{"name":"Checkout"}}""",
      """{"storeId":"CartStore","kind":"TRANSITION_COMMITTED","payload":{"name":"CartUpdated"}}""",
      """{"storeId":"SearchStore","kind":"COMMAND_STARTED","payload":{"name":"Search"}}""",
    )

    assertEquals(
      listOf(events.first()),
      StudioEventProjection.visibleEvents(events, "CartStore", StudioPanel.Commands, "checkout"),
    )
    assertEquals(
      listOf(events[2]),
      StudioEventProjection.visibleEvents(events, null, StudioPanel.Commands, "SEARCHSTORE"),
    )
    assertEquals(
      events,
      StudioEventProjection.visibleEvents(events, null, StudioPanel.Timeline, "  "),
    )
  }

  @Test
  fun `state panel selects snapshot frames only`() {
    val frames = listOf(
      """{"frameType":"event","storeId":"CartStore","kind":"TRANSITION_COMMITTED"}""",
      """{"frameType":"snapshot","storeId":"CartStore","schemaVersion":1}""",
      """{"frameType":"snapshot","storeId":"SearchStore","schemaVersion":1}""",
    )
    assertEquals(
      listOf(frames[1]),
      StudioEventProjection.visibleEvents(frames, "CartStore", StudioPanel.State),
    )
  }
  @Test
  fun `event kind filter is case insensitive and combines with text and store filters`() {
    val events = listOf(
      """{"storeId":"CartStore","kind":"COMMAND_STARTED","payload":{"name":"Checkout"}}""",
      """{"storeId":"CartStore","kind":"COMMAND_COMPLETED","payload":{"name":"Checkout"}}""",
      """{"storeId":"SearchStore","kind":"COMMAND_STARTED","payload":{"name":"Search"}}""",
      """{"storeId":"CartStore","kind":"TRANSITION_COMMITTED","payload":{"name":"Checkout"}}""",
    )

    assertEquals(
      listOf(events.first()),
      StudioEventProjection.visibleEvents(events, "CartStore", StudioPanel.Timeline, "checkout", "started"),
    )
    assertEquals(
      listOf(events[0], events[1], events[2]),
      StudioEventProjection.visibleEvents(events, null, StudioPanel.Commands, "", "command"),
    )
    assertEquals(
      emptyList<String>(),
      StudioEventProjection.visibleEvents(events, "SearchStore", StudioPanel.Commands, "", "transition"),
    )
  }

}
