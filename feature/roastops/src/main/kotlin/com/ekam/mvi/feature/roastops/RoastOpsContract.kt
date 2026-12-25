package com.ekam.mvi.feature.roastops

import androidx.annotation.DrawableRes
import com.ekam.mvi.core.PagedState
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.platform.AnalyticsEvent
import com.ekam.mvi.platform.AppUpdateContract
import com.ekam.mvi.platform.BooleanFlag
import com.ekam.mvi.platform.EkamExperiment
import com.ekam.mvi.platform.TrackableIntent

/** Filterable roast profiles for the RoastOps specialty coffee catalog. */
enum class RoastLevel(val label: String) {
  /** Shows beans across every roast profile. */
  All("All Roasts"),
  Light("Light"),
  Medium("Medium"),
  Dark("Dark"),
}

/** Grind profiles selectable on the RoastOps bean configurator screen. */
enum class GrindOption(val label: String) {
  WholeBean("Whole Bean"),
  PourOver("Pour-Over"),
  Espresso("Espresso"),
  FrenchPress("French Press"),
}

/**
 * Available coffee bag sizes and their price multipliers relative to [CoffeeBean.basePriceUsd].
 *
 * @property label Human-readable bag weight label.
 * @property multiplier Multiplier applied to the base 250g price.
 */
enum class BagWeight(val label: String, val multiplier: Double) {
  G250("250g", 1.0),
  G500("500g", 1.85),
  KG1("1kg", 3.4),
}

/**
 * Multivariate A/B experiment variants for the RoastOps checkout call-to-action button.
 *
 * @property label Short variant display name.
 * @property ctaText Primary button copy shown on the checkout screen.
 * @property badge Diagnostic badge shown in the cart header for QA visibility.
 */
enum class CheckoutCtaVariant(val label: String, val ctaText: String, val badge: String) {
  Control("Control", "Place Order", "A/B: Control"),
  ExpressBadge("Express", "Express Roast Checkout", "A/B: Express Badge"),
  SocialProof("Social Proof", "Order Fresh Batch • 4.9★", "A/B: Social Proof"),
}

/**
 * Immutable catalog item representing a single-origin coffee offering.
 */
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

/**
 * Configured coffee item stored inside the user's RoastOps shopping cart.
 */
data class CartLine(
  val id: String,
  val bean: CoffeeBean,
  val grind: GrindOption,
  val weight: BagWeight,
  val quantity: Int,
) {
  /** Computed subtotal in USD for this cart line (`basePriceUsd * weight.multiplier * quantity`). */
  val lineTotalUsd: Double
    get() = bean.basePriceUsd * weight.multiplier * quantity
}

/**
 * Confirmation summary produced after a successful RoastOps checkout submission.
 */
data class OrderReceipt(
  val orderId: String,
  val itemCount: Int,
  val totalUsd: Double,
  val variantUsed: CheckoutCtaVariant,
  val authHeaderIncluded: Boolean,
  val reviewStatusMessage: String,
  val workSyncJobName: String,
)

/**
 * Bundled drawable resource IDs injected from `:app` into the `:feature:roastops` UI module so
 * the feature stays decoupled from the host app's `R` class.
 */
data class RoastOpsAssets(
  @DrawableRes val heroBannerRes: Int,
  @DrawableRes val ethiopiaBeanRes: Int,
  @DrawableRes val colombiaEspressoRes: Int,
)

/** Feature flag definitions observed reactively by [RoastOpsStoreHolder]. */
object RoastOpsFlags {
  /** Controls whether the On-Device AI Barista Guide card renders on the bean detail step. */
  val AiBaristaNotes = BooleanFlag(
    key = "roastops_ai_barista_notes",
    defaultValue = true,
    description = "Enable on-device AI barista brew tips on RoastOps Bean Detail.",
  )

  /** Controls whether the `FRESH` express dispatch badge renders on catalog bean cards. */
  val ExpressRoastBadge = BooleanFlag(
    key = "roastops_express_roast_badge",
    defaultValue = true,
    description = "Show same-day roast dispatch badge on catalog cards.",
  )
}

/** Experiment definitions evaluated by [RoastOpsStoreHolder]. */
object RoastOpsExperiments {
  /** Multivariate A/B test controlling checkout CTA styling and copy. */
  val CheckoutCta = EkamExperiment(
    key = "roastops_checkout_cta_v1",
    variants = CheckoutCtaVariant.entries,
    defaultVariant = CheckoutCtaVariant.Control,
    description = "Multivariate checkout CTA copy & social proof test.",
  )
}

/** Navigation sub-steps rendered inside [RoastOpsFeatureRoot]. */
enum class RoastOpsScreenStep { Catalog, Detail, Cart, Receipt }

/**
 * Self-contained 3-file feature contract for the RoastOps showcase (ADR-010 LLM-First Design).
 */
object RoastOpsContract {

  /** Immutable state snapshot driving all four steps of the RoastOps feature. */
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
  ) {
    val totalCartItems: Int get() = cart.sumOf { it.quantity }
    val cartTotalUsd: Double get() = cart.sumOf { it.lineTotalUsd }
  }

  /** User actions handled by the RoastOps store. */
  sealed interface Action {
    data class SearchChanged(val query: String) : Action
    data class RoastFilterSelected(val roast: RoastLevel) : Action
    data object LoadNextPage : Action
    data object RetryCatalog : Action

    data class BeanClicked(val bean: CoffeeBean) : Action, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent(
        "roastops_bean_opened",
        mapOf("bean_id" to bean.id, "origin" to bean.origin),
      )
    }

    data class GrindSelected(val grind: GrindOption) : Action
    data class WeightSelected(val weight: BagWeight) : Action
    data object RequestAiBaristaTip : Action, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("roastops_ai_tip_requested")
    }

    data object AddConfiguredBeanToCart : Action, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("roastops_add_to_cart")
    }

    data class IncrementCartLine(val lineId: String) : Action
    data class DecrementCartLine(val lineId: String) : Action
    data object OpenCart : Action
    data object BackToCatalog : Action

    data object PlaceOrderClicked : Action, TrackableIntent {
      override fun toAnalyticsEvent() = AnalyticsEvent("roastops_checkout_tapped")
    }
  }

  /** One-shot UI events delivered via bounded single-consumer channel to [RoastOpsFeatureRoot]. */
  sealed interface Event {
    /** Displays a transient snackbar notification. */
    data class ShowSnackbar(val message: String) : Event

    /** Signals completion haptic feedback for [orderId]. */
    data class OrderCompletedHaptic(val orderId: String) : Event
  }
}

/**
 * Explicit, R8-safe [StateSaver] bridging compact RoastOps user selections (search query, roast
 * filter, grind, and bag weight) across Android OS process death via `SavedStateHandle` (ADR-004).
 */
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
