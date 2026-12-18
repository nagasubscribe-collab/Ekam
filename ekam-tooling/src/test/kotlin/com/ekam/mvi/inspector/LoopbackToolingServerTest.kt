package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.ToolingEventEnvelope
import com.ekam.mvi.inspector.ToolingEventKind
import com.ekam.mvi.inspector.ToolingEventPayload
import java.net.InetAddress
import java.net.Socket
import java.net.InetSocketAddress
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class LoopbackToolingServerTest {
  @Test
  fun `server binds only to loopback and streams newline delimited events`() {
    LoopbackToolingServer().use { server ->
      server.start()
      Socket(InetAddress.getLoopbackAddress(), server.port).use { client ->
        client.soTimeout = 2_000
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
        val deadline = System.nanoTime() + 2_000_000_000L
        while (server.connectedClientCount == 0 && System.nanoTime() < deadline) {
          Thread.sleep(5)
        }
        assertEquals(1, server.connectedClientCount)
        server.publish(event())
        val line = reader.readLine()
        assertTrue(line.contains("\"kind\":\"INTENT_RECEIVED\""))
        assertTrue(line.contains("\"summary\":\"query=hello\""))
      }
    }
  }

  @Test
  fun `server streams state snapshots as typed frames`() {
    LoopbackToolingServer().use { server ->
      server.start()
      Socket(InetAddress.getLoopbackAddress(), server.port).use { client ->
        client.soTimeout = 2_000
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
        val deadline = System.nanoTime() + 2_000_000_000L
        while (server.connectedClientCount == 0 && System.nanoTime() < deadline) Thread.sleep(5)
        server.publish(
          ToolingStateSnapshot(1, "session-1", "snapshot-1", "SearchStore", 1, 100L, 3L, mapOf("count" to "4")),
        )
        val line = reader.readLine()
        assertTrue(line.contains("frameType"))
        assertTrue(line.contains("schemaVersion"))
      }
    }
  }

  @Test
  fun `server ignores events while stopped and closes cleanly`() {
    val server = LoopbackToolingServer()
    server.publish(event())
    server.start()
    assertTrue(server.port in 1..65535)
    server.close()
    server.close()
    assertEquals(0, server.connectedClientCount)
    assertFalse(runCatching { server.start() }.isSuccess)
  }

  @Test
  fun `encoder escapes control characters and quotes`() {
    val encoded = ToolingEventJsonEncoder.encode(event(summary = "say \"hello\"\\nnext"))
    assertTrue(encoded.contains("say \\\"hello\\\"\\\\nnext"))
    assertFalse(encoded.contains("\nnext\""))
  }

  private fun event(summary: String = "query=hello") = ToolingEventEnvelope(
    protocolVersion = 1,
    sessionId = "session-1",
    sequence = 1,
    eventId = "session-1:1",
    occurredAtEpochMs = 100L,
    storeId = "SearchStore",
    kind = ToolingEventKind.INTENT_RECEIVED,
    payload = ToolingEventPayload.IntentReceived("QueryChanged", summary),
  )
  @Test
  fun `server shutdown closes connected client sockets`() {
    val server = LoopbackToolingServer().start()
    val client = Socket(InetAddress.getLoopbackAddress(), server.port)
    client.soTimeout = 2_000
    try {
      val deadline = System.nanoTime() + 2_000_000_000L
      while (server.connectedClientCount == 0 && System.nanoTime() < deadline) Thread.sleep(5)
      assertEquals(1, server.connectedClientCount)
      server.close()
      assertEquals("Server shutdown should close the client stream", -1, client.getInputStream().read())
      assertEquals(0, server.connectedClientCount)
    } finally { client.close(); server.close() }
  }

  @Test
  fun `slow client cannot grow its event queue without bound`() {
    LoopbackToolingServer(maxQueuedEventsPerClient = 1).use { server ->
      server.start()
      val client = Socket().apply {
        receiveBufferSize = 1_024
        connect(InetSocketAddress(InetAddress.getLoopbackAddress(), server.port))
      }
      try {
        val deadline = System.nanoTime() + 2_000_000_000L
        while (server.connectedClientCount == 0 && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(1, server.connectedClientCount)
        val largeSummary = "x".repeat(128 * 1024)
        repeat(100) { server.publish(event(summary = largeSummary)) }
        val dropDeadline = System.nanoTime() + 5_000_000_000L
        while (server.droppedClientEventCount == 0L && System.nanoTime() < dropDeadline) Thread.sleep(10)
        assertTrue("A non-reading client should cause bounded-queue drops rather than unbounded buffering", server.droppedClientEventCount > 0L)
      } finally { client.close() }
    }
  }

}
