# Ekam AI Knowledge Pack Index

This is the initial curated index for an Ekam-version-aware assistant. The host should retrieve only the sections relevant to the current task and include the framework version with every request.

## Framework version

- Current prompt pack: Ekam MVI 1.0.0.
- Prompt catalog revision: 1.
- The prompt catalog returns no template for an unknown framework version. Do not silently reuse 1.0.0 guidance for a different release.

## Primary sources

| Topic | Repository source | Use |
|---|---|---|
| Feature structure | `AGENTS.md` | Three-file feature convention and module boundaries |
| Feature template | `docs/llm/FEATURE_PLAYBOOK.md` | Contract, store, and screen examples |
| Anti-patterns | `docs/llm/ANTI_PATTERNS.md` | Reducer purity, state immutability, effects |
| Public API | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamContracts.kt` | Core marker contracts and reducer APIs |
| Runtime semantics | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamStore.kt` | Intent ordering, commands, cancellation, retries |
| Concurrency | `ekam-core/src/main/kotlin/com/ekam/mvi/core/EkamObservability.kt` and command APIs | Observed lifecycle and trace types |
| Testing | `ekam-testing/` and `docs/adr/ADR-011.md` | Test harness and test pyramid |
| Architecture decisions | `docs/adr/ADR-001.md` through `ADR-012.md` | Accepted design rationale |
| Tooling protocol | `docs/tooling/DEVELOPER_TOOLING_ARCHITECTURE.md` | Event protocol and product boundaries |
| Flow model | `docs/tooling/EKAM_FLOW.md` | Graph semantics and evidence provenance |
| AI privacy | `docs/ai/EKAM_AI.md` | Consent and proposal validation |

## Retrieval rules

1. Prefer source declarations and accepted ADRs over generated summaries.
2. Include the exact framework version and relevant module/API declarations.
3. Retrieve only the relevant feature or trace excerpts; do not upload the whole repository by default.
4. Treat user/project source and runtime traces as non-public context.
5. If a source conflicts with an ADR or a versioned public API, surface the conflict rather than silently choosing one.
6. Keep source paths and line references with context so findings can be verified.
7. Do not claim a generated artifact compiles or tests pass until the host validator reports those results.

## Planned improvements

- Generate the index from public API and ADR metadata.
- Add versioned API symbol summaries.
- Add retrieval evaluation fixtures for common Ekam questions.
- Add prompt regression tests for fabricated API names, missing intent branches, and incorrect concurrency claims.
