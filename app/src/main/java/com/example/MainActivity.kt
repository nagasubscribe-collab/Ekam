package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.outlined.Architecture
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.ekam.mvi.android.LocalEkamPlatform
import com.ekam.mvi.android.SavedStateHandleBridge
import com.ekam.mvi.core.EkamExperimentalApi
import com.ekam.mvi.inspector.EkamInspectorRegistry
import com.ekam.mvi.inspector.EkamToolingRuntime
import com.ekam.mvi.feature.adrs.AdrHubFeatureRoot
import com.ekam.mvi.feature.inspector.InspectorFeatureRoot
import com.ekam.mvi.feature.lab.LabFeatureRoot
import com.ekam.mvi.feature.lab.LabStoreHolder
import com.ekam.mvi.feature.roastops.RoastOpsAssets
import com.ekam.mvi.feature.roastops.RoastOpsContract
import com.ekam.mvi.feature.roastops.RoastOpsFeatureRoot
import com.ekam.mvi.feature.roastops.RoastOpsStateSaver
import com.ekam.mvi.feature.roastops.RoastOpsStoreHolder
import com.ekam.mvi.platform.EkamPlatform
import com.example.ui.theme.EkamMviTheme
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Top-level navigation destinations displayed in the adaptive `NavigationBar` / `NavigationRail`
 * of [EkamShowcaseAppShell].
 *
 * @property routeId Stable identifier used for Compose `testTag` naming (`nav_<routeId>`).
 * @property label Short human-readable tab title.
 * @property selectedIcon Filled Material icon rendered when this destination is active.
 * @property unselectedIcon Outlined Material icon rendered when this destination is inactive.
 */
private const val MAX_EXPORTED_TRACE_ENTRIES = 5
private const val TRACE_PILL_CORNER_RADIUS_PERCENT = 50

enum class EkamDestination(
  val routeId: String,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
) {
  RoastOps("roastops", "RoastOps", Icons.Filled.LocalCafe, Icons.Outlined.LocalCafe),
  Lab("lab", "Lab", Icons.Filled.Science, Icons.Outlined.Science),
  Inspector("inspector", "Inspector", Icons.Filled.Timeline, Icons.Outlined.Timeline),
  Adrs("adrs", "ADRs", Icons.Filled.Architecture, Icons.Outlined.Architecture),
}

/**
 * Application-level host [ViewModel] owning the shared [EkamPlatform] container and the feature
 * store holders ([roastOpsHolder] and [labHolder]) across configuration changes.
 *
 * Automatically restores compact RoastOps state from [savedStateHandle] via
 * [SavedStateHandleBridge], persists updates continuously, and closes both feature store holders
 * in [onCleared].
 *
 * @param application Host [Application] supplying the application context for [EkamPlatform.default].
 * @param savedStateHandle Process-death state handle bridged with [RoastOpsStateSaver].
 */
@OptIn(EkamExperimentalApi::class)
class EkamHostViewModel(
  application: Application,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {

  /** Shared 15-port [EkamPlatform] service container injected across all showcase screens. */
  val platform: EkamPlatform = EkamPlatform.default(application.applicationContext)
  private val toolingObservers = listOf(EkamToolingRuntime.observer)

  private val restoredRoastOpsState: RoastOpsContract.State =
    SavedStateHandleBridge.restore(
      handle = savedStateHandle,
      saver = RoastOpsStateSaver,
      fallback = RoastOpsContract.State(),
    )

  val roastOpsHolder: RoastOpsStoreHolder = RoastOpsStoreHolder(
    platform = platform,
    scope = viewModelScope,
    initialState = restoredRoastOpsState,
    observers = toolingObservers,
  )

  val labHolder: LabStoreHolder = LabStoreHolder(
    platform = platform,
    scope = viewModelScope,
    observers = toolingObservers,
  )

  init {
    viewModelScope.launch {
      roastOpsHolder.store.state.collectLatest { latest ->
        SavedStateHandleBridge.save(
          handle = savedStateHandle,
          saver = RoastOpsStateSaver,
          state = latest,
        )
      }
    }
  }

  override fun onCleared() {
    roastOpsHolder.close()
    labHolder.close()
    super.onCleared()
  }

  companion object {
    /** Custom [ViewModelProvider.Factory] injecting both [Application] and [SavedStateHandle]. */
    val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
      @Suppress("UNCHECKED_CAST")
      override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val application = checkNotNull(extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY])
        val savedStateHandle = extras.createSavedStateHandle()
        return EkamHostViewModel(application, savedStateHandle) as T
      }
    }
  }
}

