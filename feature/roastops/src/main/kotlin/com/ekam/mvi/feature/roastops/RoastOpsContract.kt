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
 *
 * @property id Stable unique identifier used for Compose list keys and analytics parameters.
 * @property name Display name of the coffee lot.
 * @property origin Country or region of origin.
 * @property roast Roast level classification.
 * @property tastingNotes Comma-separated flavor descriptors.
 * @property elevation Growing altitude label.
 * @property basePriceUsd Price in USD for a standard 250g bag.
 * @property isFeaturedLight Whether this bean uses the light-roast hero artwork.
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
 *
 * @property id Composite identifier combining bean ID, grind, and bag weight.
 * @property bean Selected [CoffeeBean].
 * @property grind Selected [GrindOption].
 * @property weight Selected [BagWeight].
 * @property quantity Number of bags for this configuration.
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
 *
 * @property orderId Generated order confirmation identifier.
 * @property itemCount Total bag count across all cart lines.
 * @property totalUsd Grand total charged in USD.
 * @property variantUsed Checkout A/B variant active when the order was placed.
 * @property authHeaderIncluded Whether an `Authorization` header was attached by the network interceptor.
 * @property reviewStatusMessage Outcome message returned by `EkamAppReviewer`.
 * @property workSyncJobName Unique background sync job name enqueued via `EkamWorkScheduler`.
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

/** Experiment definitions evaluated by [RoastOpsEffectHandler] and observed by [RoastOpsStoreHolder]. */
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
 *
 * Groups [State], [Intent], [Command], and [Effect] into a single namespace so developers and
 * coding agents can inspect the entire state machine vocabulary in one file.
 */
object RoastOpsContract {

  /**
   * Immutable state snapshot driving all four steps of the RoastOps feature.
   *
   * @property step Currently displayed step (`Catalog`, `Detail`, `Cart`, or `Receipt`).
   * @property searchQuery Active catalog search filter text.
   * @property activeRoastFilter Active roast profile projected from `FilterChildStore`.
   * @property catalog Cursor-paginated catalog state backed by [PagedState].
   * @property selectedBean Currently inspected bean when on [RoastOpsScreenStep.Detail].
   * @property selectedGrind Selected grind profile on the detail configurator.
   * @property selectedWeight Selected bag weight on the detail configurator.
   * @property cart Current list of configured [CartLine] items.
   * @property isSubmittingOrder `true` while [Command.SubmitOrder] is in flight.
   * @property checkoutError Error message from the most recent failed order attempt, or `null`.
   * @property lastReceipt Receipt displayed on [RoastOpsScreenStep.Receipt].
   * @property isOffline Live connectivity status projected from `EkamConnectivity`.
   * @property aiNotesEnabled Live value of [RoastOpsFlags.AiBaristaNotes].
   * @property expressBadgeEnabled Live value of [RoastOpsFlags.ExpressRoastBadge].
   * @property checkoutVariant Active A/B variant for [RoastOpsExperiments.CheckoutCta].
   * @property aiBaristaTip Latest brew tip generated by `EkamOnDeviceAi`, if available.
   * @property aiTipEngine Name of the on-device AI engine that produced [aiBaristaTip].
   * @property isLoadingAiTip `true` while an on-device barista tip is being generated.
   * @property updateState In-app update banner state projected from `AppUpdateChildStore`.
   */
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

  /** All user interactions, analytics-trackable actions, and internal async results for RoastOps. */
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

  /** Asynchronous side-effect commands declaring explicit per-key [ConcurrencyPolicy] rules. */
  internal sealed interface Command : EkamCommand {
    /** Fetches either an initial/filtered page (`Latest`) or an append page (`Drop`). */
    data class FetchCatalog(val query: String, val roast: RoastLevel, val cursor: String?) : Command {
      override val concurrencyPolicy: ConcurrencyPolicy =
        if (cursor == null) ConcurrencyPolicy.Latest else ConcurrencyPolicy.Drop
      override val concurrencyKey: String =
        if (cursor == null) "roastops_search" else "roastops_next_page"
    }

    /** Persists a cart addition in strict FIFO order using [ConcurrencyPolicy.Sequential]. */
    data class PersistCartAdd(val bean: CoffeeBean, val grind: GrindOption, val weight: BagWeight) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Sequential
      override val concurrencyKey = "roastops_cart_mutation"
    }

    /** Submits the order with duplicate-tap protection ([ConcurrencyPolicy.Drop]) and 2-attempt retry. */
    data class SubmitOrder(
      val cart: List<CartLine>,
      val variant: CheckoutCtaVariant,
    ) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Drop
      override val concurrencyKey = "roastops_checkout_submit"
      override val retryPolicy = RetryPolicy(maxAttempts = 2, initialDelayMs = 150L)
    }

    /** Generates an on-device barista tip, cancelling stale requests via [ConcurrencyPolicy.Latest]. */
    data class GenerateAiBaristaTip(val bean: CoffeeBean, val grind: GrindOption) : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Latest
      override val concurrencyKey = "roastops_ai_tip"
    }

    /** Evaluates the checkout A/B experiment and records a deduplicated exposure event. */
    data object EvaluateCheckoutExposure : Command {
      override val concurrencyPolicy = ConcurrencyPolicy.Concurrent
      override val concurrencyKey = "roastops_ab_exposure"
    }
  }

  /** One-shot UI effects delivered via `Channel(Channel.BUFFERED)` to [RoastOpsFeatureRoot]. */
  sealed interface Effect : EkamEffect {
    /** Displays a transient snackbar notification. */
    data class ShowSnackbar(val message: String) : Effect

    /** Signals completion haptic feedback for [orderId]. */
    data class OrderCompletedHaptic(val orderId: String) : Effect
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
