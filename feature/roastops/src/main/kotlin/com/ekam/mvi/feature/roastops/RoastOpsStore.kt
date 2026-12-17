package com.ekam.mvi.feature.roastops

import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.EffectHandler
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.NoEffect
import com.ekam.mvi.core.Reducer
import com.ekam.mvi.core.SubscriptionMode
import com.ekam.mvi.core.Transition
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.core.eventSource
import com.ekam.mvi.core.noChange
import com.ekam.mvi.core.transition
import com.ekam.mvi.core.withCommand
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
import kotlinx.coroutines.CancellationException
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
 * Pure, synchronous MVI [Reducer] for the RoastOps feature.
 *
 * Transforms [RoastOpsContract.State] deterministically in response to [RoastOpsContract.Intent]
 * values and declares side-effect [RoastOpsContract.Command]s and one-shot [RoastOpsContract.Effect]s
 * without performing any I/O or coroutine launches.
 */
internal class RoastOpsReducer :
  Reducer<RoastOpsContract.State, RoastOpsContract.Intent, RoastOpsContract.Command, RoastOpsContract.Effect> {
  override fun reduce(
    state: RoastOpsContract.State,
    intent: RoastOpsContract.Intent,
  ): Transition<RoastOpsContract.State, RoastOpsContract.Command, RoastOpsContract.Effect> = when (intent) {
    is RoastOpsContract.Intent.SearchChanged -> {
      val next = state.copy(searchQuery = intent.query, catalog = state.catalog.beginInitial())
      next.withCommand(RoastOpsContract.Command.FetchCatalog(intent.query, state.activeRoastFilter, cursor = null))
    }

    is RoastOpsContract.Intent.RoastFilterSelected -> {
      val next = state.copy(activeRoastFilter = intent.roast, catalog = state.catalog.beginInitial())
      next.withCommand(RoastOpsContract.Command.FetchCatalog(state.searchQuery, intent.roast, cursor = null))
    }

    RoastOpsContract.Intent.RetryCatalog -> {
      val next = state.copy(catalog = state.catalog.beginInitial())
      next.withCommand(RoastOpsContract.Command.FetchCatalog(state.searchQuery, state.activeRoastFilter, cursor = null))
    }

    RoastOpsContract.Intent.LoadNextPage -> {
      if (!state.catalog.canLoadMore) {
        state.noChange()
      } else {
        state.copy(catalog = state.catalog.beginAppend())
          .withCommand(RoastOpsContract.Command.FetchCatalog(state.searchQuery, state.activeRoastFilter, state.catalog.nextCursor))
      }
    }

    is RoastOpsContract.Intent.CatalogPageLoaded -> {
      val nextCatalog = if (intent.isAppend) {
        state.catalog.onAppendLoaded(intent.items, intent.nextCursor)
      } else {
        state.catalog.onInitialLoaded(intent.items, intent.nextCursor)
      }
      state.copy(catalog = nextCatalog).noChange()
    }

    is RoastOpsContract.Intent.CatalogLoadFailed ->
      state.copy(catalog = state.catalog.onFailure(intent.error, intent.isAppend)).noChange()

    is RoastOpsContract.Intent.BeanClicked -> {
      val next = state.copy(
        step = RoastOpsScreenStep.Detail,
        selectedBean = intent.bean,
        aiBaristaTip = null,
        isLoadingAiTip = state.aiNotesEnabled,
      )
      if (state.aiNotesEnabled) {
        next.withCommand(RoastOpsContract.Command.GenerateAiBaristaTip(intent.bean, state.selectedGrind))
      } else {
        next.noChange()
      }
    }

    is RoastOpsContract.Intent.GrindSelected -> {
      val bean = state.selectedBean
      val next = state.copy(selectedGrind = intent.grind, isLoadingAiTip = bean != null && state.aiNotesEnabled)
      if (bean != null && state.aiNotesEnabled) {
        next.withCommand(RoastOpsContract.Command.GenerateAiBaristaTip(bean, intent.grind))
      } else {
        next.noChange()
      }
    }

    is RoastOpsContract.Intent.WeightSelected ->
      state.copy(selectedWeight = intent.weight).noChange()

    RoastOpsContract.Intent.RequestAiBaristaTip -> {
      val bean = state.selectedBean ?: return@reduce state.noChange()
      state.copy(isLoadingAiTip = true)
        .withCommand(RoastOpsContract.Command.GenerateAiBaristaTip(bean, state.selectedGrind))
    }

    is RoastOpsContract.Intent.AiTipLoaded ->
      state.copy(aiBaristaTip = intent.tip, aiTipEngine = intent.engine, isLoadingAiTip = false).noChange()

    RoastOpsContract.Intent.AddConfiguredBeanToCart -> {
      val bean = state.selectedBean ?: return@reduce state.noChange()
      state.withCommand(RoastOpsContract.Command.PersistCartAdd(bean, state.selectedGrind, state.selectedWeight))
    }

    is RoastOpsContract.Intent.CartLineConfirmed -> {
      val existing = state.cart.firstOrNull { it.id == intent.line.id }
      val nextCart = if (existing != null) {
        state.cart.map { if (it.id == existing.id) it.copy(quantity = it.quantity + 1) else it }
      } else {
        state.cart + intent.line
      }
      transition(
        state = state.copy(cart = nextCart),
        effects = listOf(RoastOpsContract.Effect.ShowSnackbar("Added ${intent.line.bean.name} (${intent.line.weight.label}) to cart")),
      )
    }

    is RoastOpsContract.Intent.IncrementCartLine ->
      state.copy(
        cart = state.cart.map { if (it.id == intent.lineId) it.copy(quantity = it.quantity + 1) else it },
      ).noChange()

    is RoastOpsContract.Intent.DecrementCartLine ->
      state.copy(
        cart = state.cart.mapNotNull { line ->
          if (line.id != intent.lineId) line
          else if (line.quantity > 1) line.copy(quantity = line.quantity - 1)
          else null
        },
      ).noChange()

    RoastOpsContract.Intent.OpenCart ->
      state.copy(step = RoastOpsScreenStep.Cart, checkoutError = null)
        .withCommand(RoastOpsContract.Command.EvaluateCheckoutExposure)

    RoastOpsContract.Intent.BackToCatalog ->
      state.copy(step = RoastOpsScreenStep.Catalog, checkoutError = null).noChange()

    RoastOpsContract.Intent.PlaceOrderClicked -> {
      if (state.cart.isEmpty() || state.isSubmittingOrder) {
        state.noChange()
      } else {
        state.copy(isSubmittingOrder = true, checkoutError = null)
          .withCommand(RoastOpsContract.Command.SubmitOrder(state.cart, state.checkoutVariant))
      }
    }

    is RoastOpsContract.Intent.OrderSucceeded ->
      transition(
        state = state.copy(
          isSubmittingOrder = false,
          cart = emptyList(),
          lastReceipt = intent.receipt,
          step = RoastOpsScreenStep.Receipt,
        ),
        effects = listOf(
          RoastOpsContract.Effect.OrderCompletedHaptic(intent.receipt.orderId),
          RoastOpsContract.Effect.ShowSnackbar("Order ${intent.receipt.orderId} confirmed!"),
        ),
      )

    is RoastOpsContract.Intent.OrderFailed ->
      transition(
        state = state.copy(isSubmittingOrder = false, checkoutError = intent.message),
        effects = listOf(RoastOpsContract.Effect.ShowSnackbar(intent.message)),
      )

    is RoastOpsContract.Intent.ConnectivityUpdated -> {
      val wasOffline = state.isOffline
      val next = state.copy(isOffline = intent.isOffline)
      if (wasOffline && !intent.isOffline && state.catalog.initialLoad is com.ekam.mvi.core.Loadable.Failure) {
        next.copy(catalog = next.catalog.beginInitial())
          .withCommand(RoastOpsContract.Command.FetchCatalog(state.searchQuery, state.activeRoastFilter, null))
      } else {
        next.noChange()
      }
    }

    is RoastOpsContract.Intent.FlagsUpdated ->
      state.copy(
        aiNotesEnabled = intent.aiNotesEnabled,
        expressBadgeEnabled = intent.expressBadgeEnabled,
      ).noChange()

    is RoastOpsContract.Intent.CheckoutExperimentUpdated ->
      state.copy(checkoutVariant = intent.variant).noChange()

    is RoastOpsContract.Intent.UpdateChildStateChanged ->
      state.copy(updateState = intent.state).noChange()

    is RoastOpsContract.Intent.TriggerAppUpdate,
    RoastOpsContract.Intent.CompleteAppUpdate,
    RoastOpsContract.Intent.DismissUpdateBanner -> state.noChange()
  }
}

