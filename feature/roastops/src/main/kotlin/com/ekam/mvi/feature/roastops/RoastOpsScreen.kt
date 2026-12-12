package com.ekam.mvi.feature.roastops

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ekam.mvi.android.CollectEffects
import com.ekam.mvi.android.collectState
import com.ekam.mvi.core.Loadable
import com.ekam.mvi.platform.UpdateAvailability
import com.ekam.mvi.platform.UpdateMode
import com.ekam.mvi.platform.UpdateProgress
import java.util.Locale

/**
 * Top-level Compose entry point for the RoastOps Specialty Coffee showcase feature.
 *
 * Collects [RoastOpsContract.State] lifecycle-safely via `collectState()`, handles one-shot
 * snackbar effects via `CollectEffects`, intercepts system back navigation when on sub-steps,
 * and routes between Catalog, Bean Detail, Cart, and Order Receipt views.
 *
 * @param holder Feature store holder providing parent and child stores.
 * @param assets Drawable resources injected by the host application.
 * @param snackbarHostState Shared [SnackbarHostState] for transient toast/snackbar feedback.
 * @param modifier Optional [Modifier] applied to the root container.
 */
@Composable
fun RoastOpsFeatureRoot(
  holder: RoastOpsStoreHolder,
  assets: RoastOpsAssets,
  snackbarHostState: SnackbarHostState,
  modifier: Modifier = Modifier,
) {
  val state by holder.store.collectState()

  holder.store.CollectEffects { effect ->
    when (effect) {
      is RoastOpsContract.Effect.ShowSnackbar -> snackbarHostState.showSnackbar(effect.message)
      is RoastOpsContract.Effect.OrderCompletedHaptic -> Unit
    }
  }

  if (state.step != RoastOpsScreenStep.Catalog) {
    BackHandler {
      holder.store.dispatch(RoastOpsContract.Intent.BackToCatalog)
    }
  }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    when (state.step) {
      RoastOpsScreenStep.Catalog -> RoastOpsCatalogView(
        state = state,
        assets = assets,
        onSearch = { holder.store.dispatch(RoastOpsContract.Intent.SearchChanged(it)) },
        onSelectRoast = { holder.selectRoastFilter(it) },
        onBeanClick = { holder.store.dispatch(RoastOpsContract.Intent.BeanClicked(it)) },
        onLoadMore = { holder.store.dispatch(RoastOpsContract.Intent.LoadNextPage) },
        onRetry = { holder.store.dispatch(RoastOpsContract.Intent.RetryCatalog) },
        onOpenCart = { holder.store.dispatch(RoastOpsContract.Intent.OpenCart) },
        onStartUpdate = { holder.startUpdate(UpdateMode.Flexible) },
        onCompleteUpdate = { holder.completeUpdate() },
        onDismissUpdate = { holder.dismissUpdate() },
      )

      RoastOpsScreenStep.Detail -> RoastOpsDetailView(
        state = state,
        assets = assets,
        onBack = { holder.store.dispatch(RoastOpsContract.Intent.BackToCatalog) },
        onGrindSelect = { holder.store.dispatch(RoastOpsContract.Intent.GrindSelected(it)) },
        onWeightSelect = { holder.store.dispatch(RoastOpsContract.Intent.WeightSelected(it)) },
        onAddToCart = { holder.store.dispatch(RoastOpsContract.Intent.AddConfiguredBeanToCart) },
        onOpenCart = { holder.store.dispatch(RoastOpsContract.Intent.OpenCart) },
        onRefreshTip = { holder.store.dispatch(RoastOpsContract.Intent.RequestAiBaristaTip) },
      )

      RoastOpsScreenStep.Cart -> RoastOpsCartView(
        state = state,
        onBack = { holder.store.dispatch(RoastOpsContract.Intent.BackToCatalog) },
        onIncrement = { holder.store.dispatch(RoastOpsContract.Intent.IncrementCartLine(it)) },
        onDecrement = { holder.store.dispatch(RoastOpsContract.Intent.DecrementCartLine(it)) },
        onPlaceOrder = { holder.store.dispatch(RoastOpsContract.Intent.PlaceOrderClicked) },
      )

      RoastOpsScreenStep.Receipt -> RoastOpsReceiptView(
        receipt = state.lastReceipt,
        onDone = { holder.store.dispatch(RoastOpsContract.Intent.BackToCatalog) },
      )
    }
  }
}

