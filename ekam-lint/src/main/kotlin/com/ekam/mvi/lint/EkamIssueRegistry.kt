package com.ekam.mvi.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.detector.api.CURRENT_API

class EkamIssueRegistry : IssueRegistry() {
  override val issues = listOf(EkamStateDetector.ISSUE)
  override val api: Int = CURRENT_API
}
