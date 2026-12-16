package com.ekam.mvi.detekt

import dev.detekt.api.Config
import dev.detekt.test.lint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EkamStateRuleFixtureTest {
  private val rule = EkamStateImmutabilityRule(Config.empty)

  @Test
  fun acceptsImmutableStateFixture() {
    val findings = rule.lint(
      """
      interface EkamState
      data class ScreenState(
        val title: String,
        val items: List<String>,
        val metadata: Map<String, String>,
      ) : EkamState
      """.trimIndent(),
    )
    assertTrue(findings.isEmpty())
  }

  @Test
  fun rejectsMutableStateFixture() {
    val findings = rule.lint(
      """
      interface EkamState
      class ScreenState(
        var title: String,
        val items: MutableList<String>,
      ) : EkamState
      """.trimIndent(),
    )
    assertEquals(3, findings.size)
  }
}
