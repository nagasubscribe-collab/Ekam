package com.ekam.mvi.feature.roastops

import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.HandlerScope
import com.ekam.mvi.core.Loadable
import com.ekam.mvi.core.ObserveMode
import com.ekam.mvi.core.StoreBuilder
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.TaskScope
import com.ekam.mvi.core.createStateStore
import com.ekam.mvi.core.createStore
import com.ekam.mvi.platform.AppUpdateContract
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.EkamHttpMethod
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.OnDevicePromptRequest
import com.ekam.mvi.platform.ReviewPromptResult
import com.ekam.mvi.platform.UpdateMode
import com.ekam.mvi.platform.createAppUpdateChildStore
import com.ekam.mvi.platform.toEkamRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.seconds

/**
 * In-memory specialty coffee dataset powering the RoastOps catalog pagination and filtering demo.
 */
object RoastOpsCatalogData {
  /** Complete list of 8 single-origin coffee lots available in the showcase catalog. */
  val allBeans: List<CoffeeBean> = listOf(
    CoffeeBean("eth-yirg", "Yirgacheffe Kochere", "Ethiopia", RoastLevel.Light, "Jasmine, Bergamot, White Peach", "2,050m", 21.0, isFeaturedLight = true),
    CoffeeBean("col-huila", "Huila Pink Bourbon", "Colombia", RoastLevel.Medium, "Blood Orange, Panelas, Silky Cacao", "1,850m", 19.5),
    CoffeeBean("ken-nyeri", "Nyeri SL28 Peaberry", "Kenya", RoastLevel.Light, "Blackcurrant, Hibiscus, Grapefruit", "1,900m", 22.5, isFeaturedLight = true),
    CoffeeBean("gua-ant", "Antigua El Pulcal", "Guatemala", RoastLevel.Medium, "Toasted Hazelnut, Milk Chocolate, Plum", "1,650m", 18.0),
    CoffeeBean("sum-gayo", "Gayo Highland Reserve", "Sumatra", RoastLevel.Dark, "Dark Cocoa, Cedar Spice, Molasses", "1,500m", 17.5),
    CoffeeBean("cos-tar", "Tarrazu Black Honey", "Costa Rica", RoastLevel.Medium, "Caramel Apple, Brown Sugar, Almond", "1,750m", 20.0),
    CoffeeBean("pan-boq", "Boquete Geisha Lot #7", "Panama", RoastLevel.Light, "Orange Blossom, Honeydew, Oolong", "1,950m", 29.0, isFeaturedLight = true),
    CoffeeBean("bra-mog", "Mogiana Velvet Espresso", "Brazil", RoastLevel.Dark, "Roasted Pecan, Espresso Crema, Fudge", "1,250m", 16.5),
  )

  fun query(search: String, roast: RoastLevel, cursor: String?): Pair<List<CoffeeBean>, String?> {
    val filtered = allBeans.filter { bean ->
      val matchesRoast = roast == RoastLevel.All || bean.roast == roast
      val matchesQuery = search.isBlank() ||
        bean.name.contains(search, ignoreCase = true) ||
        bean.origin.contains(search, ignoreCase = true) ||
        bean.tastingNotes.contains(search, ignoreCase = true)
      matchesRoast && matchesQuery
    }
    val pageIndex = cursor?.toIntOrNull() ?: 0
    val pageSize = 4
    val start = pageIndex * pageSize
    if (start >= filtered.size) return emptyList<CoffeeBean>() to null
    val slice = filtered.subList(start, (start + pageSize).coerceAtMost(filtered.size))
    val next = if (start + pageSize < filtered.size) (pageIndex + 1).toString() else null
    return slice to next
  }
}

/** State of the child store managing the selected roast filter. */
data class FilterChildState(val selectedRoast: RoastLevel = RoastLevel.All)

/** Actions handled by the roast filter child store. */
sealed interface FilterChildAction {
  /** Selects a new [roast] filter and projects it to the parent RoastOps store. */
  data class Select(val roast: RoastLevel) : FilterChildAction
}

