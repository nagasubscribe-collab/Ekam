package com.ekam.mvi.inspector

import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.ToolingEventEnvelope
import com.ekam.mvi.inspector.ToolingEventSink
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Optional newline-delimited JSON stream for a local Ekam Studio process.
 *
 * The listener is bound exclusively to the loopback interface. Each client has its own bounded
 * queue and writer thread, so slow/disconnected clients cannot perform socket I/O on a store
 * observer callback or block other clients. No inbound commands are accepted.
 *
 * Call [start] before exposing [port], and [close] when the host application or debug session ends.
 */
@OptIn(EkamExperimentalApi::class)
class LoopbackToolingServer(
  private val requestedPort: Int = 0,
  private val maxQueuedEventsPerClient: Int = 256,
) : ToolingEventSink, ToolingSnapshotSink, AutoCloseable {
  private val running = AtomicBoolean(false)
  private val closed = AtomicBoolean(false)
  private val clients = ConcurrentHashMap.newKeySet<ClientConnection>()
  private val droppedEvents = AtomicLong(0L)
  @Volatile private var serverSocket: ServerSocket? = null
  @Volatile private var acceptThread: Thread? = null

  /** The actual bound port; available only after [start]. */
  val port: Int
    get() = checkNotNull(serverSocket) { "Call start() before reading port" }.localPort

  /** Number of currently connected local Studio clients. */
  val connectedClientCount: Int
    get() = clients.size

  /** Events skipped because a client's bounded queue was full. */
  val droppedClientEventCount: Long
    get() = droppedEvents.get()

  init {
    require(requestedPort in 0..65535) { "requestedPort must be between 0 and 65535" }
    require(maxQueuedEventsPerClient > 0) { "maxQueuedEventsPerClient must be positive" }
  }

  @Synchronized
  fun start(): LoopbackToolingServer {
    check(!closed.get()) { "Server is already closed" }
    check(running.compareAndSet(false, true)) { "Server has already been started" }
    try {
      val loopback = InetAddress.getLoopbackAddress()
      val socket = ServerSocket(requestedPort, 16, loopback)
      serverSocket = socket
      acceptThread = Thread({ acceptClients(socket) }, "ekam-tooling-accept").apply {
        isDaemon = true
        start()
      }
      return this
    } catch (failure: Throwable) {
      running.set(false)
      throw failure
    }
  }

  override fun publish(snapshot: ToolingStateSnapshot) {
    if (!running.get() || closed.get()) return
    val line = ToolingSnapshotJsonEncoder.encode(snapshot)
    clients.forEach { client ->
      if (client.enqueue(line)) droppedEvents.incrementAndGet()
    }
  }

  override fun publish(event: ToolingEventEnvelope) {
    if (!running.get() || closed.get()) return
    val line = ToolingEventJsonEncoder.encode(event)
    clients.forEach { client ->
      if (client.enqueue(line)) droppedEvents.incrementAndGet()
    }
  }

  private fun acceptClients(listener: ServerSocket) {
    while (running.get()) {
      try {
        val socket = listener.accept()
        if (!socket.inetAddress.isLoopbackAddress || !running.get()) {
          socket.close()
          continue
        }
        socket.tcpNoDelay = true
        val client = ClientConnection(socket, maxQueuedEventsPerClient) {
          clients.remove(it)
        }
        clients.add(client)
        client.start()
      } catch (_: Exception) {
        if (running.get()) continue
      }
    }
  }

  @Synchronized
  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    running.set(false)
    runCatching { serverSocket?.close() }
    clients.toList().forEach(ClientConnection::close)
    clients.clear()
    acceptThread?.interrupt()
    serverSocket = null
  }

  private class ClientConnection(
    private val socket: Socket,
    capacity: Int,
    private val onClosed: (ClientConnection) -> Unit,
  ) {
    private val active = AtomicBoolean(true)
    private val queue = ArrayBlockingQueue<String>(capacity)
    @Volatile private var writerThread: Thread? = null

    fun start() {
      writerThread = Thread({
        try {
          BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)).use { writer ->
            while (active.get()) {
              val event = queue.take()
              writer.write(event)
              writer.newLine()
              writer.flush()
            }
          }
        } catch (_: Exception) {
          // A client disconnect is isolated from the store and all other Studio clients.
        } finally {
          close()
        }
      }, "ekam-tooling-client").apply {
        isDaemon = true
        start()
      }
    }

    /** Returns true only when an older queued event had to be discarded. */
    fun enqueue(line: String): Boolean {
      if (!active.get()) return false
      if (queue.offer(line)) return false
      val discarded = queue.poll() != null
      val accepted = queue.offer(line)
      return discarded || !accepted
    }

    fun close() {
      if (!active.compareAndSet(true, false)) return
      writerThread?.interrupt()
      runCatching { socket.close() }
      onClosed(this)
    }
  }
}
