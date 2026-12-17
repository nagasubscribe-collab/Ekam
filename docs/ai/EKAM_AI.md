# Ekam AI Assistant

## Current implementation

The first AI milestone adds `:ekam-ai-api`, a provider-neutral Kotlin contract module, a versioned task prompt catalog, and a privacy-enforcing orchestration wrapper.

It defines:

- Task types for feature contracts, canonical store DSL implementation, async task generation, tests, concurrency analysis, trace diagnosis, and refactoring.
- Typed context items with data sensitivity classifications.
- Provider descriptors indicating whether data is processed externally.
- Explicit project-source and runtime-trace upload consent.
- Proposed source artifacts that are data only and cannot mutate the project.
- Compiler/test validation result models.
- Provider and proposal-validator interfaces.

No LLM SDK, network client, prompt framework, or source-writing implementation is included in this milestone.

## Privacy contract

The host selects context; providers do not crawl the project implicitly.

- Public Ekam documentation may be sent to an external provider.
- Project source requires explicit external-source approval.
- Raw and redacted runtime traces require explicit trace approval.
- Local providers do not require external-upload consent.
- Artifacts are proposals. Applying them requires a separate host approval flow.
- Artifact and validation paths are constrained to safe relative project paths.

The IDE/desktop host must still implement secret scanning and field-level trace redaction before constructing request context. Consent flags are not a substitute for redaction.

## Generation and validation workflow

1. Classify the task.
2. Select only relevant API docs, source declarations, Flow graph metadata, and/or redacted trace excerpts.
3. Enforce provider privacy policy.
4. Call an `EkamAiProvider`.
5. Show the response as a reviewable proposal.
6. Validate proposed files with the host compiler and test runner.
7. Label the result validated only when both compilation and tests were attempted and no errors remain.
8. Apply changes only after explicit developer approval.

## Planned Ekam-specific skills

- Feature contract generation using the current Ekam API version.
- Canonical ekamStore<State, Intent, Effect> DSL generation.
- runAsync task generation with typed result intents and explicit concurrency policies.
- Tests using `:ekam-testing` and the repository's established test harness.
- Concurrency analysis for Latest, Sequential, Drop, and Concurrent semantics.
- Trace diagnosis using correlated command IDs and Flow runtime graphs.
- Refactoring with behavior-preserving tests.

Generated code must be compiled and tested. AI explanations alone are not proof that a concurrency guarantee or runtime behavior is correct.

## Not yet implemented

- Concrete OpenAI/Gemini/Anthropic/local provider adapters.
- Ekam versioned documentation retrieval and prompt packs.
- Kotlin project context collector.
- Compiler and test-runner adapter.
- Studio chat UI and diff application workflow.
- Automatic concurrency analysis and trace diagnosis.
