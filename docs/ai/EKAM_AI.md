# Ekam AI integration

## Current implementation

The `:ekam-ai-api` module is a provider-neutral Kotlin/JVM contract and orchestration layer. It depends on Kotlin coroutines, not on the Ekam store runtime, Android, an LLM SDK, or a network client.

Implemented contracts:
- `EkamAiTask`: feature contract, store implementation, async task, unit tests, concurrency analysis, trace diagnosis, and refactor.
- `EkamAiContextItem` and sensitivity labels for public docs, project source, raw trace, and redacted trace.
- Context limits: 64 items, 100,000 characters/item, 500,000 characters total.
- `EkamAiProviderDescriptor` to distinguish external from local processing.
- `EkamAiPrivacyPolicy` / `EkamAiRequestPolicy` to require explicit approval before external providers receive project source or runtime traces.
- `EkamAiArtifact` as safe relative-path proposal data, not a filesystem operation.
- `EkamAiValidationReport` / `EkamAiProposalValidator` for host validation results.
- `EkamAiAssistant` to enforce policy, call a provider, verify request correlation, and optionally validate artifacts.
- `EkamAiPromptCatalog`, version-gated to framework `1.0.0`; inspect source for the current template revision.

See `ekam-ai-api/src/main/kotlin/com/ekam/mvi/ai/` for exact signatures. This page is a summary, not API authority.

## Privacy and security

The host selects and constructs context; the provider contract does not crawl projects implicitly.

- Public documentation does not require project-specific consent under the current policy.
- External project-source upload requires `allowProjectSourceToExternalProvider = true`.
- External raw **and redacted** runtime traces require `allowRuntimeTraceToExternalProvider = true`.
- A provider descriptor marked local/non-external does not trigger external-upload consent checks.
- A context item with non-null `sourcePath` is treated as project source regardless of its sensitivity label.
- Requests are bounded by `EkamAiLimits`.
- Artifact and validation paths must be safe relative paths; absolute paths and parent traversal are rejected.

**Consent is not redaction.** The host must implement secret detection, field-level trace redaction, user review of selected context, provider credential handling, and secure transport. Redact sensitive content before request construction regardless of provider type. A redacted trace is not public.

## Request lifecycle

1. Host classifies task and selects minimum relevant context.
2. Host redacts secrets/sensitive trace fields and obtains explicit external source/trace consent where required.
3. Host constructs `EkamAiRequest` with framework version, prompt, context, policy, and output-token limit.
4. `EkamAiAssistant.run` validates policy before calling `EkamAiProvider.generate`.
5. Assistant checks response request ID matches request.
6. If artifacts exist and a validator is supplied, assistant asks the host validator to validate them. Otherwise result remains a proposal.
7. Host presents proposal/diagnostics. Applying artifacts requires separate explicit host approval and guarded file editing.

A report is validated only when compilation and tests were both attempted and there are no error-severity issues. The API does not execute a compiler or test runner.

## Prompt catalog

`templateFor(task, frameworkVersion)` returns null for unsupported versions. Current supported version is `1.0.0`; template revision is defined in source. Never silently reuse prompts for an unknown or future API. Supply exact source excerpts to the model.

## Not implemented by this module

- OpenAI, Gemini, Anthropic, or local model provider adapters.
- HTTP/network clients or API-key storage.
- Automatic project crawling/context collection.
- Secret scanning, redaction, or DLP implementation.
- Compiler, Gradle, or test-runner adapter.
- Studio chat/diff/approval UI.
- Automatic filesystem writes or patch application.
- Automatic concurrency analysis or trace diagnosis outside provider-generated proposals.

These require explicit host/adapter implementation and must not be described as present in the core AI API.

## Engineering rules
Keep the AI API optional and provider-neutral. Do not add LLM dependencies to core. Treat provider output as untrusted; validate paths/content, review diffs, and run compiler/tests before applying. Do not claim generated code is correct because the model produced plausible prose.