private suspend fun TaskScope<RoastOpsContract.State, RoastOpsContract.Action, RoastOpsContract.Event>.fetchCatalog(
  platform: EkamPlatform,
  query: String,
  roast: RoastLevel,
  cursor: String?,
) {
  val isAppend = cursor != null
  when (val response = platform.httpClient.execute(
    EkamHttpRequest(
      url = "ekam://roastops/catalog?q=$query&roast=${roast.name}&cursor=${cursor.orEmpty()}",
      method = EkamHttpMethod.GET,
    ),
  )) {
    is EkamResult.Success -> {
      val (items, nextCursor) = RoastOpsCatalogData.query(query, roast, cursor)
      update {
        val nextCatalog = if (isAppend) {
          catalog.onAppendLoaded(items, nextCursor)
        } else {
          catalog.onInitialLoaded(items, nextCursor)
        }
        copy(catalog = nextCatalog)
      }
    }
    is EkamResult.Failure -> update {
      copy(catalog = catalog.onFailure(response.error, isAppend))
    }
  }
}

private fun HandlerScope<RoastOpsContract.State, RoastOpsContract.Action, RoastOpsContract.Event>.launchCatalogLoad(
  platform: EkamPlatform,
  query: String,
  roast: RoastLevel,
  cursor: String?,
) {
  val isAppend = cursor != null
  task(
    key = "catalog",
    mode = TaskMode.Latest,
    onError = { failure ->
      val error = EkamError(
        code = if (isAppend) "CATALOG_PAGE_FAILED" else "CATALOG_LOAD_FAILED",
        message = failure.message ?: "Unable to load catalog",
        cause = failure,
      )
      update { copy(catalog = catalog.onFailure(error, isAppend)) }
    },
  ) {
    fetchCatalog(platform, query, roast, cursor)
  }
}

private fun HandlerScope<RoastOpsContract.State, RoastOpsContract.Action, RoastOpsContract.Event>.launchBaristaTip(
  platform: EkamPlatform,
  bean: CoffeeBean,
  grind: GrindOption,
) {
  task(
    key = "ai-barista-tip",
    mode = TaskMode.Latest,
    onError = { failure ->
      update {
        copy(
          aiBaristaTip = "Brew tip unavailable: ${failure.message ?: "AI service unavailable"}",
          aiTipEngine = "Fallback",
          isLoadingAiTip = false,
        )
      }
    },
  ) {
    val prompt = "Barista brew tip for ${bean.name} (${bean.origin}, ${bean.roast.label} roast, notes: ${bean.tastingNotes}) prepared as ${grind.label}."
    when (val result = platform.onDeviceAi.generateText(OnDevicePromptRequest(prompt = prompt))) {
      is EkamResult.Success -> update {
        copy(aiBaristaTip = result.value.text, aiTipEngine = result.value.engineName, isLoadingAiTip = false)
      }
      is EkamResult.Failure -> update {
        copy(
          aiBaristaTip = "Brew tip unavailable offline: ${result.error.message}",
          aiTipEngine = "Fallback",
          isLoadingAiTip = false,
        )
      }
    }
  }
}

