package com.ekam.mvi.lint

import com.android.tools.lint.checks.infrastructure.TestFiles.kotlin
import com.android.tools.lint.checks.infrastructure.TestLintTask.lint
import org.junit.Test

class EkamStoreComposableDetectorTest {

  @Test
  fun storeCreationInsideComposableIsReported() {
    lint()
      .files(
        kotlin(
          "src/main/androidx/compose/runtime/Composable.kt",
          """
          package androidx.compose.runtime

          @Target(AnnotationTarget.FUNCTION)
          annotation class Composable
          """.trimIndent(),
        ),
        kotlin(
          "src/main/com/ekam/mvi/core/EkamStoreStub.kt",
          """
          package com.ekam.mvi.core

          fun createStore() = Unit

          fun <S, A> createStateStore() = Unit
          """.trimIndent(),
        ),
        kotlin(
          "src/main/sample/other/UnrelatedStore.kt",
          """
          package sample.other

          fun createStore() = Unit
          """.trimIndent(),
        ),
        kotlin(
          "src/main/sample/ComposableUsage.kt",
          """
          package sample

          import androidx.compose.runtime.Composable
          import com.ekam.mvi.core.createStateStore
          import com.ekam.mvi.core.createStore

          fun createOutsideComposition() {
            createStore()
          }

          @Composable
          fun createDuringComposition() {
            createStore()
            createStateStore<Any, Any>()
          }

          @Composable
          fun createUnrelatedStoreDuringComposition() {
            sample.other.createStore()
          }
          """.trimIndent(),
        ),
      )
      .issues(EkamStoreComposableDetector.ISSUE)
      .run()
      .expectErrorCount(2)
      .expectContains("Create Ekam stores in a ViewModel or lifecycle owner")
  }
}

class EkamStoreComposableLambdaDetectorTest {
  @Test
  fun composableLambdasAreReportedButDeferredNonComposableLambdasAreNot() {
    lint()
      .files(
        kotlin(
          "src/main/androidx/compose/runtime/Composable.kt",
          """
          package androidx.compose.runtime

          @Target(AnnotationTarget.FUNCTION, AnnotationTarget.TYPE)
          annotation class Composable
          """.trimIndent(),
        ),
        kotlin(
          "src/main/com/ekam/mvi/core/EkamStoreStub.kt",
          """
          package com.ekam.mvi.core

          fun createStore() = Unit
          """.trimIndent(),
        ),
        kotlin(
          "src/main/sample/ComposeApis.kt",
          """
          package sample

          import androidx.compose.runtime.Composable

          fun setContent(content: @Composable () -> Unit) = Unit

          class NavGraphBuilder {
            fun composable(content: @Composable () -> Unit) = Unit
          }

          fun <T> viewModel(factory: () -> T) = Unit
          """.trimIndent(),
        ),
        kotlin(
          "src/main/sample/ComposableLambdaUsage.kt",
          """
          package sample

          import androidx.compose.runtime.Composable
          import com.ekam.mvi.core.createStore

          @Composable
          fun screen() {
            setContent { createStore() }
            NavGraphBuilder().composable { createStore() }
            viewModel { createStore() }
            val deferredFactory = { createStore() }
          }
          """.trimIndent(),
        ),
      )
      .issues(EkamStoreComposableDetector.ISSUE)
      .run()
      .expectErrorCount(2)
  }
}
