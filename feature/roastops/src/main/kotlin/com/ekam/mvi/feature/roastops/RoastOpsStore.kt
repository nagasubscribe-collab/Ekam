package com.ekam.mvi.feature.roastops

import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.core.TaskScope
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.SubscriptionMode
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.core.eventSource
import com.ekam.mvi.platform.AppUpdateContract
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.EkamHttpMethod
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamPlatform
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.OnDevicePromptRequest
import com.ekam.mvi.platform.ReviewPromptResult
import com.ekam.mvi.platform.createAppUpdateChildStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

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

  /**
   * Filters [allBeans] by [search] and [roast], returning a 4-item page slice and the next cursor
   * (or `null` when the end of the filtered catalog has been reached).
   *
   * @param search Case-insensitive substring matched against name, origin, and tasting notes.
   * @param roast Roast profile filter (`RoastLevel.All` disables roast filtering).
   * @param cursor Zero-based page index encoded as a string, or `null` for the first page.
   */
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

/** State of the Tier-1 `SimpleEkamStore` child store managing the selected roast filter (ADR-006/008). */
data class FilterChildState(val selectedRoast: RoastLevel = RoastLevel.All) : EkamState

/** Intents handled by the roast filter child store. */
sealed interface FilterChildIntent : EkamIntent {
  /** Selects a new [roast] filter and projects it to the parent RoastOps store. */
  data class Select(val roast: RoastLevel) : FilterChildIntent
}

/**
 * Runs a catalog request outside the reducer and returns a typed result intent.
 */
private suspend fun TaskScope<RoastOpsContract.Intent>.fetchCatalog(
  platform: EkamPlatform,
  query: String,
  roast: RoastLevel,
  cursor: String?,
) {
  when (val response = platform.httpClient.execute(
    EkamHttpRequest(
      url = "ekam://roastops/catalog?q=$query&roast=${roast.name}&cursor=${cursor.orEmpty()}",
      method = EkamHttpMethod.GET,
    ),
  )) {
    is EkamResult.Success -> {
      val (items, nextCursor) = RoastOpsCatalogData.query(query, roast, cursor)
      send(RoastOpsContract.Intent.CatalogPageLoaded(items, nextCursor, isAppend = cursor != null))
    }
    is EkamResult.Failure -> send(
      RoastOpsContract.Intent.CatalogLoadFailed(response.error, isAppend = cursor != null),
    )
  }
}

/** Generates a local barista tip without blocking the serialized transition actor. */
private suspend fun com.ekam.mvi.core.TaskScope<RoastOpsContract.Intent>.generateBaristaTip(
  platform: EkamPlatform,
  bean: CoffeeBean,
  grind: GrindOption,
) {
  val prompt = "Barista brew tip for ${bean.name} (${bean.origin}, ${bean.roast.label} roast, notes: ${bean.tastingNotes}) prepared as ${grind.label}."
  when (val result = platform.onDeviceAi.generateText(OnDevicePromptRequest(prompt = prompt))) {
    is EkamResult.Success -> send(RoastOpsContract.Intent.AiTipLoaded(result.value.text, result.value.engineName))
    is EkamResult.Failure -> send(
      RoastOpsContract.Intent.AiTipLoaded("Brew tip unavailable offline: ${result.error.message}", "Fallback"),
    )
  }
}

/** Submits an order and performs the follow-up platform work after a successful response. */
private suspend fun com.ekam.mvi.core.TaskScope<RoastOpsContract.Intent>.submitOrder(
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
    is EkamResult.Failure -> send(RoastOpsContract.Intent.OrderFailed(response.error.message))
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
      send(
        RoastOpsContract.Intent.OrderSucceeded(
          OrderReceipt(
            orderId = orderId,
            itemCount = cart.sumOf { it.quantity },
            totalUsd = cart.sumOf { it.lineTotalUsd },
            variantUsed = variant,
            authHeaderIncluded = authIncluded,
            reviewStatusMessage = reviewMessage,
            workSyncJobName = workName,
          ),
        ),
      )
    }
  }
}

