package com.ekam.mvi.detekt

import dev.detekt.api.Config
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetProvider

class EkamRuleSetProvider : RuleSetProvider {
  override val ruleSetId: String = "ekam"
  override fun instance(config: Config): RuleSet =
    RuleSet(ruleSetId, listOf(EkamStateImmutabilityRule(config)))
}
