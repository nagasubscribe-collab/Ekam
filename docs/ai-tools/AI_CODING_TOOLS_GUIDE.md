# Using AI Coding Tools with Ekam MVI 1.0

This guide explains how to configure coding agents to work against the current Ekam source. Ekam MVI 1.0 is implemented on `main`; stable package publication remains a separate release decision. Previously published 1.0.0 prototype artifacts are superseded. Always validate against the exact checked-out source revision.

## Start with the repository context

The repository contains portable guidance:
- `AGENTS.md` — source-of-truth order, architecture invariants, privacy, and verification.
- `CLAUDE.md` — Claude Code workspace instructions.
- `.github/copilot-instructions.md` — GitHub Copilot instructions.
- `.agents/skills/ekam-feature-engineering/SKILL.md` — feature implementation.
- `.agents/skills/ekam-runtime-debugging/SKILL.md` — runtime diagnosis.
- `.agents/skills/ekam-architecture-review/SKILL.md` — architecture and production review.
- `docs/llm/FEATURE_PLAYBOOK.md` and `docs/llm/ANTI_PATTERNS.md` — task-specific guidance.
- `docs/ai/KNOWLEDGE_BASE.md` — curated source index and revision baseline.

The current AI prompt catalog is in `:ekam-ai-api`; it is version-gated and currently supports framework version `1.0.0`. Unknown versions must not silently reuse its prompts.

## Context packs

GitHub Pages publishes:
- [Compact index](https://nagasubscribe-collab.github.io/Ekam/llms.txt)
- [Complete context pack](https://nagasubscribe-collab.github.io/Ekam/llms-full.txt)

Use these as navigation/context aids, not as substitutes for the checked-out source. Verify exact declarations and module dependencies locally.

## Tool setup

| Tool | Repository guidance |
|---|---|
| Claude Code | Reads root `CLAUDE.md`; it points to `AGENTS.md` |
| GitHub Copilot | Reads `.github/copilot-instructions.md` |
| OpenCode | Configure `AGENTS.md` and the relevant playbook as instructions |
| Cursor | Add `AGENTS.md` and feature playbook as project rules |
| Cline / Roo Code | Reference `AGENTS.md` and relevant skill/playbook in workspace rules |
| Android Studio Gemini | Provide `AGENTS.md`, relevant skill, and exact source excerpts in context |
| Other agents | Use portable `AGENTS.md` plus the matching `.agents/skills/*/SKILL.md` |

Tool behavior and auto-loading conventions can vary by version; confirm the tool's current documentation rather than assuming every agent automatically loads every file.

## Recommended workflow

1. Tell the agent the exact task and target module.
2. Ask it to read `AGENTS.md`, the relevant skill, accepted ADRs, module build file, and actual source declarations.
3. Require a short plan that identifies API signatures and dependencies from source.
4. Ask for the smallest implementation and deterministic regression tests.
5. Run focused module tests, then relevant consumer/Android/Studio checks.
6. Review the diff and verify CI on the exact head SHA before accepting the work.

## Canonical architecture constraints

- Put authoritative business rules, calculations, eligibility, and cross-entry-point workflows in domain code/use cases. Repositories own data access; stores orchestrate; UI presents. Keep simple screen-local guards in the store and avoid trivial use-case wrappers.

- Use `EkamStore<S, I, E>` / `StateStore<S, I, E>` and the progressive `ekamStore` DSL. Do not recreate the superseded public command generic, `EkamCommand`, `Reducer`, or `EffectHandler` model.
- Handlers are synchronous and pure; one matched handler produces one logical transition.
- Put suspension and I/O in tracked `runAsync` tasks, choose an explicit stable key/policy, and send typed result intents.
- `dispatch` means bounded queue acceptance; `send` waits for synchronous transition commit/failure. Neither waits for effects/tasks.
- `StoreObserver` notifications are bounded asynchronous fan-out; lifecycle callbacks are synchronous. `EkamStore.events` is bounded single-consumer.
- Keep core platform-neutral. Android, Hilt, tooling, Studio, vendor SDKs, and AI providers remain outside `:ekam-core`.
- Keep child ownership explicit and persistence platform-neutral in core.

## AI privacy and generated code

The `:ekam-ai-api` module is a provider-neutral contract/orchestration layer. It defines task types, bounded context, sensitivity labels, provider descriptors, explicit external-provider consent, safe relative-path proposal artifacts, validation reports, and a version-gated prompt catalog.

It does **not** implement provider SDKs/network clients, automatic source crawling, secret scanning/redaction, compiler/test-runner adapters, IDE chat UI, or file writes.

- Select the minimum task-relevant context.
- Redact credentials, personal data, and sensitive trace fields before request construction.
- External project-source upload requires explicit source consent.
- External raw and redacted runtime-trace upload both require explicit trace consent.
- Consent is not redaction.
- Treat output as a proposal. Review it and validate with the host compiler and tests before applying.
- Never claim a generated change is validated unless compilation and tests were both attempted and no error diagnostics remain.

## Useful agent prompt

```text
Read AGENTS.md and the matching Ekam skill before editing. Inspect the exact public source declarations, accepted ADRs, and module build files at this commit. Implement the smallest change that follows the canonical Ekam 1.0 API, add deterministic tests, and report the exact commands and CI result for the candidate SHA. Do not invent APIs or claim unobserved validation.
```

## Further references

- [Feature playbook](../llm/FEATURE_PLAYBOOK.md)
- [Anti-patterns](../llm/ANTI_PATTERNS.md)
- [AI API contract and privacy](../ai/EKAM_AI.md)
- [AI skills](../ai/EKAM_1_0_AI_SKILLS.md)
- [Knowledge base](../ai/KNOWLEDGE_BASE.md)
- [Manual LLM regression fixtures](../../verification/llm-regression/README.md)
