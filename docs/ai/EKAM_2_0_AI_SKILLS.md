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

The 2.0 branch now contains the canonical public `EkamStore<S, I, E>` and progressive `ekamStore { on<Intent> { ... } }` runtime. Migration, documentation, and release validation are still in progress. Therefore:

- Use the 2.0 DSL, `EkamRuntime`, and `EkamStoreConfig` shown in `ekam-2.0.md` for new 2.0 work.
- Do not copy legacy `Reducer` / `EffectHandler` examples from the 1.0 documentation into 2.0 features.
- Resolve every example against the checked-out revision and compile it against the exact source.
- If an API is missing or ambiguous, ask for source/ADR evidence rather than hallucinating a signature.
- Treat the acceptance matrix as the release gate; do not claim stable 2.0 until every required row and CI check is complete.

## Next AI-readiness milestones

1. Finish direct DSL migration of remaining Lab and RoastOps legacy adapters.
2. Remove or internalize unintended 1.0 public authoring APIs after all consumers are migrated.
3. Complete versioned tutorials and API reference compiled against 2.0.
4. A versioned API/context pack generated from source and ADR metadata.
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
