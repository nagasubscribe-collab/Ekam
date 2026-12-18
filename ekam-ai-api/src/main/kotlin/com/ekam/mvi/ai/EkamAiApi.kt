package com.ekam.mvi.ai

import kotlinx.coroutines.CancellationException

/** Tasks the Ekam AI orchestration layer can request from a provider. */
enum class EkamAiTask {
  FEATURE_CONTRACT,
  STORE_IMPLEMENTATION,
  ASYNC_TASK,
  UNIT_TESTS,
  CONCURRENCY_ANALYSIS,
  TRACE_DIAGNOSIS,
  REFACTOR,
}

/** Data classification for context passed to an AI provider. */
object EkamAiLimits {
  const val MAX_CONTEXT_ITEMS: Int = 64
  const val MAX_CONTEXT_ITEM_CHARS: Int = 100_000
  const val MAX_TOTAL_CONTEXT_CHARS: Int = 500_000
}

enum class EkamAiContextSensitivity {
  PUBLIC_DOCUMENTATION,
  PROJECT_SOURCE,
  RUNTIME_TRACE,
  REDACTED_RUNTIME_TRACE,
}

/** One bounded piece of context selected by the IDE or developer. */
data class EkamAiContextItem(
  val kind: String,
  val content: String,
  val sensitivity: EkamAiContextSensitivity,
  val sourcePath: String? = null,
) {
  init {
    require(kind.isNotBlank()) { "context kind must not be blank" }
    require(content.length <= EkamAiLimits.MAX_CONTEXT_ITEM_CHARS) {
      "context item exceeds the maximum character limit"
    }
  }
}

/** Explicit permissions for sending non-public project material to an external provider. */
data class EkamAiPrivacyPolicy(
  val allowProjectSourceToExternalProvider: Boolean = false,
  val allowRuntimeTraceToExternalProvider: Boolean = false,
)

/** Provider metadata used by the orchestration layer to enforce privacy policy. */
data class EkamAiProviderDescriptor(
  val id: String,
  val displayName: String,
  val processesDataExternally: Boolean,
) {
  init {
    require(id.isNotBlank()) { "provider id must not be blank" }
    require(displayName.isNotBlank()) { "provider display name must not be blank" }
  }
}

/** Request sent to a provider. Context selection and privacy approval belong to the host tool. */
data class EkamAiRequest(
  val requestId: String,
  val task: EkamAiTask,
  val frameworkVersion: String,
  val prompt: String,
  val context: List<EkamAiContextItem> = emptyList(),
  val privacyPolicy: EkamAiPrivacyPolicy = EkamAiPrivacyPolicy(),
  val maxOutputTokens: Int = 4_000,
) {
  init {
    require(requestId.isNotBlank()) { "requestId must not be blank" }
    require(frameworkVersion.isNotBlank()) { "frameworkVersion must not be blank" }
    require(prompt.isNotBlank()) { "prompt must not be blank" }
    require(maxOutputTokens > 0) { "maxOutputTokens must be positive" }
    require(context.size <= EkamAiLimits.MAX_CONTEXT_ITEMS) {
      "request exceeds the maximum number of context items"
    }
    require(context.sumOf { it.content.length } <= EkamAiLimits.MAX_TOTAL_CONTEXT_CHARS) {
      "request exceeds the total context character limit"
    }
  }
}

/** Proposed source artifact. It is data only; applying it requires explicit host approval. */
data class EkamAiArtifact(
  val relativePath: String,
  val content: String,
  val kind: Kind,
) {
  enum class Kind {
    KOTLIN_SOURCE,
    UNIT_TEST,
    DOCUMENTATION,
    BUILD_CONFIGURATION,
  }

  init {
    require(relativePath.isNotBlank()) { "artifact path must not be blank" }
    require(
      !relativePath.startsWith("/") &&
        !relativePath.startsWith("\\") &&
        !Regex("^[A-Za-z]:").containsMatchIn(relativePath)
    ) {
      "artifact path must be relative"
    }
    require(relativePath.split('/', '\\').none { it == ".." }) {
      "artifact path must not escape the project root"
    }
  }
}

/** Provider response containing a proposal, never an implicit filesystem mutation. */
data class EkamAiResponse(
  val requestId: String,
  val summary: String,
  val artifacts: List<EkamAiArtifact> = emptyList(),
  val warnings: List<String> = emptyList(),
  val providerModel: String? = null,
) {
  init {
    require(requestId.isNotBlank()) { "response requestId must not be blank" }
    require(summary.isNotBlank()) { "response summary must not be blank" }
  }
}