private suspend fun TaskScope<RoastOpsContract.State, RoastOpsContract.Action, RoastOpsContract.Event>.submitOrder(
  platform: EkamPlatform,
  cart: List<CartLine>,
  variant: CheckoutCtaVariant,
) {
  delay(350L)
  when (val response = platform.httpClient.execute(
    EkamHttpRequest(
      url = "ekam://roastops/orders",
      method = EkamHttpMethod.POST,
      body = """{"items":${cart.sumOf { it.quantity }},"variant":"${variant.name}"}""",
    ),
  )) {
    is EkamResult.Failure -> {
      update { copy(isSubmittingOrder = false, checkoutError = response.error.message) }
      emitEvent(RoastOpsContract.Event.ShowSnackbar(response.error.message))
    }
    is EkamResult.Success -> {
      val orderId = "RO-${(platform.clock.nowEpochMillis() % 90000L) + 10000L}"
      val workName = "sync_receipt_$orderId"
      platform.workScheduler.enqueueUnique(
        EkamWorkRequest(
          uniqueName = workName,
          taskType = "OrderReceiptSync",
          payload = mapOf("orderId" to orderId, "variant" to variant.name),
        ),
      )
      val reviewMessage = when (val review = platform.appReviewer.recordQualifyingAction("checkout_completed")) {
        is ReviewPromptResult.Triggered -> "In-App Review triggered (${review.totalQualifyingActions} orders)"
        is ReviewPromptResult.ThrottledMinActions -> "Review throttled (${review.currentActions}/${review.requiredActions} orders)"
        is ReviewPromptResult.ThrottledCooldown -> "Review in cooldown (${review.remainingHours}h left)"
      }
      val authIncluded = platform.demoHttpClient?.lastCapturedHeaders?.value?.containsKey("Authorization") == true
      val receipt = OrderReceipt(
        orderId = orderId,
        itemCount = cart.sumOf { it.quantity },
        totalUsd = cart.sumOf { it.lineTotalUsd },
        variantUsed = variant,
        authHeaderIncluded = authIncluded,
        reviewStatusMessage = reviewMessage,
        workSyncJobName = workName,
      )
      update {
        copy(
          isSubmittingOrder = false,
          cart = emptyList(),
          lastReceipt = receipt,
          step = RoastOpsScreenStep.Receipt,
        )
      }
      emitEvent(RoastOpsContract.Event.OrderCompletedHaptic(receipt.orderId))
      emitEvent(RoastOpsContract.Event.ShowSnackbar("Order ${receipt.orderId} confirmed!"))
    }
  }
}

private fun StoreBuilder<
  RoastOpsContract.State,
  RoastOpsContract.Action,
  RoastOpsContract.Event,
