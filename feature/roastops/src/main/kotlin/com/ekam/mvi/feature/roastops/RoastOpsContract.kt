package com.ekam.mvi.feature.roastops

import androidx.annotation.DrawableRes
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamCommand
import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.PagedState
import com.ekam.mvi.core.RetryPolicy
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.platform.AnalyticsEvent
import com.ekam.mvi.platform.AppUpdateContract
import com.ekam.mvi.platform.BooleanFlag
import com.ekam.mvi.platform.EkamExperiment
import com.ekam.mvi.platform.TrackableIntent
import com.ekam.mvi.platform.UpdateMode

enum class RoastLevel(val label: String) {
  All("All Roasts"),
  Light("Light"),
  Medium("Medium"),
  Dark("Dark"),
}

enum class GrindOption(val label: String) {
  WholeBean("Whole Bean"),
  PourOver("Pour-Over"),
  Espresso("Espresso"),
  FrenchPress("French Press"),
}

enum class BagWeight(val label: String, val multiplier: Double) {
  G250("250g", 1.0),
  G500("500g", 1.85),
  KG1("1kg", 3.4),
}

enum class CheckoutCtaVariant(val label: String, val ctaText: String, val badge: String) {
  Control("Control", "Place Order", "A/B: Control"),
  ExpressBadge("Express", "Express Roast Checkout", "A/B: Express Badge"),
  SocialProof("Social Proof", "Order Fresh Batch • 4.9★", "A/B: Social Proof"),
}

data class CoffeeBean(
  val id: String,
  val name: String,
  val origin: String,
  val roast: RoastLevel,
  val tastingNotes: String,
  val elevation: String,
  val basePriceUsd: Double,
  val isFeaturedLight: Boolean = false,
)

data class CartLine(
  val id: String,
  val bean: CoffeeBean,
  val grind: GrindOption,
  val weight: BagWeight,
  val quantity: Int,
) {
  val lineTotalUsd: Double
    get() = bean.basePriceUsd * weight.multiplier * quantity
}

data class OrderReceipt(
  val orderId: String,
  val itemCount: Int,
  val totalUsd: Double,
  val variantUsed: CheckoutCtaVariant,
  val authHeaderIncluded: Boolean,
  val reviewStatusMessage: String,
  val workSyncJobName: String,
)

data class RoastOpsAssets(
  @DrawableRes val heroBannerRes: Int,
  @DrawableRes val ethiopiaBeanRes: Int,
  @DrawableRes val colombiaEspressoRes: Int,
)

object RoastOpsFlags {
  val AiBaristaNotes = BooleanFlag(
    key = "roastops_ai_barista_notes",
    defaultValue = true,
    description = "Enable on-device AI barista brew tips on RoastOps Bean Detail.",
  )
  val ExpressRoastBadge = BooleanFlag(
    key = "roastops_express_roast_badge",
    defaultValue = true,
    description = "Show same-day roast dispatch badge on catalog cards.",
  )
}

object RoastOpsExperiments {
  val CheckoutCta = EkamExperiment(
    key = "roastops_checkout_cta_v1",
    variants = CheckoutCtaVariant.entries,
    defaultVariant = CheckoutCtaVariant.Control,
    description = "Multivariate checkout CTA copy & social proof test.",
  )
}

enum class RoastOpsScreenStep { Catalog, Detail, Cart, Receipt }

/**
 * Self-contained 3-file feature contract (ADR-010 LLM-First Design).
 * All State, Intent, Command, and Effect types live in one predictable namespace.
 */
object RoastOpsContract {

  data class State(
    val step: RoastOpsScreenStep = RoastOpsScreenStep.Catalog,
    val searchQuery: String = "",
    val activeRoastFilter: RoastLevel = RoastLevel.All,
    val catalog: PagedState<CoffeeBean> = PagedState(),
    val selectedBean: CoffeeBean? = null,
    val selectedGrind: GrindOption = GrindOption.PourOver,
    val selectedWeight: BagWeight = BagWeight.G250,
    val cart: List<CartLine> = emptyList(),
    val isSubmittingOrder: Boolean = false,
    val checkoutError: String? = null,
    val lastReceipt: OrderReceipt? = null,
    val isOffline: Boolean = false,
    val aiNotesEnabled: Boolean = true,
    val expressBadgeEnabled: Boolean = true,
    val checkoutVariant: CheckoutCtaVariant = CheckoutCtaVariant.Control,
    val aiBaristaTip: String? = null,
    val aiTipEngine: String? = null,
    val isLoadingAiTip: Boolean = false,
    val updateState: AppUpdateContract.State = AppUpdateContract.State(),
  ) : EkamState {
    val totalCartItems: Int get() = cart.sumOf { it.quantity }
    val cartTotalUsd: Double get() = cart.sumOf { it.lineTotalUsd }
  }

