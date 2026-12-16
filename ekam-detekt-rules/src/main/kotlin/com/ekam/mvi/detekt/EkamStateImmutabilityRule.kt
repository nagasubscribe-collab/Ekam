package com.ekam.mvi.detekt

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtClass
import org.jetbrains.kotlin.psi.KtClassOrObject
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtProperty

/**
 * Enforces Ekam's state contract: EkamState implementations are data classes with immutable
 * properties and read-only collection types.
 */
class EkamStateImmutabilityRule(
  config: Config = Config.empty,
) : Rule(config, "EkamState implementations must be immutable data classes.") {

  override fun visitClassOrObject(classOrObject: KtClassOrObject) {
    super.visitClassOrObject(classOrObject)
    val isEkamState = classOrObject.superTypeListEntries.any {
      it.typeReference?.text?.substringAfterLast('.') == "EkamState"
    }
    if (!isEkamState) return

    val header = classOrObject.text.substringBefore("{")
    if (!Regex("\\bdata\\s+class\\b").containsMatchIn(header)) {
      report(classOrObject, "EkamState must be declared as a data class.")
    }

    val constructorParameters = (classOrObject as? KtClass)?.primaryConstructorParameters.orEmpty()
    constructorParameters
      .filter { it.valOrVarKeyword?.text == "var" }
      .forEach { report(it, "EkamState properties must use val, not var.") }

    classOrObject.declarations.filterIsInstance<KtProperty>()
      .filter { it.isVar }
      .forEach { report(it, "EkamState properties must use val, not var.") }

    constructorParameters
      .filter { it.valOrVarKeyword != null && it.typeReference?.text?.let(::isMutableCollection) == true }
      .forEach { report(it, "EkamState must expose read-only List, Set, and Map types.") }

    classOrObject.declarations.filterIsInstance<KtProperty>()
      .filter { it.typeReference?.text?.let(::isMutableCollection) == true }
      .forEach { report(it, "EkamState must expose read-only List, Set, and Map types.") }
  }

  private fun report(element: KtElement, message: String) {
    report(Finding(Entity.from(element), message))
  }

  private fun isMutableCollection(type: String): Boolean =
    Regex("\\b(Mutable(List|Set|Map|Collection|Iterable)|ArrayList|HashSet|HashMap)\\b")
      .containsMatchIn(type)
}