>.roastOpsHandlers(platform: EkamPlatform) {
  onStart {
    val query = currentState.searchQuery
    val roast = currentState.activeRoastFilter
    update { copy(catalog = catalog.beginInitial()) }
    launchCatalogLoad(platform, query, roast, null)
  }

  on<RoastOpsContract.Action.SearchChanged> { action ->
    val roast = currentState.activeRoastFilter
    update { copy(searchQuery = action.query, catalog = catalog.beginInitial()) }
    launchCatalogLoad(platform, action.query, roast, null)
  }

  on<RoastOpsContract.Action.RoastFilterSelected> { action ->
    val query = currentState.searchQuery
    update { copy(activeRoastFilter = action.roast, catalog = catalog.beginInitial()) }
    launchCatalogLoad(platform, query, action.roast, null)
  }

  on<RoastOpsContract.Action.RetryCatalog> {
    val query = currentState.searchQuery
    val roast = currentState.activeRoastFilter
    update { copy(catalog = catalog.beginInitial()) }
    launchCatalogLoad(platform, query, roast, null)
  }

  on<RoastOpsContract.Action.LoadNextPage> {
    if (currentState.catalog.canLoadMore) {
      val query = currentState.searchQuery
      val roast = currentState.activeRoastFilter
      val cursor = currentState.catalog.nextCursor
      update { copy(catalog = catalog.beginAppend()) }
      launchCatalogLoad(platform, query, roast, cursor)
    }
  }

  on<RoastOpsContract.Action.BeanClicked> { action ->
    val grind = currentState.selectedGrind
    update {
      copy(
        step = RoastOpsScreenStep.Detail,
        selectedBean = action.bean,
        aiBaristaTip = null,
        isLoadingAiTip = aiNotesEnabled,
      )
    }
    if (currentState.aiNotesEnabled) {
      launchBaristaTip(platform, action.bean, grind)
    }
  }

  on<RoastOpsContract.Action.GrindSelected> { action ->
    val bean = currentState.selectedBean
    update { copy(selectedGrind = action.grind, isLoadingAiTip = bean != null && aiNotesEnabled) }
    if (bean != null && currentState.aiNotesEnabled) {
      launchBaristaTip(platform, bean, action.grind)
    }
  }

  on<RoastOpsContract.Action.WeightSelected> { action ->
    update { copy(selectedWeight = action.weight) }
  }

  on<RoastOpsContract.Action.RequestAiBaristaTip> {
    val bean = currentState.selectedBean
    if (bean != null) {
      val grind = currentState.selectedGrind
      update { copy(isLoadingAiTip = true) }
      launchBaristaTip(platform, bean, grind)
    }
  }

  on<RoastOpsContract.Action.AddConfiguredBeanToCart> {
    val bean = currentState.selectedBean
    if (bean != null) {
      val grind = currentState.selectedGrind
      val weight = currentState.selectedWeight
      task(
        key = "cart-mutations",
        mode = TaskMode.Sequential,
        onError = { failure ->
          emitEvent(RoastOpsContract.Event.ShowSnackbar(failure.message ?: "Unable to add item to cart"))
        },
      ) {
        delay(60L)
        val lineId = "${bean.id}_${grind.name}_${weight.name}"
        val line = CartLine(lineId, bean, grind, weight, quantity = 1)
        update {
          val existing = cart.firstOrNull { it.id == line.id }
          val nextCart = if (existing != null) {
            cart.map { if (it.id == existing.id) it.copy(quantity = it.quantity + 1) else it }
          } else {
            cart + line
          }
          copy(cart = nextCart)
        }
        emitEvent(RoastOpsContract.Event.ShowSnackbar("Added ${line.bean.name} (${line.weight.label}) to cart"))
      }
    }
  }

  on<RoastOpsContract.Action.IncrementCartLine> { action ->
    update {
      copy(cart = cart.map { if (it.id == action.lineId) it.copy(quantity = it.quantity + 1) else it })
    }
  }

  on<RoastOpsContract.Action.DecrementCartLine> { action ->
    update {
      copy(
        cart = cart.mapNotNull { line ->
          if (line.id != action.lineId) line else if (line.quantity > 1) line.copy(quantity = line.quantity - 1) else null
        },
      )
    }
  }

  on<RoastOpsContract.Action.OpenCart> {
    update { copy(step = RoastOpsScreenStep.Cart, checkoutError = null) }
    task(key = "checkout-exposure") {
      val assignment = platform.experiments.evaluate(RoastOpsExperiments.CheckoutCta, trackExposure = true)
      update { copy(checkoutVariant = assignment.variant) }
    }
  }

  on<RoastOpsContract.Action.BackToCatalog> {
    update { copy(step = RoastOpsScreenStep.Catalog, checkoutError = null) }
  }

  on<RoastOpsContract.Action.PlaceOrderClicked> {
    val cart = currentState.cart
    val variant = currentState.checkoutVariant
    if (cart.isNotEmpty() && !currentState.isSubmittingOrder) {
      update { copy(isSubmittingOrder = true, checkoutError = null) }
      task(
        key = "checkout-submit",
        mode = TaskMode.Drop,
        onError = { failure ->
          val message = failure.message ?: "Unexpected checkout error"
          update { copy(isSubmittingOrder = false, checkoutError = message) }
          emitEvent(RoastOpsContract.Event.ShowSnackbar(message))
        },
      ) {
        submitOrder(platform, cart, variant)
      }
    }
  }
}

/**
 * Composes the parent `RoastOpsStore` together with its two owned child stores (`filterChildStore`
 * and `appUpdateChildStore`) using the unified 6-verb DSL (`observe` + `onClose`).
 */
