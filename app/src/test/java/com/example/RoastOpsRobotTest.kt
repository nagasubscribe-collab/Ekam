package com.example

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.ekam.mvi.testing.EkamComposeRobot
import com.ekam.mvi.testing.given
import com.ekam.mvi.testing.thenVerify
import com.ekam.mvi.testing.whenUser
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * Feature-specific BDD Robot encapsulating RoastOps + Ekam Showcase selectors (ADR-011 Layer 2).
 */
class EkamShowcaseRobot(rule: ComposeTestRule) : EkamComposeRobot(rule) {
  fun verifyCatalogLoaded() {
    rule.waitUntil(timeoutMillis = 8_000L) {
      Thread.sleep(50)
      val hasBean = rule.onAllNodesWithTag("roastops_bean_eth-yirg", useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()
      if (hasBean) return@waitUntil true
      val listReady = rule.onAllNodesWithTag("roastops_catalog_list", useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()
      if (!listReady) return@waitUntil false
      runCatching {
        rule.onNodeWithTag("roastops_catalog_list", useUnmergedTree = true)
          .performScrollToNode(hasTestTag("roastops_bean_eth-yirg"))
        true
      }.getOrDefault(false)
    }
  }

  fun openBean(beanId: String) {
    rule.onNodeWithTag("roastops_catalog_list", useUnmergedTree = true)
      .performScrollToNode(hasTestTag("roastops_bean_$beanId"))
    rule.onNodeWithTag("roastops_bean_$beanId", useUnmergedTree = true).performClick()
    rule.waitForIdle()
    assertTagVisible("roastops_detail_screen")
  }

  fun addToCartAndOpenCart() {
    rule.onNodeWithTag("roastops_detail_screen", useUnmergedTree = true)
      .performScrollToNode(hasTestTag("roastops_add_to_cart_button"))
    tapTag("roastops_add_to_cart_button")
    rule.waitUntil(timeoutMillis = 4_000L) {
      Thread.sleep(40)
      rule.onAllNodesWithTag("roastops_detail_cart", useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()
    }
    tapTag("roastops_detail_cart")
    assertTagVisible("roastops_cart_screen")
  }

  fun placeOrderAndVerifyReceipt() {
    rule.onNodeWithTag("roastops_cart_screen", useUnmergedTree = true)
      .performScrollToNode(hasTestTag("roastops_place_order_button"))
    tapTag("roastops_place_order_button")
    rule.waitUntil(timeoutMillis = 8_000L) {
      Thread.sleep(50)
      rule.onAllNodesWithTag("roastops_receipt_screen", useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()
    }
    assertTagVisible("roastops_receipt_order_id")
  }

  fun openTab(routeId: String) {
    tapTag("nav_$routeId")
  }

  fun scrollListToTag(listTag: String, targetTag: String) {
    rule.onNodeWithTag(listTag, useUnmergedTree = true)
      .performScrollToNode(hasTestTag(targetTag))
    rule.waitForIdle()
  }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class RoastOpsRobotTest {

  private val onlineNetworkRule = object : ExternalResource() {
    override fun before() {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
      val active = cm.activeNetwork
      if (active != null) {
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(active, caps)
      }
    }
  }

  private val composeRule = createAndroidComposeRule<MainActivity>()

  @get:Rule
  val ruleChain: RuleChain = RuleChain.outerRule(onlineNetworkRule).around(composeRule)

  @Test
  fun `BDD journey — customer adds Ethiopian light roast to cart and completes A-B checkout`() {
    EkamShowcaseRobot(composeRule)
      .given("RoastOps catalog loads with specialty beans") {
        verifyCatalogLoaded()
      }
      .whenUser("User opens Yirgacheffe Kochere, adds it to cart, and submits checkout") {
        openBean("eth-yirg")
        addToCartAndOpenCart()
        placeOrderAndVerifyReceipt()
      }
      .thenVerify("Order receipt is displayed with a unique order ID and floating Trace Pill") {
        assertTagVisible("roastops_receipt_order_id")
        assertTagVisible("floating_trace_pill")
      }
  }

  @Test
  fun `BDD journey — developer navigates across Lab, Inspector, and ADR Hub tabs`() {
    EkamShowcaseRobot(composeRule)
      .given("App launches on RoastOps") {
        verifyCatalogLoaded()
      }
      .whenUser("Developer visits Lab, switches to On-Device AI bench, then visits Inspector and ADRs") {
        openTab("lab")
        assertTagVisible("lab_screen_list")
        tapTag("lab_bench_ondeviceai")
        scrollListToTag("lab_screen_list", "lab_ai_stream_button")
        assertTagVisible("lab_ai_stream_button")

        openTab("inspector")
        assertTagVisible("inspector_screen_list")

        openTab("adrs")
        assertTagVisible("adrs_screen_list")
        tapTag("adrs_tab_benchmark")
      }
      .thenVerify("Top-5 MVI Benchmark Matrix is visible inside ADR Hub") {
        assertTextVisible("Historical Ekam 1.0 Baseline vs Top 5 MVI Frameworks")
      }
  }
}