@Composable
private fun RoastOpsCatalogView(
  state: RoastOpsContract.State,
  assets: RoastOpsAssets,
  onSearch: (String) -> Unit,
  onSelectRoast: (RoastLevel) -> Unit,
  onBeanClick: (CoffeeBean) -> Unit,
  onLoadMore: () -> Unit,
  onRetry: () -> Unit,
  onOpenCart: () -> Unit,
  onStartUpdate: () -> Unit,
  onCompleteUpdate: () -> Unit,
  onDismissUpdate: () -> Unit,
) {
  LazyColumn(
    modifier = Modifier
      .widthIn(max = 720.dp)
      .fillMaxSize()
      .testTag("roastops_catalog_list"),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column {
          Text(
            text = "ROASTOPS STUDIO",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.secondary,
          )
          Text(
            text = "Small-Batch Roasts",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
          )
        }
        IconButton(
          onClick = onOpenCart,
          modifier = Modifier
            .size(48.dp)
            .testTag("roastops_open_cart_button"),
        ) {
          BadgedBox(
            badge = {
              if (state.totalCartItems > 0) {
                Badge(containerColor = MaterialTheme.colorScheme.secondary) {
                  Text("${state.totalCartItems}", modifier = Modifier.testTag("roastops_cart_badge"))
                }
              }
            },
          ) {
            Icon(Icons.Default.ShoppingBag, contentDescription = "Open RoastOps cart")
          }
        }
      }
    }

    // Live Offline Banner driven by EkamConnectivity EventSource
    item {
      AnimatedVisibility(visible = state.isOffline) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("roastops_offline_banner"),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(Icons.Default.CloudOff, contentDescription = "Offline status", tint = MaterialTheme.colorScheme.onErrorContainer)
            Column(modifier = Modifier.weight(1f)) {
              Text("Offline Mode (EkamConnectivity)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
              Text("Catalog auto-retries on reconnect; orders queue via WorkManager.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
            }
          }
        }
      }
    }

    // Live Flexible In-App Update Banner driven by AppUpdateChildStore
    item {
      val avail = state.updateState.availability
      val progress = state.updateState.progress
      AnimatedVisibility(visible = !state.updateState.dismissed && (avail is UpdateAvailability.Available || progress is UpdateProgress.Downloading || progress is UpdateProgress.DownloadedReadyToInstall)) {
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          shape = RoundedCornerShape(14.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("roastops_update_banner"),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.SystemUpdate, contentDescription = "App update", tint = MaterialTheme.colorScheme.primary)
              Column(modifier = Modifier.weight(1f)) {
                val title = when (progress) {
                  is UpdateProgress.Downloading -> "Downloading Ekam v1.1.0 (${progress.percent}%)..."
                  UpdateProgress.DownloadedReadyToInstall -> "Update ready to install"
                  else -> "Update ${(avail as? UpdateAvailability.Available)?.versionName ?: ""} available"
                }
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text("Driven by AppUpdateChildStore (EkamAppUpdater)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              when (progress) {
                is UpdateProgress.Downloading -> Unit
                UpdateProgress.DownloadedReadyToInstall -> {
                  Button(onClick = onCompleteUpdate, modifier = Modifier.testTag("roastops_install_update_button")) {
                    Text("Restart")
                  }
                }
                else -> {
                  TextButton(onClick = onDismissUpdate) { Text("Later") }
                  Button(onClick = onStartUpdate, modifier = Modifier.testTag("roastops_start_update_button")) {
                    Text("Update")
                  }
                }
              }
            }
            if (progress is UpdateProgress.Downloading) {
              LinearProgressIndicator(
                progress = { progress.percent / 100f },
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
      }
    }

    // Editorial Hero Banner
    item {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(172.dp)
          .clip(RoundedCornerShape(20.dp)),
      ) {
        Image(
          painter = painterResource(id = assets.heroBannerRes),
          contentDescription = "RoastOps specialty coffee roastery bar",
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.horizontalGradient(
                listOf(Color(0xE60B0F17), Color(0x990B0F17), Color(0x220B0F17)),
              ),
            ),
        )
        Column(
          modifier = Modifier
            .align(Alignment.CenterStart)
            .padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Surface(
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
            shape = RoundedCornerShape(99.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
          ) {
            Text(
              text = "POWERED BY EKAM MVI 1.0",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
          Text(
            text = "Single-Origin\nPrecision Roasts",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
          )
          Text(
            text = "Latest search • PagedState • Child stores • A/B Checkout",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFCBD5E1),
          )
        }
      }
    }

    // Search + Filter Child Store Chips
    item {
      OutlinedTextField(
        value = state.searchQuery,
        onValueChange = onSearch,
        singleLine = true,
        label = { Text("Search origin, bean, or notes (Latest policy)") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search beans") },
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("roastops_search_input"),
      )
    }

    item {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(RoastLevel.entries) { roast ->
          FilterChip(
            selected = state.activeRoastFilter == roast,
            onClick = { onSelectRoast(roast) },
            label = { Text(roast.label) },
            modifier = Modifier.testTag("roastops_filter_${roast.name.lowercase()}"),
          )
        }
      }
    }

    // Catalog PagedState rendering
    when (val load = state.catalog.initialLoad) {
      is Loadable.Loading -> {
        item {
          Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
          }
        }
      }
      is Loadable.Failure -> {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("Catalog Error: ${load.error.code}", style = MaterialTheme.typography.titleSmall)
              Text(load.error.message, style = MaterialTheme.typography.bodySmall)
              Button(onClick = onRetry, modifier = Modifier.testTag("roastops_retry_catalog")) {
                Text("Retry Fetch")
              }
            }
          }
        }
      }
      else -> {
        if (state.catalog.items.isEmpty()) {
          item {
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(24.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Default.LocalCafe, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("No beans match '${state.searchQuery}'", style = MaterialTheme.typography.titleSmall)
                Text("Try clearing the search query or switching roast filters.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
        } else {
          items(state.catalog.items, key = { it.id }) { bean ->
            BeanCard(
              bean = bean,
              imageRes = if (bean.isFeaturedLight) assets.ethiopiaBeanRes else assets.colombiaEspressoRes,
              showExpressBadge = state.expressBadgeEnabled,
              onClick = { onBeanClick(bean) },
            )
          }

          if (state.catalog.canLoadMore || state.catalog.appendLoad.isLoading) {
            item {
              OutlinedButton(
                onClick = onLoadMore,
                enabled = !state.catalog.appendLoad.isLoading,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(48.dp)
                  .testTag("roastops_load_more_button"),
              ) {
                if (state.catalog.appendLoad.isLoading) {
                  CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                  Spacer(Modifier.width(8.dp))
                  Text("Loading next page...")
                } else {
                  Text("Load More Roasts (PagedState + Drop)")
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
private fun BeanCard(
  bean: CoffeeBean,
  @androidx.annotation.DrawableRes imageRes: Int,
  showExpressBadge: Boolean,
  onClick: () -> Unit,
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(18.dp))
      .clickable(onClick = onClick)
      .testTag("roastops_bean_${bean.id}"),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Image(
        painter = painterResource(id = imageRes),
        contentDescription = bean.name,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .size(84.dp)
          .clip(RoundedCornerShape(14.dp)),
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = bean.origin.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
          Text("• ${bean.roast.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          if (showExpressBadge) {
            Surface(
              color = MaterialTheme.colorScheme.secondaryContainer,
              shape = RoundedCornerShape(6.dp),
            ) {
              Text(
                text = "FRESH",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
              )
            }
          }
        }
        Text(bean.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(bean.tastingNotes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
          text = String.format(Locale.US, "$%.2f / 250g • %s", bean.basePriceUsd, bean.elevation),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.secondary,
        )
      }
    }
  }
}

@Composable
private fun RoastOpsDetailView(
  state: RoastOpsContract.State,
  assets: RoastOpsAssets,
  onBack: () -> Unit,
  onGrindSelect: (GrindOption) -> Unit,
  onWeightSelect: (BagWeight) -> Unit,
  onAddToCart: () -> Unit,
  onOpenCart: () -> Unit,
  onRefreshTip: () -> Unit,
) {
  val bean = state.selectedBean ?: return
  val computedPrice = bean.basePriceUsd * state.selectedWeight.multiplier

  LazyColumn(
    modifier = Modifier
      .widthIn(max = 720.dp)
      .fillMaxSize()
      .testTag("roastops_detail_screen"),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("roastops_detail_back")) {
          Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to catalog")
        }
        Text("Bean Configurator", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = onOpenCart, modifier = Modifier.size(48.dp).testTag("roastops_detail_cart")) {
          BadgedBox(badge = { if (state.totalCartItems > 0) Badge { Text("${state.totalCartItems}") } }) {
            Icon(Icons.Default.ShoppingBag, contentDescription = "View cart")
          }
        }
      }
    }

    item {
      Image(
        painter = painterResource(id = if (bean.isFeaturedLight) assets.ethiopiaBeanRes else assets.colombiaEspressoRes),
        contentDescription = bean.name,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxWidth()
          .height(190.dp)
          .clip(RoundedCornerShape(20.dp)),
      )
    }

    item {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${bean.origin} • ${bean.elevation} • ${bean.roast.label} Roast", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(bean.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Tasting Notes: ${bean.tastingNotes}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }

    // Feature-flagged On-Device AI Barista Tip Card
    if (state.aiNotesEnabled) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth().testTag("roastops_ai_barista_card"),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.AutoAwesome, contentDescription = "On-Device AI", tint = MaterialTheme.colorScheme.tertiary)
              Column(modifier = Modifier.weight(1f)) {
                Text("On-Device AI Barista Guide", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(state.aiTipEngine ?: "EkamOnDeviceAi (Flag-gated)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
              }
              TextButton(onClick = onRefreshTip) { Text("Regenerate") }
            }
            if (state.isLoadingAiTip) {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
              Text(state.aiBaristaTip ?: "Tap Regenerate for local on-device brew parameters.", style = MaterialTheme.typography.bodySmall)
            }
          }
        }
      }
    }

    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Grind Profile", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(GrindOption.entries) { grind ->
            FilterChip(
              selected = state.selectedGrind == grind,
              onClick = { onGrindSelect(grind) },
              label = { Text(grind.label) },
              modifier = Modifier.testTag("roastops_grind_${grind.name.lowercase()}"),
            )
          }
        }
      }
    }

    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Bag Size", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          BagWeight.entries.forEach { weight ->
            FilterChip(
              selected = state.selectedWeight == weight,
              onClick = { onWeightSelect(weight) },
              label = { Text(weight.label) },
              modifier = Modifier.testTag("roastops_weight_${weight.name.lowercase()}"),
            )
          }
        }
      }
    }

    item {
      Button(
        onClick = onAddToCart,
        modifier = Modifier
          .fillMaxWidth()
          .height(52.dp)
          .testTag("roastops_add_to_cart_button"),
      ) {
        Text(
          text = String.format(Locale.US, "Add to Cart (Sequential) • $%.2f", computedPrice),
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
        )
      }
    }
  }
}

