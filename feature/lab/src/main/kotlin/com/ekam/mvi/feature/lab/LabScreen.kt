package com.ekam.mvi.feature.lab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ekam.mvi.android.CollectEffects
import com.ekam.mvi.android.collectState
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.core.EkamInspectorRegistry
import com.ekam.mvi.platform.BooleanFlag
import com.ekam.mvi.platform.EkamExperiment
import com.ekam.mvi.platform.EkamSession
import com.ekam.mvi.platform.NetworkSimulationMode
import com.ekam.mvi.platform.OnDeviceAiContract
import kotlinx.coroutines.launch

/**
 * Top-level Compose entry point for the Ekam Interactive Architecture Lab.
 *
 * Hosts five selectable benches — Concurrency Race Track, Process-Death Simulator, Child Stores
 * & EventSource, 15 Platform Ports, and On-Device AI Playground — wired directly to [holder].
 *
 * @param holder Store holder exposing `EkamLabStore`, child stores, and [EkamPlatform].
 * @param snackbarHostState Shared [SnackbarHostState] for displaying one-shot lab messages.
 * @param modifier Optional [Modifier] applied to the root container.
 */
@OptIn(EkamExperimentalApi::class)
@Composable
fun LabFeatureRoot(
  holder: LabStoreHolder,
  snackbarHostState: SnackbarHostState,
  modifier: Modifier = Modifier,
) {
  val state by holder.store.collectState()

  holder.store.CollectEffects { effect ->
    when (effect) {
      is LabContract.Effect.ShowMessage -> snackbarHostState.showSnackbar(effect.text)
    }
  }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier
        .widthIn(max = 760.dp)
        .fillMaxSize()
        .testTag("lab_screen_list"),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("EKAM MVI PLAYGROUND", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
          Text("Interactive Architecture Lab", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
          Text(
            "Stress-test concurrency policies, process death, composable child stores, all 15 platform ports, and on-device AI live.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(LabBench.entries) { bench ->
            FilterChip(
              selected = state.activeBench == bench,
              onClick = { holder.store.dispatch(LabContract.Intent.SelectBench(bench)) },
              label = { Text(bench.label) },
              modifier = Modifier.testTag("lab_bench_${bench.name.lowercase()}"),
            )
          }
        }
      }

      when (state.activeBench) {
        LabBench.Concurrency -> item { ConcurrencyBenchCard(state, holder) }
        LabBench.ProcessDeath -> item { ProcessDeathBenchCard(state, holder) }
        LabBench.ChildStores -> item { ChildStoresBenchCard(state, holder) }
        LabBench.PlatformPorts -> item { PlatformPortsBenchCard(state, holder) }
        LabBench.OnDeviceAi -> item { OnDeviceAiBenchCard(state, holder) }
      }
    }
  }
}

