package com.ekam.mvi.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

fun main() = application {
  Window(
    onCloseRequest = ::exitApplication,
    title = "Ekam Studio",
  ) {
    MaterialTheme(colorScheme = darkColorScheme()) {
      StudioApp()
    }
  }
}

internal enum class StudioPanel(val label: String) {
  Timeline("Event timeline"),
  Commands("Command monitor"),
  State("State inspector"),
}

@Composable
private fun StudioApp() {
  val session = remember { StudioSession() }
  var portText by remember { mutableStateOf("8765") }
  var selectedStore by remember { mutableStateOf<String?>(null) }
  var selectedPanel by remember { mutableStateOf(StudioPanel.Timeline) }
  val stores = StudioEventProjection.stores(session.events)

  DisposableEffect(session) {
    onDispose { session.disconnect() }
  }

  Row(
    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
  ) {
    Column(
      modifier = Modifier.width(248.dp).fillMaxHeight().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text("EKAM", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
      Text("Studio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
      Text("Store explorer", style = MaterialTheme.typography.titleMedium)
      if (stores.isEmpty()) {
        Text("No stores observed yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        OutlinedButton(
          onClick = { selectedStore = null },
          modifier = Modifier.fillMaxWidth(),
        ) { Text("All stores") }
        stores.forEach { store ->
          OutlinedButton(
            onClick = { selectedStore = store },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = if (selectedStore == store) "• $store" else store,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
      Spacer(Modifier.weight(1f))
      Divider()
      Text("Local session", style = MaterialTheme.typography.labelLarge)
      Text(session.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    Divider(modifier = Modifier.fillMaxHeight().width(1.dp))

    Column(
      modifier = Modifier.weight(1f).fillMaxHeight().padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Developer tooling", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
          Text("Live runtime session", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        OutlinedTextField(
          value = portText,
          onValueChange = { portText = it.filter(Char::isDigit).take(5) },
          label = { Text("Loopback port") },
          singleLine = true,
          modifier = Modifier.width(150.dp),
        )
        Button(
          onClick = { session.connect(portText.toIntOrNull() ?: -1) },
          enabled = !session.isConnected,
        ) { Text("Connect") }
        OutlinedButton(
          onClick = { session.disconnect() },
          enabled = session.isConnected || session.status.startsWith("Connecting"),
        ) { Text("Disconnect") }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StudioPanel.entries.forEach { panel ->
          if (selectedPanel == panel) {
            Button(onClick = { selectedPanel = panel }) { Text(panel.label) }
          } else {
            OutlinedButton(onClick = { selectedPanel = panel }) { Text(panel.label) }
          }
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(
          onClick = {
            val visible = StudioEventProjection.visibleEvents(session.events, selectedStore, selectedPanel)
            if (visible.isNotEmpty()) {
              Toolkit.getDefaultToolkit().systemClipboard.setContents(
                StringSelection(visible.joinToString("\n")),
                null,
              )
              session.status = "Copied ${visible.size} events"
            }
          },
          enabled = session.events.isNotEmpty(),
        ) { Text("Copy events") }
      }

      when (selectedPanel) {
        StudioPanel.Timeline -> EventList(
          title = "Event timeline",
          events = StudioEventProjection.visibleEvents(session.events, selectedStore, StudioPanel.Timeline),
        )
        StudioPanel.Commands -> EventList(
          title = "Command lifecycle",
          events = StudioEventProjection.visibleEvents(session.events, selectedStore, StudioPanel.Commands),
        )
        StudioPanel.State -> EventList(
          title = "State snapshots",
          events = StudioEventProjection.visibleEvents(session.events, selectedStore, StudioPanel.State),
        )
      }
    }
  }
}

@Composable
private fun EventList(title: String, events: List<String>) {
  Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(title, style = MaterialTheme.typography.titleLarge)
      Spacer(Modifier.weight(1f))
      Text("${events.size} events", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (events.isEmpty()) {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
      ) {
        Text(
          "Waiting for events. Start the app with its opt-in Ekam tooling observer and connect to the configured loopback port.",
          modifier = Modifier.padding(20.dp),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(events) { event ->
          Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
          ) {
            Text(
              event,
              modifier = Modifier.padding(12.dp),
              fontFamily = FontFamily.Monospace,
              style = MaterialTheme.typography.bodySmall,
              maxLines = 4,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun StateInspectorPlaceholder() {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
  ) {
    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Snapshot bridge not connected", style = MaterialTheme.typography.titleMedium)
      Text(
        "The v1 event stream intentionally carries bounded summaries, not arbitrary state objects. Structured snapshots and read-only time-travel queries will be added through an explicit snapshot adapter; this panel does not reconstruct state from event summaries.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

private class StudioSession {
  val events = mutableStateListOf<String>()
  var status by mutableStateOf("Disconnected")
  var isConnected by mutableStateOf(false)
  @Volatile private var socket: Socket? = null
  @Volatile private var readerThread: Thread? = null

  fun connect(port: Int) {
    if (port !in 1..65535) {
      status = "Enter a valid port (1–65535)"
      return
    }
    disconnect()
    events.clear()
    status = "Connecting to 127.0.0.1:$port…"
    val thread = Thread({
      val connection = Socket()
      socket = connection
      try {
        connection.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2_000)
        isConnected = true
        status = "Connected to loopback:$port"
        BufferedReader(InputStreamReader(connection.getInputStream(), Charsets.UTF_8)).use { reader ->
          while (!Thread.currentThread().isInterrupted) {
            val line = reader.readLine() ?: break
            events.add(0, line)
            if (events.size > 500) events.removeAt(events.lastIndex)
          }
        }
        if (socket === connection) status = "Studio stream closed"
      } catch (failure: Exception) {
        if (socket === connection) status = "Connection error: ${failure.message ?: failure::class.simpleName}"
      } finally {
        runCatching { connection.close() }
        if (socket === connection) socket = null
        isConnected = false
      }
    }, "ekam-studio-reader").apply {
      isDaemon = true
      start()
    }
    readerThread = thread
  }

  fun disconnect() {
    readerThread?.interrupt()
    readerThread = null
    runCatching { socket?.close() }
    socket = null
    isConnected = false
    status = "Disconnected"
  }
}
