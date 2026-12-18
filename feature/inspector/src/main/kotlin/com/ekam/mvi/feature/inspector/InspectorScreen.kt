package com.ekam.mvi.feature.inspector

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.EkamInspectorRegistry
import com.ekam.mvi.core.CommandTraceEvent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateDiffCalculator
import com.ekam.mvi.core.TraceEntry
import com.ekam.mvi.inspector.EkamToolingRuntime
import com.ekam.mvi.flow.FlowGraph
import com.ekam.mvi.flow.RuntimeFlowGraphRecorder
import com.ekam.mvi.platform.EkamPlatform
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class InspectorTab(val label: String) {
  TimeTravel("Time-Travel"),
  State("State"),
  Commands("Commands"),
  Flow("State Flow"),
  Analytics("Analytics & A/B"),
  LogsPerf("Logs & Perf"),
  AiExport("Crashes & JSON"),
}

/**
 * Top-level Compose entry point for the in-app Live MVI Inspector and Time-Travel Debugger.
 *
 * Connects to [EkamInspectorRegistry] and [platform] telemetry flows to let developers switch
 * between active stores, scrub historical state snapshots with side effects paused, inspect
 * analytics/A/B exposures, review performance spans and structured logs, and export AI-ready
 * JSON traces plus crash breadcrumbs to the clipboard.
 *
 * @param platform Shared [EkamPlatform] supplying analytics, logs, performance spans, and crash records.
 * @param snackbarHostState Shared [SnackbarHostState] for copy-to-clipboard confirmations.
 * @param modifier Optional [Modifier] applied to the root container.
 */
