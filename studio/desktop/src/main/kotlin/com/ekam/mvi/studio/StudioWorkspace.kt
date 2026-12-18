package com.ekam.mvi.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

private val StudioBackground = Color(0xFF0B0D12)
private val StudioSidebar = Color(0xFF10131A)
private val StudioPanelSurface = Color(0xFF171B24)
private val StudioPanelRaised = Color(0xFF1D2230)
private val StudioBorder = Color(0xFF2B3140)
private val StudioText = Color(0xFFE7E9F1)
private val StudioMuted = Color(0xFF9AA3B5)
private val StudioAccent = Color(0xFFAA9BFF)
private val StudioGreen = Color(0xFF65D6A2)
private val StudioRed = Color(0xFFFF7F86)

internal fun studioColorScheme() = darkColorScheme(
  primary = StudioAccent,
  onPrimary = Color(0xFF17112F),
  primaryContainer = Color(0xFF302A50),
  onPrimaryContainer = Color(0xFFE8E1FF),
  secondary = Color(0xFF9DB9FF),
  background = StudioBackground,
  onBackground = StudioText,
  surface = StudioPanelSurface,
  onSurface = StudioText,
  surfaceVariant = StudioPanelRaised,
  onSurfaceVariant = StudioMuted,
  outline = StudioBorder,
  error = StudioRed,
  onError = Color(0xFF2B1014),
)

