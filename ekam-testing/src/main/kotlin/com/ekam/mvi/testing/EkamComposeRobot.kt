package com.ekam.mvi.testing

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput

/**
 * Layer 2 BDD Robot Pattern base class for deterministic Robolectric Compose UI tests (ADR-011).
 * Separates readable business intent ("what") from Compose testTag/semantics lookup ("how").
 */
open class EkamComposeRobot(
  protected val rule: ComposeTestRule,
) {
  fun waitForIdle(): EkamComposeRobot {
    rule.waitForIdle()
    return this
  }

  fun tapTag(tag: String, scrollFirst: Boolean = false): EkamComposeRobot {
    rule.waitForIdle()
    val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
    if (scrollFirst) runCatching { node.performScrollTo() }
    node.performClick()
    rule.waitForIdle()
    return this
  }

  fun tapText(text: String, substring: Boolean = false): EkamComposeRobot {
    rule.waitForIdle()
    rule.onNodeWithText(text, substring = substring, useUnmergedTree = true).performClick()
    rule.waitForIdle()
    return this
  }

  fun typeIntoTag(tag: String, text: String, clearFirst: Boolean = true): EkamComposeRobot {
    rule.waitForIdle()
    val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
    if (clearFirst) runCatching { node.performTextClearance() }
    node.performTextInput(text)
    rule.waitForIdle()
    return this
  }

  fun assertTagVisible(tag: String, scrollFirst: Boolean = false): EkamComposeRobot {
    rule.waitForIdle()
    val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
    if (scrollFirst) runCatching { node.performScrollTo() }
    node.assertIsDisplayed()
    return this
  }

  fun assertTextVisible(text: String, substring: Boolean = true): EkamComposeRobot {
    rule.waitForIdle()
    val matches = rule.onAllNodesWithText(text, substring = substring, useUnmergedTree = true)
      .fetchSemanticsNodes()
    check(matches.isNotEmpty()) { "Expected text containing '$text' to be present in semantics tree." }
    return this
  }
}

/** BDD DSL helpers making Robolectric Compose Robot tests read like living product specs. */
fun <R : EkamComposeRobot> R.given(stepDescription: String, block: R.() -> Unit): R {
  block()
  return this
}

fun <R : EkamComposeRobot> R.whenUser(stepDescription: String, block: R.() -> Unit): R {
  block()
  return this
}

fun <R : EkamComposeRobot> R.thenVerify(stepDescription: String, block: R.() -> Unit): R {
  waitForIdle()
  block()
  return this
}