@Composable
private fun RoastOpsCartView(
  state: RoastOpsContract.State,
  onBack: () -> Unit,
  onIncrement: (String) -> Unit,
  onDecrement: (String) -> Unit,
  onPlaceOrder: () -> Unit,
) {
  LazyColumn(
    modifier = Modifier
      .widthIn(max = 720.dp)
      .fillMaxSize()
      .testTag("roastops_cart_screen"),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("roastops_cart_back")) {
          Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to catalog")
        }
        Column {
          Text("RoastOps Cart & Checkout", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
          Text(
            text = "${state.checkoutVariant.badge} • ConcurrencyPolicy.Drop",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.testTag("roastops_ab_variant_badge"),
          )
        }
      }
    }

    if (state.cart.isEmpty()) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Default.ShoppingBag, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Your roast bag is empty", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = onBack) { Text("Explore Beans") }
          }
        }
      }
    } else {
      items(state.cart, key = { it.id }) { line ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(line.bean.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
              Text("${line.grind.label} • ${line.weight.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(String.format(Locale.US, "$%.2f", line.lineTotalUsd), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(onClick = { onDecrement(line.id) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease quantity")
              }
              Text("${line.quantity}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              IconButton(onClick = { onIncrement(line.id) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Increase quantity")
              }
            }
          }
        }
      }

      item {
        HorizontalDivider()
        Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("Total (${state.totalCartItems} bags)", style = MaterialTheme.typography.titleMedium)
          Text(
            String.format(Locale.US, "$%.2f", state.cartTotalUsd),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      if (state.checkoutError != null) {
        item {
          Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Text(state.checkoutError, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
          }
        }
      }

      item {
        val ctaColors = when (state.checkoutVariant) {
          CheckoutCtaVariant.Control -> ButtonDefaults.buttonColors()
          CheckoutCtaVariant.ExpressBadge -> ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary, contentColor = MaterialTheme.colorScheme.onSecondary)
          CheckoutCtaVariant.SocialProof -> ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary)
        }
        Button(
          onClick = onPlaceOrder,
          enabled = !state.isSubmittingOrder,
          colors = ctaColors,
          modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("roastops_place_order_button"),
        ) {
          if (state.isSubmittingOrder) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Submitting (Drop-guarded)...")
          } else {
            Text(state.checkoutVariant.ctaText, fontWeight = FontWeight.Bold)
          }
        }
      }
    }
  }
}