@Composable
internal fun StudioWorkspace(session: StudioSession) {
  var portText by remember { mutableStateOf("8765") }
  var selectedStore by remember { mutableStateOf<String?>(null) }
  var selectedPanel by remember { mutableStateOf(StudioPanel.Timeline) }
  var selectedSnapshotId by remember { mutableStateOf<String?>(null) }
  var eventQuery by remember { mutableStateOf("") }
  var kindFilter by remember { mutableStateOf("") }
  var selectedEvent by remember { mutableStateOf<String?>(null) }
  val stores = StudioEventProjection.stores(session.events)
  val visibleEvents = StudioEventProjection.visibleEvents(
    session.events, selectedStore, selectedPanel, eventQuery, kindFilter,
  )

  Row(Modifier.fillMaxSize().background(StudioBackground)) {
    Column(
      Modifier.width(252.dp).fillMaxHeight().background(StudioSidebar).padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.width(36.dp).height(36.dp).background(StudioAccent, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
          Text("E", color = Color(0xFF17112F), fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
          Text("EKAM", style = MaterialTheme.typography.labelLarge, color = StudioAccent, fontWeight = FontWeight.Bold)
          Text("STUDIO", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp), color = StudioMuted)
        }
      }
      Divider(color = StudioBorder)
      Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        SectionEyebrow("WORKSPACE")
        SidebarItem("◫", "Overview", selectedPanel == StudioPanel.Timeline) { selectedPanel = StudioPanel.Timeline }
        SidebarItem("≋", "Event timeline", selectedPanel == StudioPanel.Timeline) { selectedPanel = StudioPanel.Timeline }
        SidebarItem("⌘", "Command monitor", selectedPanel == StudioPanel.Commands) { selectedPanel = StudioPanel.Commands }
        SidebarItem("◇", "State inspector", selectedPanel == StudioPanel.State) { selectedPanel = StudioPanel.State }
      }
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          SectionEyebrow("STORE EXPLORER")
          Spacer(Modifier.weight(1f))
          Text(stores.size.toString(), color = StudioMuted, style = MaterialTheme.typography.labelSmall)
        }
        if (stores.isEmpty()) {
          Text("Stores will appear here when an observed app connects.", color = StudioMuted, style = MaterialTheme.typography.bodySmall)
        } else {
          SidebarItem("▦", "All stores", selectedStore == null) { selectedStore = null }
          stores.forEach { store ->
            SidebarItem("▣", store, selectedStore == store) { selectedStore = store }
          }
        }
      }
      Divider(color = StudioBorder)
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionEyebrow("LOCAL SESSION")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          StatusDot(session.isConnected)
          Text(if (session.isConnected) "Connected" else if (session.isConnecting) "Connecting" else "Disconnected",
            color = if (session.isConnected) StudioGreen else StudioMuted, style = MaterialTheme.typography.labelMedium)
        }
        Text("127.0.0.1:$portText", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
      }
    }

    Column(Modifier.weight(1f).fillMaxHeight()) {
      Row(
        Modifier.fillMaxWidth().height(68.dp).background(StudioSidebar).padding(horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text("Developer tools  /  Runtime", color = StudioMuted, style = MaterialTheme.typography.labelSmall)
          Text("Live runtime session", color = StudioText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        StatusPill(session.isConnected, session.status)
      }
      Divider(color = StudioBorder)
      Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        ConnectionPanel(session, portText, { portText = it }, { session.connect(portText.toIntOrNull() ?: -1) }, { session.disconnect() })
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
              when (selectedPanel) {
                StudioPanel.Timeline -> "Event timeline"
                StudioPanel.Commands -> "Command monitor"
                StudioPanel.State -> "State inspector"
              },
              style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
            )
            Text(
              when (selectedPanel) {
                StudioPanel.Timeline -> "Inspect runtime events as your app runs."
                StudioPanel.Commands -> "Follow command execution, outcomes, and timing."
                StudioPanel.State -> "Explore retained, read-only state snapshots."
              },
              color = StudioMuted, style = MaterialTheme.typography.bodySmall,
            )
          }
          if (selectedPanel != StudioPanel.State) {
            OutlinedButton(
              onClick = {
                if (visibleEvents.isNotEmpty()) {
                  Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(visibleEvents.joinToString("\n")), null)
                  session.status = "Copied ${visibleEvents.size} events"
                }
              },
              enabled = visibleEvents.isNotEmpty(),
            ) { Text("Copy events") }
          }
        }
        if (selectedPanel != StudioPanel.State) {
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
              value = eventQuery, onValueChange = { eventQuery = it },
              modifier = Modifier.weight(1f), singleLine = true,
              label = { Text("Search events") }, placeholder = { Text("Search store, event, or payload") },
            )
            OutlinedTextField(
              value = kindFilter, onValueChange = { kindFilter = it },
              modifier = Modifier.width(210.dp), singleLine = true,
              label = { Text("Event kind") }, placeholder = { Text("e.g. COMMAND") },
            )
          }
        }
        when (selectedPanel) {
          StudioPanel.Timeline, StudioPanel.Commands -> EventWorkspace(
            events = visibleEvents, allEvents = session.events, selectedEvent = selectedEvent,
            onSelectEvent = { selectedEvent = it },
            emptyTitle = if (selectedPanel == StudioPanel.Timeline) "Waiting for runtime events" else "No command activity yet",
            emptyDescription = "Start your app with the opt-in Ekam tooling observer, then connect to this session. Events will appear here automatically.",
          )
          StudioPanel.State -> {
            session.snapshotRevision
            SnapshotWorkspace(session.snapshotHistory.visible(selectedStore), selectedSnapshotId) { selectedSnapshotId = it }
          }
        }
      }
    }
  }
}

@Composable
private fun ConnectionPanel(session: StudioSession, port: String, onPortChange: (String) -> Unit, onConnect: () -> Unit, onDisconnect: () -> Unit) {
  Card(
    colors = CardDefaults.cardColors(containerColor = StudioPanelSurface),
    shape = RoundedCornerShape(16.dp),
    modifier = Modifier.fillMaxWidth().border(1.dp, StudioBorder, RoundedCornerShape(16.dp)),
  ) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          StatusDot(session.isConnected)
          Text(if (session.isConnected) "Runtime connected" else if (session.isConnecting) "Connecting to runtime" else "Runtime disconnected",
            fontWeight = FontWeight.SemiBold, color = StudioText)
        }
        Text(session.lastError?.let { "Last error: $it" } ?: session.status, color = if (session.lastError != null) StudioRed else StudioMuted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Local loopback connection", color = StudioMuted, style = MaterialTheme.typography.labelSmall)
      }
      OutlinedTextField(value = port, onValueChange = onPortChange, label = { Text("Port") }, singleLine = true, modifier = Modifier.width(116.dp))
      Button(onClick = onConnect, enabled = !session.isConnected && !session.isConnecting && port.isNotBlank()) { Text("Connect") }
      OutlinedButton(onClick = onDisconnect, enabled = session.isConnected || session.isConnecting) { Text("Disconnect") }
    }
  }
}

