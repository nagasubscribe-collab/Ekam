package com.ekam.mvi.studio

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioSessionIntegrationTest {
  @Test
  fun `session receives loopback events and disconnect closes the active socket`() {
    val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    server.soTimeout = 5_000
    val accepted = CountDownLatch(1)
    val clientClosed = CountDownLatch(1)
    val frame = """{"kind":"TRANSITION_COMMITTED","storeId":"CartStore","payload":{"count":2}}"""
    val serverThread = thread(name = "studio-test-server", isDaemon = true) {
      server.accept().use { peer ->
        accepted.countDown()
        // Keep the output side open: closing it would correctly signal EOF and trigger reconnect.
        val writer = peer.getOutputStream().bufferedWriter(Charsets.UTF_8)
        writer.appendLine(frame)
        writer.flush()
        assertEquals("Client socket should close on disconnect", -1, peer.getInputStream().read())
        clientClosed.countDown()
      }
    }
    val session = StudioSession()

    try {
      session.connect(server.localPort)

      assertTrue("Studio should connect to the loopback test server", accepted.await(2, TimeUnit.SECONDS))
      awaitCondition { session.events.contains(frame) && session.isConnected }

      session.disconnect()

      assertTrue("Server should observe the client socket closing", clientClosed.await(2, TimeUnit.SECONDS))
      assertEquals("Disconnected", session.status)
    } finally {
      session.disconnect()
      server.close()
      serverThread.join(1_000)
    }
  }

  @Test
  fun `session reconnects after stream closure and manual disconnect stops the session`() {
    val server = ServerSocket(0, 2, InetAddress.getLoopbackAddress())
    server.soTimeout = 5_000
    val firstAccepted = CountDownLatch(1)
    val secondAccepted = CountDownLatch(1)
    val secondClientClosed = CountDownLatch(1)
    val frame = """{"kind":"COMMAND_STARTED","storeId":"CartStore","payload":{"name":"Checkout"}}"""
    val serverThread = thread(name = "studio-reconnect-test-server", isDaemon = true) {
      server.accept().use {
        firstAccepted.countDown()
        // Closing the first socket simulates a runtime process or transport interruption.
      }
      server.accept().use { peer ->
        secondAccepted.countDown()
        // Keep the reconnected stream open until the client explicitly disconnects.
        val writer = peer.getOutputStream().bufferedWriter(Charsets.UTF_8)
        writer.appendLine(frame)
        writer.flush()
        assertEquals("Manual disconnect should close the reconnected socket", -1, peer.getInputStream().read())
        secondClientClosed.countDown()
      }
    }
    val session = StudioSession()

    try {
      session.connect(server.localPort)

      assertTrue("Initial connection should be accepted", firstAccepted.await(2, TimeUnit.SECONDS))
      assertTrue("Session should reconnect after the first stream closes", secondAccepted.await(4, TimeUnit.SECONDS))
      awaitCondition { session.events.contains(frame) && session.isConnected }
      assertTrue("Retry count should record the reconnect", session.retryCount >= 1)

      session.disconnect()

      assertTrue("Server should observe manual disconnect", secondClientClosed.await(2, TimeUnit.SECONDS))
      assertEquals("Disconnected", session.status)
    } finally {
      session.disconnect()
      server.close()
      serverThread.join(1_000)
    }
  }

  private fun awaitCondition(timeoutMs: Long = 2_000, condition: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    while (!condition() && System.nanoTime() < deadline) {
      Thread.sleep(10)
    }
    assertTrue("Condition was not met within ${timeoutMs}ms", condition())
  }
}
