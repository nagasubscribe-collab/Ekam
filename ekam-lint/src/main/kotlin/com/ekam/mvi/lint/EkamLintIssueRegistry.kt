package com.ekam.mvi.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.detector.api.CURRENT_API

class EkamLintIssueRegistry : IssueRegistry() {
  override val api: Int = CURRENT_API
  override val minApi: Int = CURRENT_API
  override val issues = listOf(EkamStoreComposableDetector.ISSUE)
}