/**
 * Side-effect executor for [RoastOpsContract.Command] backed exclusively by vendor-neutral
 * [EkamPlatform] ports (HTTP client, on-device AI, experiments, work scheduler, and in-app review).
 *
 * @param platform Shared [EkamPlatform] service container.
 */
internal class RoastOpsEffectHandler(
  private val platform: EkamPlatform,
) : EffectHandler<RoastOpsContract.Command, RoastOpsContract.Intent> {

  override suspend fun handle(
    command: RoastOpsContract.Command,
    emit: suspend (RoastOpsContract.Intent) -> Unit,
  ) {
    when (command) {
      is RoastOpsContract.Command.FetchCatalog -> {
        val resp = platform.httpClient.execute(
          EkamHttpRequest(
            url = "ekam://roastops/catalog?q=${command.query}&roast=${command.roast.name}&cursor=${command.cursor.orEmpty()}",
            method = EkamHttpMethod.GET,
          ),
        )
        when (resp) {
          is EkamResult.Success -> {
            val (items, nextCursor) = RoastOpsCatalogData.query(command.query, command.roast, command.cursor)
            emit(RoastOpsContract.Intent.CatalogPageLoaded(items, nextCursor, isAppend = command.cursor != null))
          }
          is EkamResult.Failure -> {
            emit(RoastOpsContract.Intent.CatalogLoadFailed(resp.error, isAppend = command.cursor != null))
          }
        }
      }

      is RoastOpsContract.Command.PersistCartAdd -> {
        delay(60L)
        val lineId = "${command.bean.id}_${command.grind.name}_${command.weight.name}"
        emit(
          RoastOpsContract.Intent.CartLineConfirmed(
            CartLine(lineId, command.bean, command.grind, command.weight, quantity = 1),
          ),
        )
      }

      is RoastOpsContract.Command.GenerateAiBaristaTip -> {
        val prompt = "Barista brew tip for ${command.bean.name} (${command.bean.origin}, ${command.bean.roast.label} roast, notes: ${command.bean.tastingNotes}) prepared as ${command.grind.label}."
        when (val res = platform.onDeviceAi.generateText(OnDevicePromptRequest(prompt = prompt))) {
          is EkamResult.Success -> emit(RoastOpsContract.Intent.AiTipLoaded(res.value.text, res.value.engineName))
          is EkamResult.Failure -> emit(RoastOpsContract.Intent.AiTipLoaded("Brew tip unavailable offline: ${res.error.message}", "Fallback"))
        }
      }

      RoastOpsContract.Command.EvaluateCheckoutExposure -> {
        val assignment = platform.experiments.evaluate(RoastOpsExperiments.CheckoutCta, trackExposure = true)
        emit(RoastOpsContract.Intent.CheckoutExperimentUpdated(assignment.variant))
      }

      is RoastOpsContract.Command.SubmitOrder -> {
        delay(350L)
        val res = platform.httpClient.execute(
          EkamHttpRequest(
            url = "ekam://roastops/orders",
            method = EkamHttpMethod.POST,
            body = """{"items":${command.cart.sumOf { it.quantity }},"variant":"${command.variant.name}"}""",
          ),
        )
        when (res) {
          is EkamResult.Success -> {
            val orderId = "RO-${(platform.clock.nowEpochMillis() % 90000L) + 10000L}"
            val workName = "sync_receipt_$orderId"
            platform.workScheduler.enqueueUnique(
              EkamWorkRequest(
                uniqueName = workName,
                taskType = "OrderReceiptSync",
                payload = mapOf("orderId" to orderId, "variant" to command.variant.name),
              ),
            )
            val reviewMsg = when (val rev = platform.appReviewer.recordQualifyingAction("checkout_completed")) {
              is ReviewPromptResult.Triggered -> "In-App Review triggered (${rev.totalQualifyingActions} orders)"
              is ReviewPromptResult.ThrottledMinActions -> "Review throttled (${rev.currentActions}/${rev.requiredActions} orders)"
              is ReviewPromptResult.ThrottledCooldown -> "Review in cooldown (${rev.remainingHours}h left)"
            }
            val authIncluded = platform.demoHttpClient?.lastCapturedHeaders?.value?.containsKey("Authorization") == true
            emit(
              RoastOpsContract.Intent.OrderSucceeded(
                OrderReceipt(
                  orderId = orderId,
                  itemCount = command.cart.sumOf { it.quantity },
                  totalUsd = command.cart.sumOf { it.lineTotalUsd },
                  variantUsed = command.variant,
                  authHeaderIncluded = authIncluded,
                  reviewStatusMessage = reviewMsg,
                  workSyncJobName = workName,
                ),
              ),
            )
          }
          is EkamResult.Failure -> {
            emit(RoastOpsContract.Intent.OrderFailed(res.error.message))
          }
        }
      }
    }
  }

  override fun onError(command: RoastOpsContract.Command, throwable: Throwable): RoastOpsContract.Intent =
    RoastOpsContract.Intent.OrderFailed(throwable.message ?: "Unexpected checkout error")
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
) {
  /** Child store created with the Tier-1 `ekamStore` DSL managing roast filter selection. */
  val filterChildStore = ekamStore<FilterChildState, FilterChildIntent, NoEffect>(
    name = "RoastOpsFilterChild",
    initialState = FilterChildState(initialState.activeRoastFilter),
    scope = scope,
    runtime = EkamRuntime(dispatchers = platform.dispatchers, clock = platform.clock),
  ) {
    on<FilterChildIntent.Select> { intent ->
      reduce { copy(selectedRoast = intent.roast) }
    }
  }

  val appUpdateChildStore = createAppUpdateChildStore(
    updater = platform.appUpdater,
    scope = scope,
    autoCheck = true,
  )

  private val reducer = RoastOpsReducer()
  private val handler = RoastOpsEffectHandler(platform)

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
      on<RoastOpsContract.Intent> { intent ->
        val transition = reducer.reduce(state, intent)
        reduce { transition.state }
        transition.effects.forEach(::effect)
        transition.commands.forEach { command ->
          runAsync(key = command.concurrencyKey, policy = command.concurrencyPolicy, retryPolicy = command.retryPolicy) {
            try {
              handler.handle(command) { result -> send(result) }
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (failure: Exception) {
              handler.onError(command, failure)?.let { send(it) }
            }
          }
        }
      }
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
