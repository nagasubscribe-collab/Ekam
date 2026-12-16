# Ekam 2.0 AI Engineering Skills

Ekam 2.0 should be straightforward for humans and reliably understandable by AI coding agents. This skill pack supplements—not replaces—the public API, accepted ADRs, source code, and executable tests.

## Included skills

| Skill | When to use it | Purpose |
|---|---|---|
| `.agents/skills/ekam-feature-engineering/SKILL.md` | Building or changing features | Version-aware feature design, reducer/task boundaries, compile/test workflow |
| `.agents/skills/ekam-runtime-debugging/SKILL.md` | Diagnosing runtime bugs | Evidence-led trace reconstruction, cancellation, lifecycle, persistence |
| `.agents/skills/ekam-architecture-review/SKILL.md` | Reviewing APIs or release readiness | Simplicity, extensibility, runtime correctness, platform boundaries, AI readiness |

These use the portable Agent Skills `SKILL.md` convention. They are repository guidance, not a runtime dependency.

## Critical versioning rule

The current 2.0 implementation branch is a work in progress. The existing public source and the AI prompt catalog still contain 1.0-era APIs. Therefore:

- Do not present the 1.0 DSL or `EkamStore` APIs as the final 2.0 API.
- Do not update the 2.0 prompt catalog to claim support until the production DSL/runtime is implemented and compile-tested.
- Resolve every example against the checked-out revision.
- If an API is missing or ambiguous, ask for source/ADR evidence rather than hallucinating a signature.
- Keep the 2.0 AI skills version-neutral until the 2.0 API surface is stable; add versioned recipes only after compile verification.

## Next AI-readiness milestones

1. Canonical, minimal 2.0 feature examples compiled in CI.
2. A versioned API/context pack generated from source and ADR metadata.
3. IDE/agent retrieval that fetches only relevant declarations, docs, and tests.
4. Prompt regression fixtures for hallucinated APIs, invalid DSL inference, wrong concurrency policy, swallowed cancellation, and missing failure tests.
5. Structured, privacy-redacted runtime diagnostics with stable event IDs and causal links.
6. Host-side compile/test validation and human approval before generated changes are applied.
7. Consumer-project evaluation across multiple coding agents, measuring build success and correctness—not just prompt quality.

## Non-goals

- No mandatory LLM dependency in `:ekam-core`.
- No implicit project crawling or external source upload.
- No automatic file writes from model output.
- No claim that a model-generated answer is correct without compiler, test, and review evidence.
