package com.ekam.mvi.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import org.jetbrains.uast.UClass

/** Android Lint equivalent of the Ekam Detekt state immutability rule. */
class EkamStateDetector : Detector(), SourceCodeScanner {
  override fun getApplicableUastTypes() = listOf(UClass::class.java)

  override fun createUastHandler(context: JavaContext) =
    object : org.jetbrains.uast.AbstractUastVisitor() {
      override fun visitClass(node: UClass): Boolean {
        val source = node.sourcePsi?.text ?: return super.visitClass(node)
        val header = source.substringBefore("{")
        if (!Regex(":([^\\n{]*\\bEkamState\\b)").containsMatchIn(header)) {
          return super.visitClass(node)
        }

        if (!Regex("\\bdata\\s+class\\b").containsMatchIn(header)) {
          context.report(
            ISSUE, node, context.getNameLocation(node),
            "EkamState implementations must be data classes.",
          )
        }

        node.fields.forEach { field ->
          val fieldSource = field.sourcePsi?.text.orEmpty()
          if (Regex("\\bvar\\s+").containsMatchIn(fieldSource)) {
            context.report(
              ISSUE, field, context.getNameLocation(field),
              "EkamState properties must use val, not var.",
            )
          }
          if (Regex("\\b(Mutable(List|Set|Map|Collection|Iterable)|ArrayList|HashSet|HashMap)\\b")
              .containsMatchIn(field.type.canonicalText)) {
            context.report(
              ISSUE, field, context.getNameLocation(field),
              "EkamState must expose read-only collection types.",
            )
          }
        }
        return super.visitClass(node)
      }
    }

  companion object {
    val ISSUE: Issue = Issue.create(
      id = "EkamStateImmutability",
      briefDescription = "EkamState must be immutable",
      explanation = "EkamState implementations must be data classes with val properties and read-only collection interfaces.",
      category = Category.CORRECTNESS,
      priority = 8,
      severity = Severity.ERROR,
      implementation = Implementation(EkamStateDetector::class.java, Scope.JAVA_FILE_SCOPE),
    )
  }
}
