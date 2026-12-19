# Ekam 1.0 AI Engineering Skills

Ekam 1.0 should be straightforward for humans and reliably understandable by AI coding agents. This skill pack supplements—not replaces—the public API, accepted ADRs, source code, and executable tests.

## Included skills

| Skill | When to use it | Purpose |
|---|---|---|
| `.agents/skills/ekam-feature-engineering/SKILL.md` | Building or changing features | Version-aware feature design, reducer/task boundaries, compile/test workflow |
| `.agents/skills/ekam-runtime-debugging/SKILL.md` | Diagnosing runtime bugs | Evidence-led trace reconstruction, cancellation, lifecycle, persistence |
| `.agents/skills/ekam-architecture-review/SKILL.md` | Reviewing APIs or release readiness | Simplicity, extensibility, runtime correctness, platform boundaries, AI readiness |

These use the portable Agent Skills `SKILL.md` convention. They are repository guidance, not a runtime dependency.

## Canonical 1.0 contract

- The public store is `EkamStore<S, I, E>`; no public command generic.
- Create stores through `ekamStore { on<Intent> { ... } }`.
- State transitions are synchronous and serialized.
- I/O and suspension belong in `runAsync` tasks, with typed result intents sent through `TaskScope.send`.
- Task scheduling uses `Concurrent`, `Latest`, `Drop`, and `Sequential`.
- Runtime execution resources and policy are injected through immutable `EkamRuntime` and `EkamStoreConfig`.
- Runtime events and tooling wire protocol are separate contracts.
- Child-store connections explicitly define state/effect mapping and ownership.
- Do not use internal legacy reducer/handler/command implementation types in consumer examples.

## Rules for AI agents

1. Read `AGENTS.md`, the relevant ADRs, the exact source declarations, and module build files before proposing changes.
2. Resolve API signatures from source, not old README/tutorial examples or generated summaries.
3. Write a compiling consumer test before claiming an API is supported.
4. Test ordering, cancellation, retry, overload, failure isolation, ownership, and shutdown for runtime changes.
5. Keep core independent of Android, Compose, DI, Studio, and LLM providers.
6. Do not claim CI passed unless the run completed successfully on the exact commit being reported.
7. Treat the acceptance matrix as the release gate; no branch or draft PR is a stable release.
8. Redact credentials, personal data, and sensitive payloads from diagnostics before external processing.

## Remaining AI-readiness milestones

1. Complete a full human review of tutorial prose and examples against the merged `main` source; representative executable snippets already compile in CI.
2. Automate generation of the versioned API/context pack from public declarations and ADR metadata, with a source-revision marker.
3. Maintain and run the prompt regression fixtures in [verification/llm-regression](../../verification/llm-regression/README.md) for hallucinated APIs, invalid DSL inference, wrong concurrency policy, acknowledgement semantics, ownership, persistence, and optional tooling. These fixtures are not an external evaluation result until recorded runs exist.
4. Add structured, privacy-redacted diagnostics with stable event IDs and causal links.
5. Provide host-side compile/test validation and human approval before generated changes are applied.
6. Evaluate external consumer projects with multiple coding agents, measuring build success and correctness—not just prompt quality.

## Regression evaluation

The repository includes a manual regression fixture pack under `verification/llm-regression`. It is designed for independent agent evaluation and records exact expected API/semantic constraints. No external model evaluation is claimed until a run is recorded against a specific candidate SHA.

## Non-goals

- No mandatory LLM dependency in `:ekam-core`.
- No implicit project crawling or external source upload.
- No automatic file writes from model output.
- No claim that a model-generated answer is correct without compiler, test, and review evidence.