@OptIn(EkamExperimentalApi::class)
@Composable
fun InspectorFeatureRoot(
  platform: EkamPlatform,
  snackbarHostState: SnackbarHostState,
  modifier: Modifier = Modifier,
) {
  val registeredStores by EkamInspectorRegistry.stores.collectAsStateWithLifecycle()
  val storeNames = registeredStores.keys.toList()
  var selectedStoreName by remember(storeNames) { mutableStateOf(storeNames.firstOrNull().orEmpty()) }
  if (selectedStoreName !in registeredStores && storeNames.isNotEmpty()) {
    selectedStoreName = storeNames.first()
  }
  val activeHandle = registeredStores[selectedStoreName]

  var activeTab by remember { mutableStateOf(InspectorTab.TimeTravel) }
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()

  val analyticsEvents by platform.analytics.recentEvents.collectAsStateWithLifecycle()
  val logEntries by platform.logger.recentLogs.collectAsStateWithLifecycle()
  val perfSpans by platform.performanceTracer.recentSpans.collectAsStateWithLifecycle()
  val crashRecords by platform.crashReporter.recentCrashes.collectAsStateWithLifecycle()
  val breadcrumbs by platform.crashReporter.recentBreadcrumbs.collectAsStateWithLifecycle()
  val toolingEvents by EkamToolingRuntime.events.collectAsStateWithLifecycle()
  val droppedToolingEvents by EkamToolingRuntime.droppedEventCount.collectAsStateWithLifecycle()

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier
        .widthIn(max = 760.dp)
        .fillMaxSize()
        .testTag("inspector_screen_list"),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("EKAM TELEMETRY & TIME-TRAVEL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
          Text("Live MVI Inspector", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
      }

      if (storeNames.isNotEmpty()) {
        item {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(storeNames) { name ->
              FilterChip(
                selected = selectedStoreName == name,
                onClick = { selectedStoreName = name },
                label = { Text(name) },
                modifier = Modifier.testTag("inspector_store_$name"),
              )
            }
          }
        }
      }

      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(InspectorTab.entries) { tab ->
            FilterChip(
              selected = activeTab == tab,
              onClick = { activeTab = tab },
              label = { Text(tab.label) },
              modifier = Modifier.testTag("inspector_tab_${tab.name.lowercase()}"),
            )
          }
        }
      }

      when (activeTab) {
        InspectorTab.State -> {
          item {
            if (activeHandle == null) {
              Text("No active EkamStore registered yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
              val displayedState by activeHandle.observer.displayedState.collectAsStateWithLifecycle()
              StateSnapshotCard(displayedState)
            }
          }
        }

        InspectorTab.Commands -> {
          item {
            if (activeHandle == null) {
              Text("No active EkamStore registered yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
              val commandEvents by activeHandle.observer.commandEvents.collectAsStateWithLifecycle()
              CommandTimelineCard(commandEvents)
            }
          }
        }

        InspectorTab.Flow -> {
          item {
            val graph = remember(selectedStoreName, activeHandle?.storeId, toolingEvents) {
              RuntimeFlowGraphRecorder(selectedStoreName.ifBlank { "no-store" }).apply {
                val selectedStoreId = activeHandle?.storeId
                toolingEvents.filter { selectedStoreId != null && it.storeId == selectedStoreId }
                  .forEach(::record)
              }.snapshot()
            }
            FlowGraphCard(graph, droppedToolingEvents)
          }
        }

        InspectorTab.TimeTravel -> {
          if (activeHandle == null) {
            item {
              Text("No active EkamStore registered yet.", style = MaterialTheme.typography.bodyMedium)
            }
          } else {
            item {
              val entries by activeHandle.observer.entries.collectAsStateWithLifecycle()
              val isTimeTraveling by activeHandle.isTimeTraveling.collectAsStateWithLifecycle()
              val cursor by activeHandle.activeCursorIndex.collectAsStateWithLifecycle()

              TimeTravelControllerCard(
                entries = entries,
                isTimeTraveling = isTimeTraveling,
                cursorIndex = cursor,
                onScrubTo = { idx -> activeHandle.timeTravelTo(idx) },
                onResumeLive = { activeHandle.resumeLive() },
                onClear = { activeHandle.observer.clear() },
              )
            }

            item {
              val entries by activeHandle.observer.entries.collectAsStateWithLifecycle()
              val cursor by activeHandle.activeCursorIndex.collectAsStateWithLifecycle()
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.reversed().take(25).forEach { entry ->
                  TraceEntryCard(
                    entry = entry,
                    isSelected = cursor == entry.index,
                    onJump = { activeHandle.timeTravelTo(entry.index) },
                  )
                }
              }
            }
          }
        }

        InspectorTab.Analytics -> {
          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Live EkamAnalytics & A/B Exposures (${analyticsEvents.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (analyticsEvents.isEmpty()) {
                  Text("Interact with RoastOps to see TrackableIntent & experiment_exposure events.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                  analyticsEvents.reversed().take(25).forEach { ev ->
                    val isExp = ev.name == "experiment_exposure"
                    Surface(
                      color = MaterialTheme.colorScheme.surfaceContainerHigh,
                      shape = RoundedCornerShape(10.dp),
                      border = if (isExp) BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary) else null,
                      modifier = Modifier.fillMaxWidth(),
                    ) {
                      Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                          ev.name,
                          style = MaterialTheme.typography.labelLarge,
                          fontFamily = FontFamily.Monospace,
                          color = if (isExp) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        )
                        Text(ev.params.toString(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                      }
                    }
                  }
                }
              }
            }
          }
        }

        InspectorTab.LogsPerf -> {
          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                  Text("EkamPerformanceTracer Spans (${perfSpans.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                perfSpans.reversed().take(12).forEach { span ->
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(span.name, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    Text("${span.durationMicros} µs", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.secondary)
                  }
                }
                HorizontalDivider()
                Text("EkamLogger Stream (${logEntries.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (logEntries.isEmpty()) {
                  Text("No structured logs yet. Run HTTP Probe in Lab.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                  logEntries.reversed().take(15).forEach { log ->
                    Text(
                      "[${log.level.name.first()}/${log.tag}] ${log.message}",
                      style = MaterialTheme.typography.bodySmall,
                      fontFamily = FontFamily.Monospace,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }

        InspectorTab.AiExport -> {
          item {
            val exportJson = activeHandle?.observer?.exportTraceJson(15) ?: "{}"
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("AI-Ready Bug Trace Export (ADR-005 / ADR-010)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                  "Copy this structured JSON trace and paste it directly into any LLM for instant MVI root-cause analysis.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                  onClick = {
                    clipboard.setText(AnnotatedString(exportJson))
                    scope.launch { snackbarHostState.showSnackbar("Copied AI-ready Trace JSON to clipboard!") }
                  },
                  modifier = Modifier.fillMaxWidth().height(48.dp).testTag("inspector_copy_json_button"),
                ) {
                  Icon(Icons.Default.ContentCopy, contentDescription = null)
                  Text("  Copy Trace JSON", fontWeight = FontWeight.SemiBold)
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                  Text(
                    exportJson.take(1500),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(10.dp),
                  )
                }
              }
            }
          }

          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Crash Records (${crashRecords.size}) & Breadcrumbs (${breadcrumbs.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (crashRecords.isEmpty()) {
                  Text("No crashes recorded. Use 'Trigger Crash' in Lab -> 15 Ports to inspect automatic breadcrumb capture.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                  crashRecords.reversed().take(5).forEach { crash ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                      Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${crash.exceptionType}: ${crash.message}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text("Metadata: ${crash.metadata}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onErrorContainer)
                        Text("Attached Breadcrumbs: ${crash.breadcrumbs.size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun FlowGraphCard(graph: FlowGraph, droppedEventCount: Long) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    modifier = Modifier.fillMaxWidth().testTag("inspector_flow_graph"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("Observed State Flow (${graph.nodes.size} nodes)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
      Text(
        "This view shows relationships observed in the current recording, not every possible reducer branch.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (droppedEventCount > 0L) {
        Text(
          "Recording buffer evicted $droppedEventCount older events; this graph may be incomplete.",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.error,
        )
      }
      if (graph.nodes.isEmpty()) {
        Text("No runtime flow events yet. Open the RoastOps feature and interact with it while Inspector recording is enabled.", style = MaterialTheme.typography.bodySmall)
      } else {
        graph.nodes.forEach { node ->
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(node.kind.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
              Text(node.label, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
              node.metadata.forEach { (key, value) ->
                Text("$key: $value", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
          graph.outgoing(node.id).forEach { edge ->
            Text(
              "↓ ${edge.relationship} → ${graph.node(edge.toId)?.label.orEmpty()}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(start = 12.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun StateSnapshotCard(state: EkamState?) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    modifier = Modifier.fillMaxWidth().testTag("inspector_state_snapshot"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("Current Store State", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
      if (state == null) {
        Text("No state snapshot has been recorded yet.", style = MaterialTheme.typography.bodySmall)
      } else {
        Text(state::class.simpleName ?: "State", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary)
        HorizontalDivider()
        StateDiffCalculator.parseFields(state).forEach { (field, value) ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
          ) {
            Text(field, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(0.35f))
            Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.65f))
          }
        }
      }
    }
  }
}

@Composable
private fun CommandTimelineCard(events: List<CommandTraceEvent>) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    modifier = Modifier.fillMaxWidth().testTag("inspector_command_timeline"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("Command Lifecycle (${events.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
      if (events.isEmpty()) {
        Text("No command activity recorded for this store.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        events.asReversed().take(100).forEach { event ->
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(event.commandName, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                Text(event.outcome.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
              }
              Text("ID: ${event.commandId}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text("${event.policy.name} · key=${event.key}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              if (event.attempt != null || event.durationMillis != null) {
                Text(
                  listOfNotNull(event.attempt?.let { "attempt $it" }, event.durationMillis?.let { "${it} ms" }).joinToString(" · "),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              if (event.detail.isNotBlank()) {
                Text(event.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TimeTravelControllerCard(
  entries: List<TraceEntry>,
  isTimeTraveling: Boolean,
  cursorIndex: Int?,
  onScrubTo: (Int) -> Unit,
  onResumeLive: () -> Unit,
  onClear: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    border = BorderStroke(
      1.dp,
      if (isTimeTraveling) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant,
    ),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
          Text(
            if (isTimeTraveling) "TIME-TRAVEL PAUSED (#${cursorIndex ?: 0})" else "LIVE (${entries.size} snapshots)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (isTimeTraveling) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
          )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (isTimeTraveling) {
            Button(
              onClick = onResumeLive,
              colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("inspector_resume_live_button"),
            ) {
              Icon(Icons.Default.PlayArrow, contentDescription = null)
              Text("Resume")
            }
          } else {
            OutlinedButton(onClick = onClear) { Text("Clear") }
          }
        }
      }

      if (entries.size > 1) {
        val currentPos = cursorIndex?.let { idx -> entries.indexOfFirst { it.index == idx }.takeIf { it >= 0 } } ?: entries.lastIndex
        Slider(
          value = currentPos.toFloat(),
          onValueChange = { pos ->
            val target = entries.getOrNull(pos.roundToInt())
            if (target != null) onScrubTo(target.index)
          },
          valueRange = 0f..entries.lastIndex.toFloat(),
          steps = (entries.size - 2).coerceAtLeast(0),
          modifier = Modifier.testTag("inspector_time_travel_slider"),
        )
        Text(
          "Scrub slider to render any historical state snapshot with side effects safely paused.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun TraceEntryCard(
  entry: TraceEntry,
  isSelected: Boolean,
  onJump: () -> Unit,
) {
  Card(
    onClick = onJump,
    colors = CardDefaults.cardColors(
      containerColor = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
    ),
    border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth().testTag("inspector_entry_${entry.index}"),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
          "#${entry.index} ${entry.intentSummary.take(44)}",
          style = MaterialTheme.typography.labelLarge,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.weight(1f),
        )
        Text("${entry.reducerDurationMicros}µs", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (entry.diffs.isNotEmpty()) {
        entry.diffs.take(4).forEach { diff ->
          Text(
            "Δ ${diff.field}: ${diff.before.take(28)} → ${diff.after.take(36)}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = Color(0xFF34D399),
          )
        }
      }
      if (entry.commands.isNotEmpty()) {
        Text(
          "Cmd: ${entry.commands.joinToString()}",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.secondary,
        )
      }
      if (entry.effects.isNotEmpty()) {
        Text(
          "Effect: ${entry.effects.joinToString()}",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.tertiary,
        )
      }
    }
  }
}