/**
 * Single-activity entry point for the Ekam MVI 1.0 Showcase application.
 *
 * Enables edge-to-edge system bar rendering, wires [EkamHostViewModel], provides
 * [LocalEkamPlatform], and hosts the adaptive [EkamShowcaseAppShell].
 */
class MainActivity : ComponentActivity() {
  private val hostViewModel: EkamHostViewModel by viewModels { EkamHostViewModel.Factory }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )

    val roastOpsAssets = RoastOpsAssets(
      heroBannerRes = R.drawable.img_roastops_hero_1797094340676,
      ethiopiaBeanRes = R.drawable.img_coffee_ethiopia_1797094341494,
      colombiaEspressoRes = R.drawable.img_coffee_colombia_1797094339833,
    )

    setContent {
      var darkTheme by rememberSaveable { mutableStateOf(true) }

      LaunchedEffect(darkTheme) {
        enableEdgeToEdge(
          statusBarStyle = if (darkTheme) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
          } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
          },
          navigationBarStyle = if (darkTheme) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
          } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
          },
        )
      }

      EkamMviTheme(darkTheme = darkTheme) {
        CompositionLocalProvider(LocalEkamPlatform provides hostViewModel.platform) {
          ekamShowcaseAppShell(
            hostViewModel = hostViewModel,
            roastOpsAssets = roastOpsAssets,
            darkTheme = darkTheme,
            onToggleTheme = { darkTheme = !darkTheme },
          )
        }
      }
    }
  }
}

/**
 * Adaptive Material 3 shell framing the four Ekam Showcase destinations (`RoastOps`, `Lab`,
 * `Inspector`, and `ADRs`).
 *
 * Switches automatically between a bottom `NavigationBar` on compact screens and a side
 * `NavigationRail` on medium/expanded screens (`maxWidth >= 600.dp`), provides a theme toggle,
 * and overlays a live floating `TRACE` pill that opens the Time-Travel Inspector in a modal sheet.
 *
 * @param hostViewModel Host [EkamHostViewModel] owning platform ports and feature stores.
 * @param roastOpsAssets Drawable assets forwarded to [RoastOpsFeatureRoot].
 * @param darkTheme Whether dark mode is currently active.
 * @param onToggleTheme Callback invoked when the user taps the top-bar theme toggle button.
 */
