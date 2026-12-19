---
name: ekam-architecture-review
description: Review Ekam API, runtime semantics, extensibility, performance, module boundaries, AI integration, and production readiness against current main.
---

# Ekam architecture review

## Establish baseline
- Record exact commit SHA and inspect actual Gradle module graph.
- Read `AGENTS.md`, accepted ADRs, public declarations, module build files, tests, and consumer samples.
- Treat source/tests at the reviewed SHA as authoritative; verify docs and AI context against them.
- Main currently implements Ekam MVI 1.0. Stable package publication is a separate owner-approved release decision.

## API simplicity and power
- Can newcomers build a simple store without advanced runtime knowledge?
- Do advanced capabilities extend the same authoring model?
- Are inference, overloads/JVM erasure, naming, defaults, failures, and acknowledgement semantics clear?
- Are extension points typed, narrow, documented, and independently testable?
- Is the superseded four-generic command/reducer model absent, without unnecessary compatibility shims?

## Runtime correctness
- Are transitions serialized/atomic and handlers synchronous/pure?
- Are task scheduling, identity, cancellation, result routing, retry, and shutdown explicit?
- Are buffers bounded and overflow documented/accounted?
- Is `dispatch` distinguished from `send`, and neither confused with effect/task completion?
- Are observer notifications delivered through bounded async fan-out with saturation accounting and exception isolation?
- Are synchronous lifecycle callbacks distinguished from asynchronous diagnostics?
- Are child ownership/close races safe and idempotent?
- Are restore barriers, conflated persistence writes, schema evolution, and corruption behavior specified?
- Is cancellation propagated and fatal JVM error handling correct?

## Extensibility and module boundaries
- Is `:ekam-core` independent of Android, Compose, Hilt, Studio, tooling, vendor SDKs, and LLM providers?
- Are platform capabilities ports with adapters outside core?
- Are testing utilities consumer-side?
- Is tooling opt-in through a narrow core extension point?
- Is the wire protocol versioned independently from runtime events?
- Is `:ekam-ai-api` standalone/provider-neutral rather than a provider/network/filesystem integration?

## AI integration and LLM friendliness
- Are public docs, project source, raw traces, and redacted traces classified distinctly?
- Are external source/trace uploads blocked absent explicit consent?
- Is context bounded?
- Are artifacts safe relative-path proposal data, not automatic file writes?
- Does host own secret scanning/redaction, context selection, provider adapters, compilation/testing, review, and application?
- Are prompt templates version-gated?
- Are skills, playbook, anti-patterns, prompt catalog, and knowledge index tied to a reviewed source baseline?
- Are manual evaluation fixtures distinguished from completed model evaluations?

## Production quality
Review thread safety, memory/resource bounds, lifecycle leaks, dispatcher starvation, performance, deterministic race/failure/overload/cleanup tests, API/ABI, dependency graph, Android SDK, publication metadata, consumer compatibility, and compiled docs examples.

## Finding format
For each finding state severity, evidence, user impact, and fix. Separate blockers from improvements. Report exact tested SHA, commands, CI run, and unresolved limits. Never report green without a completed successful run for that revision.