@Composable
private fun EventWorkspace(events: List<String>, allEvents: List<String>, selectedEvent: String?, onSelectEvent: (String) -> Unit, emptyTitle: String, emptyDescription: String) {
  Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Card(
      Modifier.weight(1.1f).fillMaxHeight().border(1.dp, StudioBorder, RoundedCornerShape(14.dp)),
      colors = CardDefaults.cardColors(containerColor = StudioPanelSurface), shape = RoundedCornerShape(14.dp),
    ) {
      Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text("ACTIVITY", color = StudioMuted, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp), fontWeight = FontWeight.Bold)
          Spacer(Modifier.weight(1f))
          Text("${events.size} events", color = StudioMuted, style = MaterialTheme.typography.labelSmall)
        }
        Divider(color = StudioBorder)
        if (events.isEmpty()) {
          EmptyState(emptyTitle, emptyDescription, Modifier.weight(1f).fillMaxWidth())
        } else {
          LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            itemsIndexed(events, key = { index, _ -> index }) { _, event ->
              val active = event == selectedEvent
              Column(
                Modifier.fillMaxWidth().background(if (active) Color(0xFF302A50) else StudioPanelRaised, RoundedCornerShape(10.dp))
                  .border(1.dp, if (active) StudioAccent.copy(alpha = 0.55f) else StudioBorder, RoundedCornerShape(10.dp))
                  .clickable { onSelectEvent(event) }.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(StudioEventDetails.kind(event) ?: "EVENT", color = StudioAccent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                  Spacer(Modifier.weight(1f))
                  Text(StudioEventDetails.eventId(event) ?: "—", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                }
                Text(event, color = StudioText, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
              }
            }
          }
        }
      }
    }
    Card(
      Modifier.weight(0.9f).fillMaxHeight().border(1.dp, StudioBorder, RoundedCornerShape(14.dp)),
      colors = CardDefaults.cardColors(containerColor = StudioPanelSurface), shape = RoundedCornerShape(14.dp),
    ) {
      if (events.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("EVENT DETAILS", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
          Text("Nothing selected", color = StudioText, style = MaterialTheme.typography.titleMedium)
          Text("Select an event to inspect its metadata, transition summary, and payload.", color = StudioMuted, style = MaterialTheme.typography.bodySmall)
        }
      } else {
        EventDetailContent(selectedEvent?.takeIf { it in events } ?: events.first(), allEvents)
      }
    }
  }
}