  sealed interface Intent : EkamIntent {
    // User actions
    data class SearchChanged(val query: String) : Intent
    data class RoastFilterSelected(val roast: RoastLevel) : Intent
    data object LoadNextPage : Intent
    data object RetryCatalog : Intent

    data class BeanClicked(val bean: CoffeeBean) : Intent, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("roastops_bean_opened", mapOf("bean_id" to bean.id, "origin" to bean.origin))
    }

    data class GrindSelected(val grind: GrindOption) : Intent
    data class WeightSelected(val weight: BagWeight) : Intent
    data object RequestAiBaristaTip : Intent, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("roastops_ai_tip_requested")
    }

    data object AddConfiguredBeanToCart : Intent, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("roastops_add_to_cart")
    }

    data class IncrementCartLine(val lineId: String) : Intent
    data class DecrementCartLine(val lineId: String) : Intent
    data object OpenCart : Intent
    data object BackToCatalog : Intent

    data object PlaceOrderClicked : Intent, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("roastops_checkout_tapped")
    }

    // Update banner delegation
    data class TriggerAppUpdate(val mode: UpdateMode = UpdateMode.Flexible) : Intent
    data object CompleteAppUpdate : Intent
    data object DismissUpdateBanner : Intent

    // Internal async results & reactive EventSource pushes
    data class CatalogPageLoaded(val items: List<CoffeeBean>, val nextCursor: String?, val isAppend: Boolean) : Intent
    data class CatalogLoadFailed(val error: EkamError, val isAppend: Boolean) : Intent
    data class CartLineConfirmed(val line: CartLine) : Intent
    data class OrderSucceeded(val receipt: OrderReceipt) : Intent
    data class OrderFailed(val message: String) : Intent
    data class AiTipLoaded(val tip: String, val engine: String) : Intent
    data class ConnectivityUpdated(val isOffline: Boolean) : Intent
    data class FlagsUpdated(val aiNotesEnabled: Boolean, val expressBadgeEnabled: Boolean) : Intent
    data class CheckoutExperimentUpdated(val variant: CheckoutCtaVariant) : Intent
    data class UpdateChildStateChanged(val state: AppUpdateContract.State) : Intent
  }

  sealed interface Command : EkamCommand {
    data class FetchCatalog(val query: String, val roast: RoastLevel, val cursor: String?) : Command {
      override val concurrencyPolicy: ConcurrencyPolicy =
        if (cursor == null) ConcurrencyPolicy.Latest else ConcurrencyPolicy.Drop
      override val concurrencyKey: String =
        if (cursor == null) "roastops_search" else "roastops_next_page"
    }

    data class PersistCartAdd(val bean: CoffeeBean, val grind: GrindOption, val weight: BagWeight) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Sequential
      override val concurrencyKey = "roastops_cart_mutation"
    }

    data class SubmitOrder(
      val cart: List<CartLine>,
      val variant: CheckoutCtaVariant,
    ) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "roastops_checkout_submit"
      override val retryPolicy = RetryPolicy(maxAttempts = 2, initialDelayMs = 150L)
    }

    data class GenerateAiBaristaTip(val bean: CoffeeBean, val grind: GrindOption) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val concurrencyKey = "roastops_ai_tip"
    }

    data object EvaluateCheckoutExposure : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val concurrencyKey = "roastops_ab_exposure"
    }
  }

  sealed interface Effect : EkamEffect {
    data class ShowSnackbar(val message: String) : Effect
    data class OrderCompletedHaptic(val orderId: String) : Effect
  }
}

/** Explicit, R8-safe SavedStateHandle persistence adapter (ADR-004). */
object RoastOpsStateSaver : StateSaver<RoastOpsContract.State> {
  override fun save(state: RoastOpsContract.State): Map<String, Any?> = mapOf(
    "searchQuery" to state.searchQuery,
    "roastFilter" to state.activeRoastFilter.name,
    "step" to state.step.name,
    "grind" to state.selectedGrind.name,
    "weight" to state.selectedWeight.name,
  )

  override fun restore(saved: Map<String, Any?>, fallback: RoastOpsContract.State): RoastOpsContract.State {
    val query = saved["searchQuery"] as? String ?: fallback.searchQuery
    val roastName = saved["roastFilter"] as? String
    val roast = RoastLevel.entries.firstOrNull { it.name == roastName } ?: fallback.activeRoastFilter
    val grindName = saved["grind"] as? String
    val grind = GrindOption.entries.firstOrNull { it.name == grindName } ?: fallback.selectedGrind
    val weightName = saved["weight"] as? String
    val weight = BagWeight.entries.firstOrNull { it.name == weightName } ?: fallback.selectedWeight
    return fallback.copy(
      searchQuery = query,
      activeRoastFilter = roast,
      selectedGrind = grind,
      selectedWeight = weight,
    )
  }
}