@OptIn(ExperimentalMaterial3Api::class, EkamExperimentalApi::class)
@Composable
@Suppress("FunctionNaming") // Compose public API names use PascalCase by convention.
@Suppress("CyclomaticComplexMethod", "LongMethod") // Keep adaptive shell layout and navigation decisions together.
fun ekamShowcaseAppShell(
  hostViewModel: EkamHostViewModel,
  roastOpsAssets: RoastOpsAssets,
  darkTheme: Boolean,
  onToggleTheme: () -> Unit,
) {
  var currentDestination by rememberSaveable { mutableStateOf(EkamDestination.RoastOps) }
  var showQuickInspectorSheet by rememberSaveable { mutableStateOf(false) }
  val snackbarHostState = remember { SnackbarHostState() }

  val registeredStores by EkamInspectorRegistry.stores.collectAsStateWithLifecycle()
  val activeStoreHandle = registeredStores[
    if (currentDestination == EkamDestination.Lab) "EkamLabStore" else "RoastOpsStore"
  ] ?: registeredStores.values.firstOrNull()
  val activeEntries = activeStoreHandle?.observer?.entries?.collectAsStateWithLifecycle()?.value.orEmpty()
  val liveTraceCount = activeEntries.size

  if (currentDestination != EkamDestination.RoastOps) {
    BackHandler { currentDestination = EkamDestination.RoastOps }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 600.dp

    Row(modifier = Modifier.fillMaxSize()) {
      if (useNavigationRail) {
        NavigationRail(
          containerColor = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxHeight(),
        ) {
          EkamDestination.entries.forEach { dest ->
            val selected = currentDestination == dest
            NavigationRailItem(
              selected = selected,
              onClick = { currentDestination = dest },
              icon = {
                Icon(
                  imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                  contentDescription = dest.label,
                )
              },
              label = { Text(dest.label, style = MaterialTheme.typography.labelMedium) },
              modifier = Modifier.testTag("nav_${dest.routeId}"),
            )
          }
        }
      }

      Scaffold(
        modifier = Modifier.weight(1f),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
          CenterAlignedTopAppBar(
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
              containerColor = MaterialTheme.colorScheme.background,
            ),
            title = {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                )
                Text(
                  text = "EKAM MVI",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Surface(
                  shape = RoundedCornerShape(6.dp),
                  color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                  Text(
                    text = "1.0",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  )
                }
              }
            },
            actions = {
              IconButton(
                onClick = onToggleTheme,
                modifier = Modifier.testTag("theme_toggle_button"),
              ) {
                Icon(
                  imageVector = if (darkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                  contentDescription = if (darkTheme) "Switch to Light Theme" else "Switch to Dark Theme",
                )
              }
            },
          )
        },
        bottomBar = {
          if (!useNavigationRail) {
            NavigationBar(
              containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ) {
              EkamDestination.entries.forEach { dest ->
                val selected = currentDestination == dest
                NavigationBarItem(
                  selected = selected,
                  onClick = { currentDestination = dest },
                  icon = {
                    Icon(
                      imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                      contentDescription = dest.label,
                    )
                  },
                  label = { Text(dest.label, style = MaterialTheme.typography.labelMedium) },
                  modifier = Modifier.testTag("nav_${dest.routeId}"),
                )
              }
            }
          }
        },
      ) { innerPadding ->
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
        ) {
          when (currentDestination) {
            EkamDestination.RoastOps -> RoastOpsFeatureRoot(
              holder = hostViewModel.roastOpsHolder,
              assets = roastOpsAssets,
              snackbarHostState = snackbarHostState,
            )

            EkamDestination.Lab -> LabFeatureRoot(
              holder = hostViewModel.labHolder,
              snackbarHostState = snackbarHostState,
              traceProvider = {
                EkamInspectorRegistry.stores.value.values.firstOrNull()?.observer?.exportTraceJson(MAX_EXPORTED_TRACE_ENTRIES)
              },
            )

            EkamDestination.Inspector -> InspectorFeatureRoot(
              platform = hostViewModel.platform,
              snackbarHostState = snackbarHostState,
            )

            EkamDestination.Adrs -> AdrHubFeatureRoot(
              snackbarHostState = snackbarHostState,
            )
          }

          if (currentDestination == EkamDestination.RoastOps || currentDestination == EkamDestination.Lab) {
            Surface(
              onClick = { showQuickInspectorSheet = true },
              shape = RoundedCornerShape(TRACE_PILL_CORNER_RADIUS_PERCENT),
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
              shadowElevation = 6.dp,
              modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 14.dp)
                .testTag("floating_trace_pill"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiary),
                )
                Text(
                  text = "TRACE · $liveTraceCount",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
          }
        }
      }
    }

    if (showQuickInspectorSheet) {
      val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
      ModalBottomSheet(
        onDismissRequest = { showQuickInspectorSheet = false },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .height(540.dp)
            .navigationBarsPadding(),
        ) {
          InspectorFeatureRoot(
            platform = hostViewModel.platform,
            snackbarHostState = snackbarHostState,
          )
        }
      }
    }
  }
}
