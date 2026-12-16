package com.ekam.mvi.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestFiles.kotlin
import com.android.tools.lint.checks.infrastructure.TestMode
import org.junit.Test

class EkamStateDetectorTest : LintDetectorTest() {
  override fun getDetector() = EkamStateDetector()
  override fun getIssues() = listOf(EkamStateDetector.ISSUE)

  @Test
  fun testAcceptsImmutableState() {
    lint().files(
      kotlin("src/test/pkg/State.kt", """
        package pkg
        interface EkamState
        data class ScreenState(val title: String, val items: List<String>) : EkamState
        class GenericTestScope<S : EkamState>(val state: S)
      """.trimIndent()),
    ).testModes(TestMode.DEFAULT).run().expectClean()
  }

  @Test
  fun testRejectsMutableState() {
    lint().files(
      kotlin("src/test/pkg/State.kt", """
        package pkg
        interface EkamState
        class ScreenState(var title: String, val items: MutableList<String>) : EkamState
      """.trimIndent()),
    ).testModes(TestMode.DEFAULT).run().expectErrorCount(3)
  }
}