@Composable
private fun EventDetailContent(event: String, allEvents: List<String>) {
  val related = StudioEventDetails.relatedEvents(allEvents, event)
  Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
    Text("EVENT DETAILS", color = StudioMuted, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp), fontWeight = FontWeight.Bold)
    Text(StudioEventDetails.kind(event) ?: "Runtime event", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      StudioEventDetails.storeId(event)?.let { MetadataChip("Store", it) }
      StudioEventDetails.kind(event)?.let { MetadataChip("Kind", it) }
    }
    StudioEventDetails.eventId(event)?.let { MetadataLine("Event ID", it) }
    StudioEventDetails.correlationId(event)?.let { MetadataLine("Correlation", it) }
    StudioEventDetails.transitionSummary(event)?.let { transition ->
      Text("TRANSITION", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
      Text("Index ${transition.index ?: "—"}   ·   Reducer ${transition.reducerDurationMicros?.let { "$it µs" } ?: "n/a"}", style = MaterialTheme.typography.bodySmall)
      if (transition.changedFields.isNotEmpty()) Text("Changed: ${transition.changedFields.joinToString()}", color = StudioMuted, style = MaterialTheme.typography.bodySmall)
    }
    StudioEventDetails.commandSummary(event)?.let { command ->
      Text("COMMAND", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
      Text("${command.commandType ?: "Unknown"}  ·  ${command.outcome ?: "Pending"}", style = MaterialTheme.typography.bodySmall)
      Text("Policy ${command.policy ?: "—"}  ·  attempt ${command.attempt ?: "—"}  ·  ${command.durationMillis?.let { "$it ms" } ?: "n/a"}", color = StudioMuted, style = MaterialTheme.typography.bodySmall)
    }
    if (related.isNotEmpty()) {
      Text("RELATED EVENTS", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
      related.take(5).forEach { Text("${StudioEventDetails.kind(it) ?: "Event"}  ·  ${StudioEventDetails.eventId(it) ?: "unknown"}", color = StudioMuted, style = MaterialTheme.typography.bodySmall) }
    }
    Divider(color = StudioBorder)
    Text("PAYLOAD", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    Surface(Modifier.weight(1f).fillMaxWidth(), color = Color(0xFF10141C), shape = RoundedCornerShape(10.dp)) {
      LazyColumn(Modifier.padding(12.dp)) { item { Text(StudioEventDetails.prettyJson(event), fontFamily = FontFamily.Monospace, color = Color(0xFFC8D4E8), style = MaterialTheme.typography.bodySmall) } }
    }
  }
}

@Composable
private fun SnapshotWorkspace(snapshots: List<StudioStateSnapshot>, selectedSnapshotId: String?, onSelect: (String?) -> Unit) {
  val selectedIndex = snapshots.indexOfFirst { it.snapshotId == selectedSnapshotId }.takeIf { it >= 0 } ?: snapshots.lastIndex
  val selected = snapshots.getOrNull(selectedIndex)
  val previous = snapshots.getOrNull(selectedIndex - 1)
  val diff = if (selected != null && previous != null) StudioSnapshotDiff.compare(previous, selected) else null
  if (selected == null) {
    Card(Modifier.fillMaxSize().border(1.dp, StudioBorder, RoundedCornerShape(14.dp)), colors = CardDefaults.cardColors(containerColor = StudioPanelSurface), shape = RoundedCornerShape(14.dp)) {
      EmptyState("No state snapshots yet", "Enable the opt-in snapshot observer in your app and connect to the local runtime. Captured snapshots will be available here.", Modifier.fillMaxSize())
    }
  } else {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCard("RETAINED", snapshots.size.toString(), Modifier.weight(1f))
        MetricCard("CURRENT INDEX", "${selectedIndex + 1} / ${snapshots.size}", Modifier.weight(1f))
        MetricCard("SCHEMA", "v${selected.schemaVersion}", Modifier.weight(1f))
      }
      Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.weight(1f).fillMaxHeight(), colors = CardDefaults.cardColors(containerColor = StudioPanelSurface), shape = RoundedCornerShape(14.dp)) {
          Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("SNAPSHOT HISTORY", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            Text("Snapshot ${selectedIndex + 1} of ${snapshots.size}", fontWeight = FontWeight.SemiBold)
            if (snapshots.size > 1) {
              snapshots.forEachIndexed { index, snapshot ->
                SidebarItem("◷", "Snapshot ${index + 1}  ·  ${snapshot.capturedAtEpochMs}", index == selectedIndex) { onSelect(snapshot.snapshotId) }
              }
            }
            Divider(color = StudioBorder)
            MetadataLine("Snapshot ID", selected.snapshotId)
            MetadataLine("Store", selected.storeId)
            MetadataLine("Session", selected.sessionId)
            MetadataLine("Captured", selected.capturedAtEpochMs.toString())
            selected.transitionIndex?.let { MetadataLine("Transition", it.toString()) }
          }
        }
        Card(Modifier.weight(1.5f).fillMaxHeight(), colors = CardDefaults.cardColors(containerColor = StudioPanelSurface), shape = RoundedCornerShape(14.dp)) {
          Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("CHANGES FROM PREVIOUS SNAPSHOT", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            when {
              selectedIndex == 0 -> Text("This is the first retained snapshot.", color = StudioMuted)
              diff == null -> Text("The previous snapshot cannot be compared safely.", color = StudioMuted)
              diff.isEmpty() -> Text("No allowlisted fields changed.", color = StudioMuted)
              else -> LazyColumn(Modifier.heightIn(max = 230.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(diff, key = { it.name }) { change ->
                  Surface(color = StudioPanelRaised, shape = RoundedCornerShape(9.dp)) {
                    Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                      Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(change.name, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Text(change.kind.name, color = StudioAccent, style = MaterialTheme.typography.labelSmall)
                      }
                      Text("Before  ${change.previousValue ?: "<absent>"}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = StudioMuted)
                      Text("After    ${change.currentValue ?: "<absent>"}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                  }
                }
              }
            }
            Divider(color = StudioBorder)
            Text("CAPTURED FIELDS", color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            if (selected.fields.isEmpty()) Text("No allowlisted fields in this snapshot.", color = StudioMuted)
            else LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              items(selected.fields.entries.toList(), key = { it.key }) { (name, value) ->
                Row(Modifier.fillMaxWidth().background(StudioPanelRaised, RoundedCornerShape(8.dp)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                  Text(name, Modifier.weight(0.35f), fontWeight = FontWeight.SemiBold)
                  Text(value, Modifier.weight(0.65f), fontFamily = FontFamily.Monospace, color = StudioMuted)
                }
              }
            }
            Text("Inspection only · snapshots are never restored to the live store.", color = StudioMuted, style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    }
  }
}

@Composable
private fun SidebarItem(glyph: String, label: String, selected: Boolean, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().background(if (selected) Color(0xFF292541) else Color.Transparent, RoundedCornerShape(9.dp))
      .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Text(glyph, color = if (selected) StudioAccent else StudioMuted, style = MaterialTheme.typography.titleMedium)
    Text(label, color = if (selected) StudioText else StudioMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
  }
}

@Composable
private fun SectionEyebrow(label: String) {
  Text(label, color = StudioMuted, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.15.sp), fontWeight = FontWeight.Bold)
}

@Composable
private fun StatusDot(connected: Boolean) {
  Box(Modifier.width(8.dp).height(8.dp).background(if (connected) StudioGreen else StudioMuted, CircleShape))
}

@Composable
private fun StatusPill(connected: Boolean, status: String) {
  Row(Modifier.background(if (connected) Color(0xFF17362D) else StudioPanelRaised, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    StatusDot(connected)
    Text(if (connected) "CONNECTED" else status.uppercase().take(24), color = if (connected) StudioGreen else StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
  }
}

@Composable
private fun MetadataChip(label: String, value: String) {
  Surface(color = StudioPanelRaised, shape = RoundedCornerShape(7.dp)) {
    Text("$label  $value", Modifier.padding(horizontal = 9.dp, vertical = 6.dp), color = StudioMuted, style = MaterialTheme.typography.labelSmall)
  }
}

@Composable
private fun MetadataLine(label: String, value: String) {
  Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(label, Modifier.width(90.dp), color = StudioMuted, style = MaterialTheme.typography.labelSmall)
    Text(value, color = StudioText, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
  }
}

@Composable
private fun MetricCard(label: String, value: String, modifier: Modifier = Modifier) {
  Card(modifier.border(1.dp, StudioBorder, RoundedCornerShape(12.dp)), colors = CardDefaults.cardColors(containerColor = StudioPanelSurface), shape = RoundedCornerShape(12.dp)) {
    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text(label, color = StudioMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
      Text(value, color = StudioText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    }
  }
}

@Composable
private fun EmptyState(title: String, description: String, modifier: Modifier = Modifier) {
  Column(modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
    Box(Modifier.width(54.dp).height(54.dp).background(Color(0xFF292541), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
      Text("⌁", color = StudioAccent, style = MaterialTheme.typography.headlineLarge)
    }
    Spacer(Modifier.height(15.dp))
    Text(title, color = StudioText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(5.dp))
    Text(description, color = StudioMuted, style = MaterialTheme.typography.bodySmall)
  }
}
