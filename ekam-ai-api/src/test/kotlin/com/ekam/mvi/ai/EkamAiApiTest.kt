package com.ekam.mvi.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EkamAiApiTest {
  private val external = EkamAiProviderDescriptor(
    id = "remote",
    displayName = "Remote provider",
    processesDataExternally = true,
  )
  private val local = EkamAiProviderDescriptor(
    id = "local",
    displayName = "Local model",
    processesDataExternally = false,
  )

  private fun request(
    context: List<EkamAiContextItem> = emptyList(),
    privacy: EkamAiPrivacyPolicy = EkamAiPrivacyPolicy(),
  ) = EkamAiRequest(
    requestId = "request-1",
    task = EkamAiTask.CONCURRENCY_ANALYSIS,
    frameworkVersion = "1.0.0",
    prompt = "Analyze this feature",
    context = context,
    privacyPolicy = privacy,
  )

  @Test
  fun `public docs can be sent externally without source approval`() {
    EkamAiRequestPolicy.validate(
      request(
        context = listOf(
          EkamAiContextItem(
            kind = "api-docs",
            content = "Ekam API reference",
            sensitivity = EkamAiContextSensitivity.PUBLIC_DOCUMENTATION,
          ),
        ),
      ),
      external,
    )
  }

  @Test
  fun `external project source requires explicit approval`() {
    val source = EkamAiContextItem(
      kind = "source",
      content = "class SearchStore",
      sensitivity = EkamAiContextSensitivity.PROJECT_SOURCE,
      sourcePath = "src/SearchStore.kt",
    )
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiRequestPolicy.validate(request(context = listOf(source)), external)
    }
    EkamAiRequestPolicy.validate(
      request(
        context = listOf(source),
        privacy = EkamAiPrivacyPolicy(allowProjectSourceToExternalProvider = true),
      ),
      external,
    )
  }

  @Test
  fun `raw and redacted runtime traces require explicit approval`() {
    val trace = EkamAiContextItem(
      kind = "trace",
      content = "{redacted trace}",
      sensitivity = EkamAiContextSensitivity.REDACTED_RUNTIME_TRACE,
    )
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiRequestPolicy.validate(request(context = listOf(trace)), external)
    }
    EkamAiRequestPolicy.validate(
      request(
        context = listOf(trace),
        privacy = EkamAiPrivacyPolicy(allowRuntimeTraceToExternalProvider = true),
      ),
      external,
    )
  }

  @Test
  fun `local provider does not require external upload consent`() {
    val source = EkamAiContextItem(
      kind = "source",
      content = "private source",
      sensitivity = EkamAiContextSensitivity.PROJECT_SOURCE,
    )
    EkamAiRequestPolicy.validate(request(context = listOf(source)), local)
  }

  @Test
  fun `artifact and validation paths cannot escape project root`() {
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiArtifact("../outside.kt", "code", EkamAiArtifact.Kind.KOTLIN_SOURCE)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiArtifact("/tmp/outside.kt", "code", EkamAiArtifact.Kind.KOTLIN_SOURCE)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiValidationIssue(
        severity = EkamAiIssueSeverity.ERROR,
        message = "compile error",
        relativePath = "../secret",
      )
    }
  }

  @Test
  fun `validation is successful only after compile and tests without errors`() {
    val incomplete = EkamAiValidationReport(emptyList(), compilationAttempted = true, testsAttempted = false)
    assertFalse(incomplete.isValidated)
    val failed = EkamAiValidationReport(
      listOf(EkamAiValidationIssue(EkamAiIssueSeverity.ERROR, "compile failed")),
      compilationAttempted = true,
      testsAttempted = true,
    )
    assertTrue(failed.hasErrors)
    assertFalse(failed.isValidated)
    val passed = EkamAiValidationReport(emptyList(), compilationAttempted = true, testsAttempted = true)
    assertTrue(passed.isValidated)
  }
  @Test
  fun `prompt catalog is versioned and refuses unknown framework versions`() {
    val template = checkNotNull(
      EkamAiPromptCatalog.templateFor(EkamAiTask.CONCURRENCY_ANALYSIS, "1.0.0"),
    )
    assertTrue(template.templateId.contains("1.0.0"))
    assertTrue(template.systemInstructions.contains("Do not invent"))
    assertTrue(template.systemInstructions.contains("ConcurrencyPolicy"))
    assertTrue(template.expectedArtifacts.isEmpty())
    assertNull(EkamAiPromptCatalog.templateFor(EkamAiTask.REDUCER, "9.9.9"))
  }

  @Test
  fun `context size limits and Windows absolute paths are rejected`() {
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiContextItem(
        kind = "oversized",
        content = "x".repeat(EkamAiLimits.MAX_CONTEXT_ITEM_CHARS + 1),
        sensitivity = EkamAiContextSensitivity.PROJECT_SOURCE,
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiRequest(
        requestId = "too-many-context-items",
        task = EkamAiTask.FEATURE_CONTRACT,
        frameworkVersion = "1.0.0",
        prompt = "Generate a feature",
        context = List(EkamAiLimits.MAX_CONTEXT_ITEMS + 1) {
          EkamAiContextItem("doc", "x", EkamAiContextSensitivity.PUBLIC_DOCUMENTATION)
        },
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      EkamAiArtifact("C:\\secrets\\outside.kt", "code", EkamAiArtifact.Kind.KOTLIN_SOURCE)
    }
  }

}
