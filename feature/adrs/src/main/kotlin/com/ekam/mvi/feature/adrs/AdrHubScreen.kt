package com.ekam.mvi.feature.adrs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private enum class AdrHubTab(val label: String) {
  Adrs("ADRs (001–014)"),
  Benchmark("Top-5 Matrix"),
  LlmGuide("LLM Playbook"),
}

/**
 * Top-level Compose entry point for the in-app Architecture Hub.
 *
 * Displays searchable, expandable cards for `ADR-001..011`, a horizontally scrollable Top-5 MVI
 * framework comparison matrix, and a one-tap copyable `AGENTS.md` LLM Playbook viewer.
 *
 * @param snackbarHostState Shared [SnackbarHostState] for clipboard copy confirmations.
 * @param modifier Optional [Modifier] applied to the root container.
 */
@Composable
fun AdrHubFeatureRoot(
  snackbarHostState: SnackbarHostState,
  modifier: Modifier = Modifier,
) {
  var activeTab by remember { mutableStateOf(AdrHubTab.Adrs) }
  var searchQuery by remember { mutableStateOf("") }
  var expandedId by remember { mutableStateOf<String?>("ADR-001") }
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()

  val filteredAdrs = remember(searchQuery) {
    if (searchQuery.isBlank()) EkamAdrCatalog.adrs
    else EkamAdrCatalog.adrs.filter {
      it.id.contains(searchQuery, ignoreCase = true) ||
        it.title.contains(searchQuery, ignoreCase = true) ||
        it.chosen.contains(searchQuery, ignoreCase = true) ||
        it.context.contains(searchQuery, ignoreCase = true)
    }
  }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier
        .widthIn(max = 780.dp)
        .fillMaxSize()
        .testTag("adrs_screen_list"),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("EKAM ARCHITECTURE DECISIONS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
          Text("ADRs, Benchmark & AI Spec", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
      }

      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(AdrHubTab.entries) { tab ->
            FilterChip(
              selected = activeTab == tab,
              onClick = { activeTab = tab },
              label = { Text(tab.label) },
              modifier = Modifier.testTag("adrs_tab_${tab.name.lowercase()}"),
            )
          }
        }
      }

      when (activeTab) {
        AdrHubTab.Adrs -> {
          item {
            OutlinedTextField(
              value = searchQuery,
              onValueChange = { searchQuery = it },
              singleLine = true,
              label = { Text("Filter ADR-001..014 (e.g., runtime, child stores, persistence)") },
              leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search ADRs") },
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth().testTag("adrs_search_input"),
            )
          }

          items(filteredAdrs, key = { it.id }) { adr ->
            AdrCard(
              adr = adr,
              expanded = expandedId == adr.id,
              onToggle = { expandedId = if (expandedId == adr.id) null else adr.id },
            )
          }
        }

        AdrHubTab.Benchmark -> {
          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Historical Ekam 1.0 Baseline vs Top 5 MVI Frameworks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Scroll horizontally to compare Orbit, Mavericks, MVIKotlin, Mobius, FlowMVI, and Ekam 1.0 baseline.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                val scroll = rememberScrollState()
                Column(modifier = Modifier.horizontalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  BenchmarkHeaderRow()
                  HorizontalDivider()
                  EkamAdrCatalog.benchmarkRows.forEach { row ->
                    BenchmarkDataRow(row)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                  }
                }
              }
            }
          }
        }

        AdrHubTab.LlmGuide -> {
          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("LLM-First Context Pack (ADR-010)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                  "Copy AGENTS.md rules into any coding agent session so it generates Ekam 1.0 features, tests, and convention modules cleanly on the first pass.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                  onClick = {
                    clipboard.setText(AnnotatedString(EkamAdrCatalog.llmPlaybookSummary))
                    scope.launch { snackbarHostState.showSnackbar("Copied AGENTS.md Ekam Playbook!") }
                  },
                  modifier = Modifier.fillMaxWidth().height(48.dp).testTag("adrs_copy_playbook_button"),
                ) {
                  Icon(Icons.Default.ContentCopy, contentDescription = null)
                  Text("  Copy AGENTS.md Playbook", fontWeight = FontWeight.SemiBold)
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                  Text(
                    EkamAdrCatalog.llmPlaybookSummary,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(12.dp),
                  )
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
private fun AdrCard(
  adr: AdrDocument,
  expanded: Boolean,
  onToggle: () -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(16.dp))
      .clickable(onClick = onToggle)
      .testTag("adr_card_${adr.id.lowercase()}"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
          Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
            Text(adr.id, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
          }
          Surface(color = Color(0xFF34D399).copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
            Text(adr.status, style = MaterialTheme.typography.labelSmall, color = Color(0xFF34D399), modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
          }
        }
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = "Toggle ADR details")
      }

      Text(adr.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      Text("Decision: ${adr.chosen}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

      AnimatedVisibility(visible = expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
          HorizontalDivider()
          Text("Context", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
          Text(adr.context, style = MaterialTheme.typography.bodySmall)

          Text("Pros", style = MaterialTheme.typography.labelLarge, color = Color(0xFF34D399))
          adr.pros.forEach { Text("+ $it", style = MaterialTheme.typography.bodySmall) }

          Text("Trade-Offs / Cons", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
          adr.cons.forEach { Text("- $it", style = MaterialTheme.typography.bodySmall) }

          Text("Rejected Alternatives", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
          Text(adr.alternativesRejected, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

          Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Text(adr.contractSnippet, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(10.dp))
          }
        }
      }
    }
  }
}

@Composable
private fun BenchmarkHeaderRow() {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
    Text("Capability", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.width(170.dp))
    Text("Orbit", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.width(68.dp))
    Text("MvRx", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.width(68.dp))
    Text("MVIKot", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.width(68.dp))
    Text("Mobius", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.width(68.dp))
    Text("FlowMVI", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.width(68.dp))
    Text("Ekam 1.0", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(110.dp))
  }
}

@Composable
private fun BenchmarkDataRow(row: FrameworkBenchmarkRow) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
    Text(row.capability, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.width(170.dp))
    Text(row.orbit, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(68.dp))
    Text(row.mavericks, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(68.dp))
    Text(row.mviKotlin, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(68.dp))
    Text(row.mobius, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(68.dp))
    Text(row.flowMvi, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(68.dp))
    Text(row.ekam, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(110.dp))
  }
}
