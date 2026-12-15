package com.ekam.mvi.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Slider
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
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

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
  var selectedSnapshotId by remember { mutableStateOf<String?>(null) }
  var eventQuery by remember { mutableStateOf("") }
  var kindFilter by remember { mutableStateOf("") }
  var selectedEvent by remember { mutableStateOf<String?>(null) }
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
          enabled = !session.isConnected && !session.isConnecting,
        ) { Text("Connect") }
        OutlinedButton(
          onClick = { session.disconnect() },
          enabled = session.isConnected || session.isConnecting,
        ) { Text("Disconnect") }
      }

      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          "Connection diagnostics · ${session.status} · attempts ${session.retryCount + 1}/${StudioReconnectPolicy.MAX_RETRIES + 1}",
          style = MaterialTheme.typography.labelMedium,
          color = if (session.isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        session.lastError?.let {
          Text("Last error: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        session.lastConnectedAtEpochMs?.let {
          Text("Last connected: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StudioPanel.entries.forEach { panel ->
          if (selectedPanel == panel) {
            Button(onClick = { selectedPanel = panel }) { Text(panel.label) }
          } else {
            OutlinedButton(onClick = { selectedPanel = panel }) { Text(panel.label) }
          }
        }
        if (selectedPanel != StudioPanel.State) {
          OutlinedTextField(
            value = eventQuery,
            onValueChange = { eventQuery = it },
            label = { Text("Search events") },
            placeholder = { Text("Store or payload") },
            singleLine = true,
            modifier = Modifier.width(220.dp),
          )
          OutlinedTextField(
            value = kindFilter,
            onValueChange = { kindFilter = it },
            label = { Text("Event kind") },
            placeholder = { Text("e.g. COMMAND") },
            singleLine = true,
            modifier = Modifier.width(180.dp),
          )
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(
          onClick = {
            val visible = StudioEventProjection.visibleEvents(session.events, selectedStore, selectedPanel, eventQuery, kindFilter)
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
          events = StudioEventProjection.visibleEvents(session.events, selectedStore, StudioPanel.Timeline, eventQuery, kindFilter),
          selectedEvent = selectedEvent,
          allEvents = session.events,
          onSelectEvent = { selectedEvent = it },
        )
        StudioPanel.Commands -> EventList(
          title = "Command lifecycle",
          events = StudioEventProjection.visibleEvents(session.events, selectedStore, StudioPanel.Commands, eventQuery, kindFilter),
          selectedEvent = selectedEvent,
          allEvents = session.events,
          onSelectEvent = { selectedEvent = it },
        )
        StudioPanel.State -> {
          session.snapshotRevision
          SnapshotInspector(
            snapshots = session.snapshotHistory.visible(selectedStore),
            selectedSnapshotId = selectedSnapshotId,
            onSelect = { selectedSnapshotId = it },
          )
        }
      }
    }
  }
}

@Composable
private fun EventList(
  title: String,
  events: List<String>,
  selectedEvent: String?,
  allEvents: List<String>,
  onSelectEvent: (String) -> Unit,
) {
  Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(title, style = MaterialTheme.typography.titleLarge)
      Spacer(Modifier.weight(1f))
      Text("${events.size} events", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (events.isEmpty()) {
      Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text("Waiting for events. Start the app with its opt-in Ekam tooling observer and connect to the configured loopback port.", modifier = Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else {
      Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(modifier = Modifier.weight(0.9f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          items(events) { event ->
            Card(onClick = { onSelectEvent(event) }, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (event == selectedEvent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
              Text(event, modifier = Modifier.padding(12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
          }
        }
        EventDetails(event = selectedEvent?.takeIf { it in events } ?: events.first(), allEvents = allEvents, modifier = Modifier.weight(1.1f))
      }
    }
  }
}

@Composable
private fun EventDetails(event: String, allEvents: List<String>, modifier: Modifier = Modifier) {
  val related = StudioEventDetails.relatedEvents(allEvents, event)
  Column(modifier = modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Event details", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StudioEventDetails.storeId(event)?.let { Text("Store: $it", style = MaterialTheme.typography.labelSmall) }
      StudioEventDetails.kind(event)?.let { Text("Kind: $it", style = MaterialTheme.typography.labelSmall) }
    }
    StudioEventDetails.eventId(event)?.let { Text("Event: $it", style = MaterialTheme.typography.labelSmall) }
    StudioEventDetails.correlationId(event)?.let { Text("Correlated with: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
    StudioEventDetails.transitionSummary(event)?.let { transition ->
      Text("Transition ${transition.index ?: "?"} · reducer ${transition.reducerDurationMicros?.let { "$it µs" } ?: "n/a"}", style = MaterialTheme.typography.labelMedium)
      if (transition.changedFields.isNotEmpty()) Text("Changed fields: ${transition.changedFields.joinToString()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    StudioEventDetails.commandSummary(event)?.let { command ->
      Text("Command ${command.commandType ?: "?"} · ${command.outcome ?: "?"}", style = MaterialTheme.typography.labelMedium)
      Text("Policy ${command.policy ?: "?"} · attempt ${command.attempt ?: "—"} · duration ${command.durationMillis?.let { "$it ms" } ?: "n/a"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (related.isNotEmpty()) {
      Text("Related events", style = MaterialTheme.typography.labelMedium)
      LazyColumn(modifier = Modifier.heightIn(max = 120.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(related) { item ->
          Text("${StudioEventDetails.kind(item) ?: "Event"} · ${StudioEventDetails.eventId(item) ?: "unknown id"}",
            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
    Surface(modifier = Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
      LazyColumn(modifier = Modifier.padding(12.dp)) { item { Text(StudioEventDetails.prettyJson(event), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) } }
    }
  }
}

@Composable
private fun SnapshotInspector(
  snapshots: List<StudioStateSnapshot>,
  selectedSnapshotId: String?,
  onSelect: (String?) -> Unit,
) {
  val selectedIndex = snapshots.indexOfFirst { it.snapshotId == selectedSnapshotId }.takeIf { it >= 0 } ?: snapshots.lastIndex
  val selected = snapshots.getOrNull(selectedIndex)
  val previous = snapshots.getOrNull(selectedIndex - 1)
  val diff = previous?.let { StudioSnapshotDiff.compare(it, selected!!) }
  Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text("Read-only state history", style = MaterialTheme.typography.titleLarge)
      Spacer(Modifier.weight(1f))
      Text("${snapshots.size} retained snapshots", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (selected == null) {
      Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text("No snapshots received for this store. Enable the opt-in snapshot observer in the app.", modifier = Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else {
      Text("Snapshot ${selectedIndex + 1} of ${snapshots.size}  •  ${selected.snapshotId}", style = MaterialTheme.typography.labelMedium)
      Slider(value = selectedIndex.toFloat(), onValueChange = { index -> snapshots.getOrNull(index.toInt())?.let { onSelect(it.snapshotId) } },
        valueRange = 0f..snapshots.lastIndex.coerceAtLeast(1).toFloat(), steps = (snapshots.size - 2).coerceAtLeast(0), enabled = snapshots.size > 1)
      Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Captured: ${selected.capturedAtEpochMs}")
        Text("Schema v${selected.schemaVersion}")
        selected.transitionIndex?.let { Text("Transition #$it") }
      }
      Text("Store: ${selected.storeId}  •  Session: ${selected.sessionId}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
      Divider()
      Text("Changes from previous snapshot", style = MaterialTheme.typography.titleMedium)
      when {
        selectedIndex == 0 -> Text("This is the first retained snapshot; there is no earlier snapshot to compare.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        diff == null -> Text("The previous snapshot belongs to a different session, store, or schema version and cannot be compared safely.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        diff.isEmpty() -> Text("No allowlisted fields changed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> LazyColumn(modifier = Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          items(diff, key = { it.name }) { change ->
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
              Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(change.name, fontWeight = FontWeight.SemiBold)
                  Spacer(Modifier.weight(1f))
                  Text(change.kind.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Text("Before: ${change.previousValue ?: "<absent>"}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                Text("After:  ${change.currentValue ?: "<absent>"}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
              }
            }
          }
        }
      }
      Divider()
      Text("Captured fields", style = MaterialTheme.typography.titleMedium)
      if (selected.fields.isEmpty()) {
        Text("This snapshot contains no allowlisted fields.", color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          items(selected.fields.entries.toList(), key = { it.key }) { (name, value) ->
            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
              Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(name, modifier = Modifier.weight(0.35f), fontWeight = FontWeight.SemiBold)
                Text(value, modifier = Modifier.weight(0.65f), fontFamily = FontFamily.Monospace)
              }
            }
          }
        }
      }
      Text("Historical snapshots are inspection-only. Studio does not restore or apply them to the live store.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
    }
  }
}

internal class StudioSession {
  val events = mutableStateListOf<String>()
  val snapshotHistory = StudioSnapshotHistory()
  var snapshotRevision by mutableStateOf(0)
  var status by mutableStateOf("Disconnected")
  var isConnected by mutableStateOf(false)
  var isConnecting by mutableStateOf(false)
  var retryCount by mutableStateOf(0)
  var lastError by mutableStateOf<String?>(null)
  var lastConnectedAtEpochMs by mutableStateOf<Long?>(null)

  private val generation = AtomicLong(0)
  @Volatile private var socket: Socket? = null
  @Volatile private var readerThread: Thread? = null

  fun connect(port: Int) {
    if (port !in 1..65535) {
      status = "Enter a valid port (1–65535)"
      lastError = "Port must be between 1 and 65535"
      return
    }
    stopCurrentConnection()
    events.clear()
    snapshotHistory.clear()
    snapshotRevision++
    retryCount = 0
    lastError = null
    val connectionGeneration = generation.incrementAndGet()
    val thread = Thread({
      var retries = 0
      while (generation.get() == connectionGeneration && retries <= StudioReconnectPolicy.MAX_RETRIES) {
        isConnecting = true
        status = if (retries == 0) "Connecting to 127.0.0.1:$port…" else "Reconnecting ($retries/${StudioReconnectPolicy.MAX_RETRIES})…"
        val connection = Socket()
        socket = connection
        try {
          connection.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 2_000)
          if (generation.get() != connectionGeneration) break
          isConnected = true
          isConnecting = false
          retryCount = retries
          lastConnectedAtEpochMs = System.currentTimeMillis()
          status = "Connected to loopback:$port"
          BufferedReader(InputStreamReader(connection.getInputStream(), Charsets.UTF_8)).use { reader ->
            while (generation.get() == connectionGeneration) {
              val line = reader.readLine() ?: throw IOException("Runtime closed the event stream")
              events.add(0, line)
              if (events.size > 500) events.removeAt(events.lastIndex)
              if (StudioEventProjection.frameType(line) == "snapshot" && snapshotHistory.add(line)) {
                snapshotRevision++
              }
            }
          }
          break
        } catch (failure: Exception) {
          if (generation.get() != connectionGeneration) break
          isConnected = false
          isConnecting = false
          lastError = failure.message ?: failure::class.simpleName ?: "Unknown connection failure"
          if (retries >= StudioReconnectPolicy.MAX_RETRIES) {
            status = "Connection failed after ${retries + 1} attempts"
            break
          }
          retries++
          retryCount = retries
          status = "Connection interrupted; retrying ($retries/${StudioReconnectPolicy.MAX_RETRIES})"
          try {
            Thread.sleep(StudioReconnectPolicy.delayBeforeRetry(retries))
          } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            break
          }
        } finally {
          runCatching { connection.close() }
          if (socket === connection) socket = null
          if (generation.get() == connectionGeneration) isConnected = false
        }
      }
      if (generation.get() == connectionGeneration) {
        isConnecting = false
        if (status.startsWith("Connected")) status = "Stream ended"
      }
    }, "ekam-studio-reader").apply {
      isDaemon = true
      start()
    }
    readerThread = thread
  }

  fun disconnect() {
    generation.incrementAndGet()
    stopCurrentConnection()
    status = "Disconnected"
  }

  private fun stopCurrentConnection() {
    readerThread?.interrupt()
    readerThread = null
    runCatching { socket?.close() }
    socket = null
    isConnected = false
    isConnecting = false
  }
}