/** Result severity emitted by a compiler, test runner, or static validator. */
enum class EkamAiIssueSeverity {
  INFO,
  WARNING,
  ERROR,
}

/** One validation diagnostic associated with a generated proposal. */
data class EkamAiValidationIssue(
  val severity: EkamAiIssueSeverity,
  val message: String,
  val relativePath: String? = null,
  val line: Int? = null,
) {
  init {
    require(message.isNotBlank()) { "validation message must not be blank" }
    require(line == null || line > 0) { "line must be positive" }
    require(relativePath == null || (
      relativePath.isNotBlank() &&
        !relativePath.startsWith("/") &&
        !relativePath.startsWith("\\") &&
        !Regex("^[A-Za-z]:").containsMatchIn(relativePath) &&
        relativePath.split('/', '\\').none { it == ".." }
      )
    ) { "validation path must be a safe relative path" }
  }
}

/** Compiler/test validation summary for proposed artifacts. */
data class EkamAiValidationReport(
  val issues: List<EkamAiValidationIssue>,
  val compilationAttempted: Boolean,
  val testsAttempted: Boolean,
) {
  val hasErrors: Boolean
    get() = issues.any { it.severity == EkamAiIssueSeverity.ERROR }

  val isValidated: Boolean
    get() = compilationAttempted && testsAttempted && !hasErrors
}

/** Provider-independent contract; concrete network/local SDKs belong in adapter modules. */
interface EkamAiProvider {
  val descriptor: EkamAiProviderDescriptor

  @Throws(CancellationException::class)
  suspend fun generate(request: EkamAiRequest): EkamAiResponse
}

/** Optional validator implemented by the IDE/desktop host, not by the LLM provider. */
fun interface EkamAiProposalValidator {
  suspend fun validate(artifacts: List<EkamAiArtifact>): EkamAiValidationReport
}

/**
 * Enforces explicit consent before project source or runtime traces are sent externally.
 *
 * Public documentation can be shared without project-specific consent. Both raw and redacted
 * runtime traces require trace consent because they still describe application behavior.
 */
object EkamAiRequestPolicy {
  fun validate(request: EkamAiRequest, provider: EkamAiProviderDescriptor) {
    if (!provider.processesDataExternally) return

    val hasProjectSource = request.context.any {
      it.sensitivity == EkamAiContextSensitivity.PROJECT_SOURCE || it.sourcePath != null
    }
    val hasRuntimeTrace = request.context.any {
      it.sensitivity == EkamAiContextSensitivity.RUNTIME_TRACE ||
        it.sensitivity == EkamAiContextSensitivity.REDACTED_RUNTIME_TRACE
    }

    require(!hasProjectSource || request.privacyPolicy.allowProjectSourceToExternalProvider) {
      "External provider upload of project source requires explicit approval."
    }
    require(!hasRuntimeTrace || request.privacyPolicy.allowRuntimeTraceToExternalProvider) {
      "External provider upload of runtime traces requires explicit approval."
    }
  }
}


/** Result of an assistant request. A proposal is never applied automatically. */
sealed interface EkamAiRunResult {
  data class ProposalReady(
    val response: EkamAiResponse,
  ) : EkamAiRunResult

  data class ValidatedProposal(
    val response: EkamAiResponse,
    val validation: EkamAiValidationReport,
  ) : EkamAiRunResult
}

/**
 * Minimal orchestration layer enforcing provider privacy policy and optional host validation.
 *
 * The assistant never writes files. A host UI must present [EkamAiRunResult] for review and apply
 * approved artifacts through its own guarded file-editing workflow.
 */
class EkamAiAssistant(
  private val provider: EkamAiProvider,
  private val validator: EkamAiProposalValidator? = null,
) {
  suspend fun run(request: EkamAiRequest): EkamAiRunResult {
    EkamAiRequestPolicy.validate(request, provider.descriptor)
    val response = provider.generate(request)
    require(response.requestId == request.requestId) {
      "provider response requestId does not match the request"
    }
    if (response.artifacts.isEmpty() || validator == null) {
      return EkamAiRunResult.ProposalReady(response)
    }
    val report = validator.validate(response.artifacts)
    return EkamAiRunResult.ValidatedProposal(response, report)
  }
}
