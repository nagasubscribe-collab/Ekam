package com.ekam.mvi.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.Vendor
import com.android.tools.lint.detector.api.CURRENT_API

class EkamLintIssueRegistry : IssueRegistry() {
  override val api: Int = CURRENT_API
  override val minApi: Int = 1
  override val vendor: Vendor = Vendor(
    vendorName = "Ekam MVI",
    identifier = "com.ekam.mvi",
    feedbackUrl = "https://github.com/nagasubscribe-collab/Ekam/issues",
  )
  override val issues = listOf(EkamStoreComposableDetector.ISSUE)
}