@Composable
private fun RoastOpsReceiptView(
  receipt: OrderReceipt?,
  onDone: () -> Unit,
) {
  Column(
    modifier = Modifier
      .widthIn(max = 600.dp)
      .fillMaxSize()
      .padding(24.dp)
      .testTag("roastops_receipt_screen"),
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Surface(
      color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
      shape = CircleShape,
      modifier = Modifier.size(72.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(Icons.Default.CheckCircle, contentDescription = "Order Confirmed", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
      }
    }
    Text("Roast Order Confirmed", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    if (receipt != null) {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Order ID: ${receipt.orderId}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("roastops_receipt_order_id"))
          Text(String.format(Locale.US, "%d bags • Total $%.2f", receipt.itemCount, receipt.totalUsd), style = MaterialTheme.typography.bodyMedium)
          HorizontalDivider()
          Text("A/B Variant: ${receipt.variantUsed.label} (exposure tracked)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
          Text("Auth Header Injected: ${if (receipt.authHeaderIncluded) "Yes (Bearer JWT)" else "No (Guest session)"}", style = MaterialTheme.typography.bodySmall)
          Text("Background Sync: ${receipt.workSyncJobName} (WorkManager)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
          Text("In-App Review: ${receipt.reviewStatusMessage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
      }
    }
    Button(
      onClick = onDone,
      modifier = Modifier
        .fillMaxWidth()
        .height(50.dp)
        .testTag("roastops_receipt_done_button"),
    ) {
      Text("Back to Roastery")
    }
  }
}
