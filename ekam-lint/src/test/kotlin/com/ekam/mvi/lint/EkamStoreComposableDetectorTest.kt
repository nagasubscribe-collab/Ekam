package com.ekam.mvi.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import org.junit.Test

class EkamStoreComposableDetectorTest : LintDetectorTest() {
  override fun getDetector() = EkamStoreComposableDetector()

  override fun getIssues() = listOf(EkamStoreComposableDetector.ISSUE)

  @Test
  fun storeCreationInsideComposableIsReported() {
    lint()
      .files(
        kotlin(
          """
          package androidx.compose.runtime

          @Target(AnnotationTarget.FUNCTION)
          annotation class Composable
          """.trimIndent(),
        ),
        kotlin(
          """
          package com.ekam.mvi.core

          fun ekamStore() = Unit
          """.trimIndent(),
        ),
        kotlin(
          """
          package sample.other

          fun ekamStore() = Unit
          """.trimIndent(),
        ),
        kotlin(
          """
          package sample

          import androidx.compose.runtime.Composable
          import com.ekam.mvi.core.ekamStore

          fun createOutsideComposition() {
            ekamStore()
          }

          @Composable
          fun createDuringComposition() {
            ekamStore()
          }

          @Composable
          fun createUnrelatedStoreDuringComposition() {
            sample.other.ekamStore()
          }
          """.trimIndent(),
        ),
      )
      .run()
      .expectErrorCount(1)
      .expectContains("Create Ekam stores in a ViewModel or lifecycle owner")
  }
}