/** All RoastOps state transitions and asynchronous work use the canonical Ekam 1.0 DSL. */
private fun EkamStoreBuilder<
  RoastOpsContract.State,
  RoastOpsContract.Intent,
  RoastOpsContract.Effect,
>.roastOpsHandlers(platform: EkamPlatform) {
  on<RoastOpsContract.Intent.SearchChanged> { intent ->
    val roast = state.activeRoastFilter
    reduce { copy(searchQuery = intent.query, catalog = catalog.beginInitial()) }
    runAsync(
      key = "catalog",
      policy = ConcurrencyPolicy.Latest,
      onFailure = { failure ->
        RoastOpsContract.Intent.CatalogLoadFailed(
          EkamError("CATALOG_LOAD_FAILED", failure.message ?: "Unable to load catalog", cause = failure),
          isAppend = false,
        )
      },
    ) { fetchCatalog(platform, intent.query, roast, null) }
  }

  on<RoastOpsContract.Intent.RoastFilterSelected> { intent ->
    val query = state.searchQuery
    reduce { copy(activeRoastFilter = intent.roast, catalog = catalog.beginInitial()) }
    runAsync(
      key = "catalog",
      policy = com.ekam.mvi.core.ConcurrencyPolicy.Latest,
      onFailure = { failure ->
        RoastOpsContract.Intent.CatalogLoadFailed(
          EkamError("CATALOG_LOAD_FAILED", failure.message ?: "Unable to load catalog", cause = failure),
          isAppend = false,
        )
      },
    ) { fetchCatalog(platform, query, intent.roast, null) }
  }

  on<RoastOpsContract.Intent.RetryCatalog> {
    val query = state.searchQuery
    val roast = state.activeRoastFilter
    reduce { copy(catalog = catalog.beginInitial()) }
    runAsync(
      key = "catalog",
      policy = com.ekam.mvi.core.ConcurrencyPolicy.Latest,
      onFailure = { failure ->
        RoastOpsContract.Intent.CatalogLoadFailed(
          EkamError("CATALOG_LOAD_FAILED", failure.message ?: "Unable to load catalog", cause = failure),
          isAppend = false,
        )
      },
    ) { fetchCatalog(platform, query, roast, null) }
  }

  on<RoastOpsContract.Intent.LoadNextPage> {
    if (state.catalog.canLoadMore) {
      val query = state.searchQuery
      val roast = state.activeRoastFilter
      val cursor = state.catalog.nextCursor
      reduce { copy(catalog = catalog.beginAppend()) }
      runAsync(
        key = "catalog",
        policy = com.ekam.mvi.core.ConcurrencyPolicy.Latest,
        onFailure = { failure ->
          RoastOpsContract.Intent.CatalogLoadFailed(
            EkamError("CATALOG_PAGE_FAILED", failure.message ?: "Unable to load more catalog items", cause = failure),
            isAppend = true,
          )
        },
      ) { fetchCatalog(platform, query, roast, cursor) }
    }
  }

  on<RoastOpsContract.Intent.CatalogPageLoaded> { intent ->
    reduce {
      val nextCatalog = if (intent.isAppend) {
        catalog.onAppendLoaded(intent.items, intent.nextCursor)
      } else {
        catalog.onInitialLoaded(intent.items, intent.nextCursor)
      }
      copy(catalog = nextCatalog)
    }
  }

  on<RoastOpsContract.Intent.CatalogLoadFailed> { intent ->
    reduce { copy(catalog = catalog.onFailure(intent.error, intent.isAppend)) }
  }

  on<RoastOpsContract.Intent.BeanClicked> { intent ->
    val grind = state.selectedGrind
    reduce {
      copy(
        step = RoastOpsScreenStep.Detail,
        selectedBean = intent.bean,
        aiBaristaTip = null,
        isLoadingAiTip = aiNotesEnabled,
      )
    }
    if (state.aiNotesEnabled) {
      runAsync(
        key = "ai-barista-tip",
        policy = com.ekam.mvi.core.ConcurrencyPolicy.Latest,
        onFailure = { failure ->
          RoastOpsContract.Intent.AiTipLoaded(
            "Brew tip unavailable: ${failure.message ?: "AI service unavailable"}",
            "Fallback",
          )
        },
      ) { generateBaristaTip(platform, intent.bean, grind) }
    }
  }

  on<RoastOpsContract.Intent.GrindSelected> { intent ->
    val bean = state.selectedBean
    reduce { copy(selectedGrind = intent.grind, isLoadingAiTip = bean != null && aiNotesEnabled) }
    if (bean != null && state.aiNotesEnabled) {
      runAsync(
        key = "ai-barista-tip",
        policy = com.ekam.mvi.core.ConcurrencyPolicy.Latest,
        onFailure = { failure ->
          RoastOpsContract.Intent.AiTipLoaded(
            "Brew tip unavailable: ${failure.message ?: "AI service unavailable"}",
            "Fallback",
          )
        },
      ) { generateBaristaTip(platform, bean, intent.grind) }
    }
  }

  on<RoastOpsContract.Intent.WeightSelected> { intent ->
    reduce { copy(selectedWeight = intent.weight) }
  }

  on<RoastOpsContract.Intent.RequestAiBaristaTip> {
    val bean = state.selectedBean
    if (bean != null) {
      val grind = state.selectedGrind
      reduce { copy(isLoadingAiTip = true) }
      runAsync(
        key = "ai-barista-tip",
        policy = com.ekam.mvi.core.ConcurrencyPolicy.Latest,
        onFailure = { failure ->
          RoastOpsContract.Intent.AiTipLoaded(
            "Brew tip unavailable: ${failure.message ?: "AI service unavailable"}",
            "Fallback",
          )
        },
      ) { generateBaristaTip(platform, bean, grind) }
    }
  }

  on<RoastOpsContract.Intent.AiTipLoaded> { intent ->
    reduce { copy(aiBaristaTip = intent.tip, aiTipEngine = intent.engine, isLoadingAiTip = false) }
  }

  on<RoastOpsContract.Intent.AddConfiguredBeanToCart> {
    val bean = state.selectedBean
    if (bean != null) {
      val grind = state.selectedGrind
      val weight = state.selectedWeight
      runAsync(
        key = "cart-mutations",
        policy = com.ekam.mvi.core.ConcurrencyPolicy.Sequential,
        onFailure = { failure ->
          RoastOpsContract.Intent.CartMutationFailed(failure.message ?: "Unable to add item to cart")
        },
      ) {
        delay(60L)
        val lineId = "${bean.id}_${grind.name}_${weight.name}"
        send(
          RoastOpsContract.Intent.CartLineConfirmed(
            CartLine(lineId, bean, grind, weight, quantity = 1),
          ),
        )
      }
    }
  }

  on<RoastOpsContract.Intent.CartLineConfirmed> { intent ->
    val existing = state.cart.firstOrNull { it.id == intent.line.id }
    val nextCart = if (existing != null) {
      state.cart.map { if (it.id == existing.id) it.copy(quantity = it.quantity + 1) else it }
    } else {
      state.cart + intent.line
    }
    reduce { copy(cart = nextCart) }
    effect(RoastOpsContract.Effect.ShowSnackbar("Added ${intent.line.bean.name} (${intent.line.weight.label}) to cart"))
  }

  on<RoastOpsContract.Intent.CartMutationFailed> { intent ->
    effect(RoastOpsContract.Effect.ShowSnackbar(intent.message))
  }

  on<RoastOpsContract.Intent.IncrementCartLine> { intent ->
    reduce {
      copy(cart = cart.map { if (it.id == intent.lineId) it.copy(quantity = it.quantity + 1) else it })
    }
  }

  on<RoastOpsContract.Intent.DecrementCartLine> { intent ->
    reduce {
      copy(
        cart = cart.mapNotNull { line ->
          if (line.id != intent.lineId) line else if (line.quantity > 1) line.copy(quantity = line.quantity - 1) else null
        },
      )
    }
  }

  on<RoastOpsContract.Intent.OpenCart> {
    reduce { copy(step = RoastOpsScreenStep.Cart, checkoutError = null) }
    runAsync(key = "checkout-exposure") {
      val assignment = platform.experiments.evaluate(RoastOpsExperiments.CheckoutCta, trackExposure = true)
      send(RoastOpsContract.Intent.CheckoutExperimentUpdated(assignment.variant))
    }
  }

  on<RoastOpsContract.Intent.BackToCatalog> {
    reduce { copy(step = RoastOpsScreenStep.Catalog, checkoutError = null) }
  }

  on<RoastOpsContract.Intent.PlaceOrderClicked> {
    val cart = state.cart
    val variant = state.checkoutVariant
    if (cart.isNotEmpty() && !state.isSubmittingOrder) {
      reduce { copy(isSubmittingOrder = true, checkoutError = null) }
      runAsync(
        key = "checkout-submit",
        policy = com.ekam.mvi.core.ConcurrencyPolicy.Drop,
        onFailure = { failure ->
          RoastOpsContract.Intent.OrderFailed(failure.message ?: "Unexpected checkout error")
        },
      ) {
        submitOrder(platform, cart, variant)
      }
    }
  }

  on<RoastOpsContract.Intent.OrderSucceeded> { intent ->
    reduce {
      copy(
        isSubmittingOrder = false,
        cart = emptyList(),
        lastReceipt = intent.receipt,
        step = RoastOpsScreenStep.Receipt,
      )
    }
    effect(RoastOpsContract.Effect.OrderCompletedHaptic(intent.receipt.orderId))
    effect(RoastOpsContract.Effect.ShowSnackbar("Order ${intent.receipt.orderId} confirmed!"))
  }

  on<RoastOpsContract.Intent.OrderFailed> { intent ->
    reduce { copy(isSubmittingOrder = false, checkoutError = intent.message) }
    effect(RoastOpsContract.Effect.ShowSnackbar(intent.message))
  }

  on<RoastOpsContract.Intent.ConnectivityUpdated> { intent ->
    val shouldReload = state.isOffline && !intent.isOffline &&
      state.catalog.initialLoad is com.ekam.mvi.core.Loadable.Failure
    val query = state.searchQuery
    val roast = state.activeRoastFilter
    reduce {
      copy(
        isOffline = intent.isOffline,
        catalog = if (shouldReload) catalog.beginInitial() else catalog,
      )
    }
    if (shouldReload) {
      runAsync(
        key = "catalog",
        policy = com.ekam.mvi.core.ConcurrencyPolicy.Latest,
        onFailure = { failure ->
          RoastOpsContract.Intent.CatalogLoadFailed(
            EkamError("CATALOG_LOAD_FAILED", failure.message ?: "Unable to load catalog", cause = failure),
            isAppend = false,
          )
        },
      ) { fetchCatalog(platform, query, roast, null) }
    }
  }

  on<RoastOpsContract.Intent.FlagsUpdated> { intent ->
    reduce { copy(aiNotesEnabled = intent.aiNotesEnabled, expressBadgeEnabled = intent.expressBadgeEnabled) }
  }

  on<RoastOpsContract.Intent.CheckoutExperimentUpdated> { intent ->
    reduce { copy(checkoutVariant = intent.variant) }
  }

  on<RoastOpsContract.Intent.UpdateChildStateChanged> { intent ->
    reduce { copy(updateState = intent.state) }
  }

  on<RoastOpsContract.Intent.TriggerAppUpdate> { }
  on<RoastOpsContract.Intent.CompleteAppUpdate> { }
  on<RoastOpsContract.Intent.DismissUpdateBanner> { }
}

