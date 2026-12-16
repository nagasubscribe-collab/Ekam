package com.ekam.mvi.detekt

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class EkamRuleSetProvider : RuleSetProvider {
  override val ruleSetId: RuleSetId = RuleSetId("ekam")

  override fun instance(): RuleSet =
    RuleSet(ruleSetId, listOf(::EkamStateImmutabilityRule))
}