@Composable
private fun ConcurrencyBenchCard(state: LabContract.State, holder: LabStoreHolder) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
        Text("Concurrency Policy Race Track (ADR-003)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      }

      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ConcurrencyPolicy.entries) { policy ->
          FilterChip(
            selected = state.selectedPolicy == policy,
            onClick = { holder.store.dispatch(LabContract.Intent.SelectPolicy(policy)) },
            label = { Text(policy.name) },
            modifier = Modifier.testTag("lab_policy_${policy.name.lowercase()}"),
          )
        }
      }

      val policyDesc = when (state.selectedPolicy) {
        ConcurrencyPolicy.Latest -> "Latest cancels prior in-flight jobs on the same key — only the newest completes."
        ConcurrencyPolicy.Sequential -> "Sequential queues every burst job in strict FIFO order without losing taps."
        ConcurrencyPolicy.Drop -> "Drop ignores rapid duplicate triggers while the first job is busy (checkout protection)."
        ConcurrencyPolicy.Concurrent -> "Concurrent launches every burst job immediately in parallel."
      }
      Text(policyDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
          onClick = { holder.store.dispatch(LabContract.Intent.FireBurstFiveJobs) },
          modifier = Modifier.weight(1f).height(48.dp).testTag("lab_fire_burst_button"),
        ) {
          Text("Fire 5x Burst")
        }
        OutlinedButton(
          onClick = { holder.store.dispatch(LabContract.Intent.FireSingleJob) },
          modifier = Modifier.height(48.dp).testTag("lab_fire_single_button"),
        ) {
          Text("Fire 1x")
        }
        OutlinedButton(
          onClick = { holder.store.dispatch(LabContract.Intent.ClearRuns) },
          modifier = Modifier.height(48.dp),
        ) {
          Text("Clear")
        }
      }

      HorizontalDivider()

      if (state.runs.isEmpty()) {
        Text("Tap 'Fire 5x Burst' to watch live job swimlanes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          state.runs.reversed().forEach { run ->
            val statusColor = when (run.status) {
              JobRunStatus.Running -> MaterialTheme.colorScheme.secondary
              JobRunStatus.Completed -> Color(0xFF34D399)
              JobRunStatus.Cancelled -> MaterialTheme.colorScheme.tertiary
              JobRunStatus.Dropped -> Color(0xFFFB7185)
              JobRunStatus.Failed -> MaterialTheme.colorScheme.error
            }
            Surface(
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("#${run.id} • ${run.policy.name}", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                  Text(run.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(color = statusColor.copy(alpha = 0.18f), shape = RoundedCornerShape(8.dp)) {
                  Text(
                    run.status.name.uppercase(),
                    color = statusColor,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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
private fun ProcessDeathBenchCard(state: LabContract.State, holder: LabStoreHolder) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.RestartAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text("Process-Death Simulator (ADR-004)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      }
      Text(
        "Persisted fields survive via StateSaver -> SavedStateHandle; transient UI fields reset cleanly on OS process kill.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      OutlinedTextField(
        value = state.draft.draftTitle,
        onValueChange = { holder.store.dispatch(LabContract.Intent.UpdateDraftTitle(it)) },
        label = { Text("Persisted Draft Title (SavedStateHandle)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("lab_draft_title_input"),
      )

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
          onClick = { holder.store.dispatch(LabContract.Intent.IncrementDraftCounter) },
          modifier = Modifier.weight(1f).height(48.dp).testTag("lab_persisted_inc_button"),
        ) {
          Text("Persisted +1 (${state.draft.persistedCounter})")
        }
        OutlinedButton(
          onClick = { holder.store.dispatch(LabContract.Intent.IncrementTransientTicks) },
          modifier = Modifier.weight(1f).height(48.dp).testTag("lab_transient_inc_button"),
        ) {
          Text("Transient +1 (${state.draft.transientSessionTicks})")
        }
      }

      Button(
        onClick = { holder.store.dispatch(LabContract.Intent.SimulateProcessDeath) },
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("lab_kill_process_button"),
      ) {
        Text("Kill & Restore Process via SavedStateHandle")
      }

      Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Restores performed: ${state.draft.restoreCount}", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
          Text("Persisted counter: ${state.draft.persistedCounter} (SURVIVED)", style = MaterialTheme.typography.bodySmall, color = Color(0xFF34D399))
          Text("Transient ticks: ${state.draft.transientSessionTicks} (RESET ON KILL)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
          if (state.lastSavedBundleKeys.isNotEmpty()) {
            Text("Saved keys: ${state.lastSavedBundleKeys.joinToString()}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
          }
        }
      }
    }
  }
}

@Composable
private fun ChildStoresBenchCard(state: LabContract.State, holder: LabStoreHolder) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
        Text("Composable Child Stores & EventSource (ADR-006/008)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      }

      Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          Column {
            Text("MetricChildStore (Simple DSL)", style = MaterialTheme.typography.labelLarge)
            Text("Projected value: ${state.childMetricValue}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { holder.metricChildStore.dispatch(LabMetricChildIntent.Bump) }, modifier = Modifier.testTag("lab_child_bump_button")) { Text("+5") }
            OutlinedButton(onClick = { holder.metricChildStore.dispatch(LabMetricChildIntent.Reset) }) { Text("Reset") }
          }
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("All", "Core", "Platform", "AI").forEach { tag ->
          FilterChip(
            selected = state.childFilterTag == tag,
            onClick = { holder.filterChildStore.dispatch(LabFilterChildIntent.SelectTag(tag)) },
            label = { Text(tag) },
          )
        }
      }

      Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          Column(modifier = Modifier.weight(1f)) {
            Text("WhileSubscribed EventSource Ticker", style = MaterialTheme.typography.labelLarge)
            Text("Ticks received while visible: ${state.tickerCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(checked = state.tickerEnabled, onCheckedChange = { holder.store.dispatch(LabContract.Intent.ToggleTicker) })
        }
      }

      if (state.childEventLog.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Parent-Child Projection Feed:", style = MaterialTheme.typography.labelMedium)
          state.childEventLog.reversed().forEach { line ->
            Text("• $line", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }
  }
}

@Composable
private fun PlatformPortsBenchCard(state: LabContract.State, holder: LabStoreHolder) {
  val platform = holder.platform
  val scope = rememberCoroutineScope()
  val isOffline by platform.connectivity.isSimulatedOffline.collectAsStateWithLifecycle()
  val session by platform.sessionProvider.session.collectAsStateWithLifecycle()
  val flagOverrides by platform.featureFlags.overrides.collectAsStateWithLifecycle()
  val expOverrides by platform.experiments.overrides.collectAsStateWithLifecycle()
  val netMode = platform.demoHttpClient?.mode?.collectAsStateWithLifecycle()?.value ?: NetworkSimulationMode.Healthy
  val crashes by platform.crashReporter.recentCrashes.collectAsStateWithLifecycle()
  val workJobs by platform.workScheduler.jobs.collectAsStateWithLifecycle()

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.Science, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("Live Feature Flags & A/B Experiments", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Flag: roastops_ai_barista_notes", style = MaterialTheme.typography.labelLarge)
            Text("Flips On-Device AI Barista Notes in RoastOps live", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(
            checked = flagOverrides["roastops_ai_barista_notes"] ?: true,
            onCheckedChange = { platform.featureFlags.setOverride("roastops_ai_barista_notes", it) },
            modifier = Modifier.testTag("lab_flag_ai_notes_switch"),
          )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Flag: roastops_express_roast_badge", style = MaterialTheme.typography.labelLarge)
            Text("Toggles FRESH dispatch badge on RoastOps cards", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(
            checked = flagOverrides["roastops_express_roast_badge"] ?: true,
            onCheckedChange = { platform.featureFlags.setOverride("roastops_express_roast_badge", it) },
          )
        }
        HorizontalDivider()
        Text("A/B Experiment QA Override (roastops_checkout_cta_v1)", style = MaterialTheme.typography.labelLarge)
        val forcedVariant = expOverrides["roastops_checkout_cta_v1"] ?: "Auto (Sticky Hash)"
        Text("Active override: $forcedVariant", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(listOf("Control", "ExpressBadge", "SocialProof")) { variantName ->
            FilterChip(
              selected = expOverrides["roastops_checkout_cta_v1"] == variantName,
              onClick = {
                val dummyExp = EkamExperiment(
                  key = "roastops_checkout_cta_v1",
                  variants = LabAbPreviewVariant.entries,
                  defaultVariant = LabAbPreviewVariant.Control,
                )
                val target = LabAbPreviewVariant.entries.first { it.name == variantName }
                platform.experiments.forceVariant(dummyExp, target)
              },
              label = { Text(variantName) },
              modifier = Modifier.testTag("lab_ab_force_${variantName.lowercase()}"),
            )
          }
          item {
            FilterChip(
              selected = !expOverrides.containsKey("roastops_checkout_cta_v1"),
              onClick = { platform.experiments.clearOverride("roastops_checkout_cta_v1") },
              label = { Text("Auto") },
            )
          }
        }
      }
    }

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
          Text("Connectivity, Auth Session & HTTP Adapter", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Simulate Offline Mode (EkamConnectivity)", style = MaterialTheme.typography.labelLarge)
            Text("Triggers live Offline Banner in RoastOps & blocks HTTP", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(
            checked = isOffline,
            onCheckedChange = { platform.connectivity.setSimulatedOffline(it) },
            modifier = Modifier.testTag("lab_offline_switch"),
          )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          val isAuthed = session is EkamSession.Authenticated
          Column(modifier = Modifier.weight(1f)) {
            Text("Auth Session: ${if (isAuthed) (session as EkamSession.Authenticated).displayName else "Guest"}", style = MaterialTheme.typography.labelLarge)
            Text("Auto-injects Bearer JWT via AuthHeaderNetworkInterceptor", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Switch(
            checked = isAuthed,
            onCheckedChange = { wantAuth ->
              scope.launch {
                if (wantAuth) platform.sessionProvider.signInDemoUser() else platform.sessionProvider.signOut()
              }
            },
            modifier = Modifier.testTag("lab_auth_switch"),
          )
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(NetworkSimulationMode.entries) { mode ->
            FilterChip(
              selected = netMode == mode,
              onClick = { platform.demoHttpClient?.setSimulationMode(mode) },
              label = { Text(mode.name) },
            )
          }
        }

        Button(
          onClick = { holder.store.dispatch(LabContract.Intent.RunHttpProbe) },
          modifier = Modifier.fillMaxWidth().height(48.dp).testTag("lab_http_probe_button"),
        ) {
          Text("Run HTTP Probe (EkamHttpClient)")
        }
        Text(state.lastNetworkTestResult, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
      }
    }

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Default.BugReport, contentDescription = null, tint = Color(0xFFFB7185))
          Text("Crash Breadcrumbs, Review, WorkManager & StrictMode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = { holder.store.dispatch(LabContract.Intent.TriggerHandledCrash) },
            modifier = Modifier.weight(1f).height(48.dp).testTag("lab_crash_trigger_button"),
          ) {
            Text("Trigger Crash (${crashes.size})")
          }
          OutlinedButton(
            onClick = { holder.store.dispatch(LabContract.Intent.TriggerStrictModeCheck) },
            modifier = Modifier.weight(1f).height(48.dp).testTag("lab_strict_mode_button"),
          ) {
            Text("Test StrictMode")
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = { holder.store.dispatch(LabContract.Intent.TriggerReviewCheck) },
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Text("In-App Review")
          }
          OutlinedButton(
            onClick = { holder.store.dispatch(LabContract.Intent.EnqueueBackgroundSync) },
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Text("WorkSync (${workJobs.size})")
          }
        }

        Text("Review status: ${state.lastReviewStatus}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        state.lastStrictModeWarning?.let { warn ->
          Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
            Text(warn, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onErrorContainer)
          }
        }
      }
    }
  }
}

private enum class LabAbPreviewVariant { Control, ExpressBadge, SocialProof }

@OptIn(EkamExperimentalApi::class)
@Composable
private fun OnDeviceAiBenchCard(state: LabContract.State, holder: LabStoreHolder) {
  val ai = state.aiState
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
        Column {
          Text("On-Device AI Playground (EkamOnDeviceAi)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Text(ai.primaryHardwareStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
      }

      Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
        Text(
          "Active Engine: ${ai.activeEngine}",
          style = MaterialTheme.typography.labelMedium,
          fontFamily = FontFamily.Monospace,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(10.dp),
        )
      }

      OutlinedTextField(
        value = ai.promptInput,
        onValueChange = { holder.onDeviceAiStore.dispatch(OnDeviceAiContract.Intent.PromptChanged(it)) },
        label = { Text("On-Device Prompt (Streams with ConcurrencyPolicy.Latest)") },
        modifier = Modifier.fillMaxWidth().testTag("lab_ai_prompt_input"),
      )

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
          onClick = { holder.onDeviceAiStore.dispatch(OnDeviceAiContract.Intent.GenerateStream(ai.promptInput)) },
          modifier = Modifier.weight(1f).height(48.dp).testTag("lab_ai_stream_button"),
        ) {
          Text("Stream Locally")
        }
        OutlinedButton(
          onClick = {
            val traceText = EkamInspectorRegistry.stores.value.values.firstOrNull()?.observer?.exportTraceJson(5)
              ?: "Ekam MVI deterministic state transition trace with Latest search and Drop checkout."
            holder.onDeviceAiStore.dispatch(OnDeviceAiContract.Intent.SummarizeText(traceText))
          },
          modifier = Modifier.weight(1f).height(48.dp).testTag("lab_ai_summarize_button"),
        ) {
          Text("Summarize Trace")
        }
      }

      if (ai.isStreaming) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      if (ai.streamedOutput.isNotBlank()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
          Text(
            ai.streamedOutput,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(12.dp).testTag("lab_ai_stream_output"),
          )
        }
      }

      if (ai.summaryBullets.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Local Extractive Summary:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
          ai.summaryBullets.forEach { bullet ->
            Text("• $bullet", style = MaterialTheme.typography.bodySmall)
          }
        }
      }

      HorizontalDivider()

      OutlinedTextField(
        value = state.classifyInput,
        onValueChange = { holder.store.dispatch(LabContract.Intent.ClassifyInputChanged(it)) },
        label = { Text("Text to Classify Locally") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      OutlinedButton(
        onClick = {
          holder.onDeviceAiStore.dispatch(
            OnDeviceAiContract.Intent.ClassifyText(
              state.classifyInput,
              listOf("Bug Report", "Feature Request", "Brew Question", "Praise"),
            ),
          )
        },
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("lab_ai_classify_button"),
      ) {
        Text("Classify Locally (Cosine NLP / Gemini Nano)")
      }

      ai.classification?.let { cls ->
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Top Label: ${cls.topLabel}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            cls.scores.forEach { (label, score) ->
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text("${(score * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
              }
              LinearProgressIndicator(progress = { score.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(4.dp))
            }
          }
        }
      }
    }
  }
}
