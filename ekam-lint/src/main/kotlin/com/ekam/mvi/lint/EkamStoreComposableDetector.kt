package com.ekam.mvi.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.SourceCodeScanner
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UMethod
import org.jetbrains.uast.ULambdaExpression

/**
 * Prevents constructing lifecycle-bound stores inside composable functions.
 *
 * Store creation belongs in a ViewModel or an explicit lifecycle owner. Creating a store during
 * composition can create duplicate actors across recompositions and makes cleanup ownership
 * ambiguous.
 */
class EkamStoreComposableDetector : Detector(), SourceCodeScanner {
  override fun getApplicableUastTypes(): List<Class<out UElement>> =
    listOf(UCallExpression::class.java)

  override fun createUastHandler(context: JavaContext): UElementHandler =
    object : UElementHandler() {
      override fun visitCallExpression(node: UCallExpression) {
        val resolvedMethod = node.resolve() ?: return
        // Resolve the declaration name rather than the source identifier so Kotlin import aliases
        // cannot bypass the rule.
        if (resolvedMethod.name !in setOf("ekamStore", "ekamStoreWithoutEffects")) return
        val ownerName = resolvedMethod.containingClass?.qualifiedName.orEmpty()
        if (!ownerName.startsWith("com.ekam.mvi.core.")) return

        val isInsideComposable = generateSequence(node.uastParent) { it.uastParent }
          .firstOrNull { it is ULambdaExpression || it is UMethod }
          ?.let { scope ->
            when (scope) {
              is ULambdaExpression -> isComposableLambda(scope)
              is UMethod -> scope.uAnnotations
                .any { it.qualifiedName == COMPOSABLE_ANNOTATION }
              else -> false
            }
          } == true

        if (isInsideComposable) {
          context.report(
            ISSUE,
            node,
            context.getLocation(node),
            "Create Ekam stores in a ViewModel or lifecycle owner, not during Compose recomposition.",
          )
        }
      }
    }

  private fun isComposableLambda(lambda: ULambdaExpression): Boolean {
    val annotatedFunctionType = lambda.functionalInterfaceType
      ?.annotations
      ?.any { it.qualifiedName == COMPOSABLE_ANNOTATION } == true
    if (annotatedFunctionType) return true

    // Kotlin UAST can expose the lambda's erased FunctionN type without its type-use
    // annotation. In that case, inspect the resolved parameter at the call site.
    val call = lambda.uastParent as? UCallExpression ?: return false
    val resolvedCall = call.resolve() ?: return false
    val argumentIndex = call.valueArguments.indexOfFirst {
      it === lambda || it.sourcePsi == lambda.sourcePsi
    }
    if (argumentIndex < 0) return false
    return resolvedCall.parameterList.parameters
      .getOrNull(argumentIndex)
      ?.type
      ?.annotations
      ?.any { it.qualifiedName == COMPOSABLE_ANNOTATION } == true
  }

  companion object {
    private const val COMPOSABLE_ANNOTATION = "androidx.compose.runtime.Composable"

    val ISSUE: Issue = Issue.create(
      id = "EkamStoreCreatedInComposable",
      briefDescription = "Ekam store created during Compose composition",
      explanation = """
        Ekam stores own coroutine actors, task jobs, and lifecycle resources. Creating a store in a
        composable function can create multiple store instances as the UI recomposes and makes
        deterministic cleanup difficult. Construct the store in a ViewModel or another explicit
        lifecycle owner, then pass it to the composable.
      """.trimIndent(),
      category = Category.CORRECTNESS,
      priority = 8,
      severity = Severity.ERROR,
      implementation = Implementation(
        EkamStoreComposableDetector::class.java,
        Scope.JAVA_FILE_SCOPE,
      ),
    )
  }
}
