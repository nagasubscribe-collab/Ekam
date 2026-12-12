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
 *
 * Separates readable business intent ("what the user does") from Compose `testTag` and semantics
 * queries ("how the UI is structured"), allowing feature-specific subclasses to expose fluent,
 * domain-oriented test methods.
 *
 * @property rule The JUnit [ComposeTestRule] driving composition and semantics queries.
 */
open class EkamComposeRobot(
  protected val rule: ComposeTestRule,
) {
  /** Blocks until Compose finishes pending recompositions and animations. */
  fun waitForIdle(): EkamComposeRobot {
    rule.waitForIdle()
    return this
  }

  /**
   * Finds a node by its Compose `testTag` and performs a click.
   *
   * @param tag The `Modifier.testTag` value to match in the unmerged semantics tree.
   * @param scrollFirst When `true`, attempts to scroll the node into view before clicking.
   * @return This robot instance for fluent chaining.
   */
  fun tapTag(tag: String, scrollFirst: Boolean = false): EkamComposeRobot {
    rule.waitForIdle()
    val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
    if (scrollFirst) runCatching { node.performScrollTo() }
    node.performClick()
    rule.waitForIdle()
    return this
  }

  /**
   * Finds a node displaying [text] and performs a click.
   *
   * @param text Text content to locate.
   * @param substring When `true`, matches any node containing [text] as a substring.
   * @return This robot instance for fluent chaining.
   */
  fun tapText(text: String, substring: Boolean = false): EkamComposeRobot {
    rule.waitForIdle()
    rule.onNodeWithText(text, substring = substring, useUnmergedTree = true).performClick()
    rule.waitForIdle()
    return this
  }

  /**
   * Types [text] into an editable Compose node identified by [tag].
   *
   * @param tag The `Modifier.testTag` of the target text field.
   * @param text Text to input.
   * @param clearFirst When `true`, clears existing text before entering [text].
   * @return This robot instance for fluent chaining.
   */
  fun typeIntoTag(tag: String, text: String, clearFirst: Boolean = true): EkamComposeRobot {
    rule.waitForIdle()
    val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
    if (clearFirst) runCatching { node.performTextClearance() }
    node.performTextInput(text)
    rule.waitForIdle()
    return this
  }

  /**
   * Asserts that a Compose node with [tag] is currently displayed on screen.
   *
   * @param tag The `Modifier.testTag` to locate.
   * @param scrollFirst When `true`, attempts to scroll the node into view before asserting.
   * @return This robot instance for fluent chaining.
   */
  fun assertTagVisible(tag: String, scrollFirst: Boolean = false): EkamComposeRobot {
    rule.waitForIdle()
    val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
    if (scrollFirst) runCatching { node.performScrollTo() }
    node.assertIsDisplayed()
    return this
  }

  /**
   * Asserts that at least one semantics node matching [text] exists in the UI tree.
   *
   * @param text Expected visible text.
   * @param substring When `true`, performs a substring match instead of exact equality.
   * @return This robot instance for fluent chaining.
   */
  fun assertTextVisible(text: String, substring: Boolean = true): EkamComposeRobot {
    rule.waitForIdle()
    val matches = rule.onAllNodesWithText(text, substring = substring, useUnmergedTree = true)
      .fetchSemanticsNodes()
    check(matches.isNotEmpty()) { "Expected text containing '$text' to be present in semantics tree." }
    return this
  }
}

/**
 * BDD precondition step helper so Robolectric robot tests read like living product specifications.
 *
 * @param stepDescription Human-readable description of the precondition.
 * @param block Setup actions executed on this robot.
 * @return This robot instance for fluent chaining.
 */
fun <R : EkamComposeRobot> R.given(stepDescription: String, block: R.() -> Unit): R {
  block()
  return this
}

/**
 * BDD user-action step helper describing an interaction under test.
 *
 * @param stepDescription Human-readable description of the user action.
 * @param block Interactions executed on this robot.
 * @return This robot instance for fluent chaining.
 */
fun <R : EkamComposeRobot> R.whenUser(stepDescription: String, block: R.() -> Unit): R {
  block()
  return this
}

/**
 * BDD verification step helper that waits for Compose idle before running assertions.
 *
 * @param stepDescription Human-readable description of the expected outcome.
 * @param block Assertions executed on this robot.
 * @return This robot instance for fluent chaining.
 */
fun <R : EkamComposeRobot> R.thenVerify(stepDescription: String, block: R.() -> Unit): R {
  waitForIdle()
  block()
  return this
}