/**
 * Composes the parent `RoastOpsStore` together with its two child stores (`filterChildStore` and
 * `appUpdateChildStore`) and reactive `WhileSubscribed` event sources for connectivity, feature
 * flags, and checkout A/B experiments.
 *
 * @property platform Shared [EkamPlatform] dependency container.
 * @param scope Parent [CoroutineScope] (typically `viewModelScope`) controlling store lifetime.
 * @param initialState Optional restored state snapshot hydrated via [RoastOpsStateSaver].
 */
class RoastOpsStoreHolder(
  val platform: EkamPlatform,
  scope: CoroutineScope,
  initialState: RoastOpsContract.State = RoastOpsContract.State(),
  observers: List<StoreObserver> = emptyList(),
) {
  private val runtime = EkamRuntime(
    dispatchers = platform.dispatchers,
    clock = platform.clock,
    observers = observers,
  )
  /** Child store created with the Tier-1 `ekamStore` DSL managing roast filter selection. */
  val filterChildStore = ekamStore<FilterChildState, FilterChildIntent>(
    name = "RoastOpsFilterChild",
    initialState = FilterChildState(initialState.activeRoastFilter),
    scope = scope,
    runtime = runtime,
  ) {
    on<FilterChildIntent.Select> { intent ->
      reduce { copy(selectedRoast = intent.roast) }
    }
  }

  val appUpdateChildStore = createAppUpdateChildStore(
    updater = platform.appUpdater,
    scope = scope,
    autoCheck = true,
    runtime = runtime,
  )

  val store: EkamStore<RoastOpsContract.State, RoastOpsContract.Intent, RoastOpsContract.Effect> =
    ekamStore<RoastOpsContract.State, RoastOpsContract.Intent, RoastOpsContract.Effect>(
      name = "RoastOpsStore",
      initialState = initialState.copy(catalog = initialState.catalog.beginInitial()),
      scope = scope,
      runtime = EkamRuntime(dispatchers = platform.dispatchers, clock = platform.clock),
      eventSources = listOf(
        eventSource("connectivity", SubscriptionMode.WhileSubscribed(2_000L)) {
          platform.connectivity.status.map { RoastOpsContract.Intent.ConnectivityUpdated(it is ConnectivityStatus.Offline) }
        },
        eventSource("feature_flags", SubscriptionMode.WhileSubscribed(2_000L)) {
          combine(
            platform.featureFlags.observeFlag(RoastOpsFlags.AiBaristaNotes),
            platform.featureFlags.observeFlag(RoastOpsFlags.ExpressRoastBadge),
          ) { aiNotes, express -> RoastOpsContract.Intent.FlagsUpdated(aiNotes, express) }
        },
        eventSource("checkout_experiment", SubscriptionMode.WhileSubscribed(2_000L)) {
          platform.experiments.observe(RoastOpsExperiments.CheckoutCta, trackExposure = false).map {
            RoastOpsContract.Intent.CheckoutExperimentUpdated(it.variant)
          }
        },
      ),
    ) {
      roastOpsHandlers(platform)
    }.also { parent ->
      parent.connectChildStore(
        child = filterChildStore,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { childState ->
          if (childState.selectedRoast != parent.state.value.activeRoastFilter) {
            RoastOpsContract.Intent.RoastFilterSelected(childState.selectedRoast)
          } else null
        },
        mapEffectToParentIntent = { null },
      )
      parent.connectChildStore(
        child = appUpdateChildStore,
        ownership = ChildStoreOwnership.OWNED,
        mapStateToParentIntent = { RoastOpsContract.Intent.UpdateChildStateChanged(it) },
        mapEffectToParentIntent = { null },
      )
    }.also { it.dispatch(RoastOpsContract.Intent.RetryCatalog) }


  /** Dispatches a roast level selection into [filterChildStore], which projects into [store]. */
  fun selectRoastFilter(roast: RoastLevel) {
    filterChildStore.dispatch(FilterChildIntent.Select(roast))
  }

  /** Starts an in-app update flow on [appUpdateChildStore] using [mode]. */
  fun startUpdate(mode: com.ekam.mvi.platform.UpdateMode) {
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

  /** Closes the parent store and cancels all connected child stores and event sources. */
  fun close() {
    store.close()
  }
}