class RoastOpsStoreHolder(
  val platform: EkamPlatform,
  scope: CoroutineScope,
  initialState: RoastOpsContract.State = RoastOpsContract.State(),
  observers: List<StoreObserver> = emptyList(),
) {
  private val runtime = platform.toEkamRuntime(additionalObservers = observers)

  /** Child store managing roast filter selection. */
  val filterChildStore = createStateStore<FilterChildState, FilterChildAction>(
    name = "RoastOpsFilterChild",
    initialState = FilterChildState(initialState.activeRoastFilter),
    scope = scope,
    runtime = runtime,
  ) {
    on<FilterChildAction.Select> { action ->
      update { copy(selectedRoast = action.roast) }
    }
  }

  val appUpdateChildStore = createAppUpdateChildStore(
    updater = platform.appUpdater,
    scope = scope,
    autoCheck = true,
    runtime = runtime,
  )

  val store: EkamStore<RoastOpsContract.State, RoastOpsContract.Action, RoastOpsContract.Event> =
    createStore(
      name = "RoastOpsStore",
      initialState = initialState.copy(catalog = initialState.catalog.beginInitial()),
      scope = scope,
      runtime = runtime,
      onClose = {
        filterChildStore.close()
        appUpdateChildStore.close()
      },
    ) {
      observe(
        flow = platform.connectivity.status.map { it is ConnectivityStatus.Offline },
        name = "connectivity",
        mode = ObserveMode.WhileSubscribed(2.seconds),
      ) { isOffline ->
        val shouldReload = currentState.isOffline && !isOffline &&
          currentState.catalog.initialLoad is Loadable.Failure
        val query = currentState.searchQuery
        val roast = currentState.activeRoastFilter
        update {
          copy(
            isOffline = isOffline,
            catalog = if (shouldReload) catalog.beginInitial() else catalog,
          )
        }
        if (shouldReload) {
          launchCatalogLoad(platform, query, roast, null)
        }
      }

      observe(
        flow = combine(
          platform.featureFlags.observeFlag(RoastOpsFlags.AiBaristaNotes),
          platform.featureFlags.observeFlag(RoastOpsFlags.ExpressRoastBadge),
        ) { aiNotes, express -> aiNotes to express },
        name = "feature_flags",
        mode = ObserveMode.WhileSubscribed(2.seconds),
      ) { (aiNotes, express) ->
        update { copy(aiNotesEnabled = aiNotes, expressBadgeEnabled = express) }
      }

      observe(
        flow = platform.experiments.observe(RoastOpsExperiments.CheckoutCta, trackExposure = false),
        name = "checkout_experiment",
        mode = ObserveMode.WhileSubscribed(2.seconds),
      ) { assignment ->
        update { copy(checkoutVariant = assignment.variant) }
      }

      observe(filterChildStore.state, name = "filter_child") { childState ->
        if (childState.selectedRoast != currentState.activeRoastFilter) {
          val query = currentState.searchQuery
          update { copy(activeRoastFilter = childState.selectedRoast, catalog = catalog.beginInitial()) }
          launchCatalogLoad(platform, query, childState.selectedRoast, null)
        }
      }

      observe(appUpdateChildStore.state, name = "app_update_child") { childState ->
        update { copy(updateState = childState) }
      }

      roastOpsHandlers(platform)
    }

  /** Dispatches a roast level selection into [filterChildStore], which projects into [store]. */
  fun selectRoastFilter(roast: RoastLevel) {
    filterChildStore.dispatch(FilterChildAction.Select(roast))
  }

  /** Starts an in-app update flow on [appUpdateChildStore] using [mode]. */
  fun startUpdate(mode: UpdateMode) {
    appUpdateChildStore.dispatch(AppUpdateContract.Intent.StartUpdate(mode))
  }

  /** Completes installation of a downloaded flexible update on [appUpdateChildStore]. */
  fun completeUpdate() {
    appUpdateChildStore.dispatch(AppUpdateContract.Intent.CompleteInstall)
  }

  /** Dismisses the in-app update banner on [appUpdateChildStore]. */
  fun dismissUpdate() {
    appUpdateChildStore.dispatch(AppUpdateContract.Intent.DismissBanner)
  }

  /** Closes the parent store and all owned child stores. */
  fun close() {
    store.close()
  }
}
